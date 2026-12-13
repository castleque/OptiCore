package com.winx.tools.preview.logic;

import com.winx.core.AppLog;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.nio.file.Path;

/**
 * Plays one file: one thread for the sound, one for the picture. The sound card is the clock, so the two
 * stay together; without sound the system clock is used.
 */
public final class MediaPlayer implements AutoCloseable {

    /** Gets the pictures, on the video thread, at the moment they are due. */
    public interface Screen {
        void show(byte[] bgra, int width, int height);
    }

    private static final long LATE_US = 120_000;

    private final MediaReader audio;
    private final MediaReader video;
    private final long durationUs;
    private final Screen screen;
    private SourceDataLine line;

    private final Object lock = new Object();
    private boolean closed;
    private boolean playing;
    private int epoch;
    /** Position when the clock was last started, and the clock then. */
    private long baseUs;
    private long clockAtBase;
    private boolean audioEnded;
    private boolean videoEnded;
    private volatile double volume = 1;

    /** Opens the file: takes a moment, so not on the UI thread. Throws when Windows cannot play it. */
    public MediaPlayer(Path file, Screen screen) {
        this.screen = screen;
        MediaReader v = null;
        MediaReader a = null;
        RuntimeException problem = null;
        try {
            v = new MediaReader(file, true, 1600);
        } catch (RuntimeException e) {
            problem = e; // music, or an unknown format
        }
        try {
            a = new MediaReader(file, false, 0);
            AudioFormat f = new AudioFormat(a.rate(), 16, a.channels(), true, false);
            line = AudioSystem.getSourceDataLine(f);
            line.open(f, a.rate() * a.channels() * 2 / 5); // 0.2 s
        } catch (RuntimeException | LineUnavailableException e) {
            if (a == null && v == null) throw problem;
            if (a != null) AppLog.warn("No sound: " + e.getMessage());
            if (a != null) a.close();
            a = null;
            line = null;
        }
        video = v;
        audio = a;
        durationUs = v != null ? v.durationUs() : a == null ? 0 : a.durationUs();
        audioEnded = audio == null;
        videoEnded = video == null;
    }

    public boolean hasVideo() {
        return video != null;
    }

    public boolean hasAudio() {
        return audio != null;
    }

    public long durationUs() {
        return durationUs;
    }

    public int width() {
        return video == null ? 0 : video.width();
    }

    public int height() {
        return video == null ? 0 : video.height();
    }

    /** Shows the first picture; sound and movement start with {@link #play()}. */
    public void start() {
        if (video != null) thread(this::videoLoop, "preview-video");
        if (audio != null) thread(this::audioLoop, "preview-audio");
    }

    private static void thread(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    /** Starts or goes on. A file that has played to the end starts from the beginning. */
    public void play() {
        synchronized (lock) {
            if (playing || closed) return;
            if (ended()) seek(0);
            clockAtBase = clock();
            playing = true;
            if (line != null) line.start();
            lock.notifyAll();
        }
    }

    public void pause() {
        synchronized (lock) {
            if (!playing) return;
            baseUs = position();
            playing = false;
            if (line != null) line.stop();
            lock.notifyAll();
        }
    }

    public boolean playing() {
        synchronized (lock) {
            return playing && !ended();
        }
    }

    /** Played to the end. */
    public boolean ended() {
        synchronized (lock) {
            return audioEnded && videoEnded;
        }
    }

    public void seek(long us) {
        synchronized (lock) {
            long to = Math.max(0, durationUs > 0 ? Math.min(us, durationUs - 50_000) : us);
            epoch++;
            baseUs = to;
            audioEnded = audio == null;
            videoEnded = video == null;
            if (line != null) {
                line.stop(); // a blocked write returns
                line.flush();
                if (playing) line.start();
            }
            clockAtBase = clock();
            lock.notifyAll();
        }
    }

    public void volume(double v) {
        volume = Math.max(0, Math.min(1, v));
        if (line != null && line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            FloatControl c = (FloatControl) line.getControl(FloatControl.Type.MASTER_GAIN);
            c.setValue((float) Math.max(c.getMinimum(), Math.min(c.getMaximum(), volume <= 0.001 ? c.getMinimum() : 20 * Math.log10(volume))));
        }
    }

    private long clock() {
        return line != null && !audioEnded ? line.getMicrosecondPosition() : System.nanoTime() / 1000;
    }

    /** Microseconds from the beginning. */
    public long position() {
        synchronized (lock) {
            long p = playing ? baseUs + clock() - clockAtBase : baseUs;
            return Math.max(0, durationUs > 0 ? Math.min(p, durationUs) : p);
        }
    }

    private void audioLoop() {
        int seen = 0;
        long skipTo = 0;
        int[] n = new int[1];
        try {
            while (true) {
                boolean jump = false;
                synchronized (lock) {
                    while (!closed && seen == epoch && audioEnded) lock.wait();
                    if (closed) return;
                    if (seen != epoch) {
                        seen = epoch;
                        skipTo = baseUs;
                        jump = true;
                    }
                }
                if (jump) audio.seek(skipTo);
                byte[] b = audio.read(n);
                if (b == null) {
                    while (true) { // let the rest sound
                        synchronized (lock) {
                            if (closed) return;
                            if (seen != epoch) break;
                            if (line.available() >= line.getBufferSize() - 4 * audio.channels()) {
                                baseUs = position();
                                audioEnded = true;
                                clockAtBase = clock(); // a longer picture goes on by the system clock
                                break;
                            }
                        }
                        Thread.sleep(20);
                    }
                    continue;
                }
                int frame = 2 * audio.channels();
                int from = 0;
                long late = skipTo - audio.timeUs();
                if (late > 0) from = (int) Math.min(n[0], late * audio.rate() / 1_000_000 * frame);
                int length = (n[0] - from) / frame * frame;
                while (length > 0) {
                    int part;
                    synchronized (lock) {
                        if (closed) return;
                        if (seen != epoch) break;
                        part = Math.min(length, line.available() / frame * frame);
                        if (part > 0) line.write(b, from, part);
                    }
                    from += part;
                    length -= part;
                    if (part == 0) Thread.sleep(15);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | Error e) {
            AppLog.error("Sound stopped", e);
            synchronized (lock) {
                audioEnded = true;
            }
        } finally {
            audio.close();
            line.close();
        }
    }

    private void videoLoop() {
        int seen = 0;
        long skipTo = 0;
        byte[] spare = null;
        boolean first = true;
        try {
            while (true) {
                boolean jump = false;
                synchronized (lock) {
                    while (!closed && seen == epoch && videoEnded) lock.wait();
                    if (closed) return;
                    if (seen != epoch) {
                        seen = epoch;
                        skipTo = baseUs;
                        jump = true;
                        first = true;
                    }
                }
                if (jump) video.seek(skipTo);
                byte[] b = video.frame(spare);
                if (b == null) {
                    synchronized (lock) {
                        if (seen == epoch) videoEnded = true;
                    }
                    continue;
                }
                spare = b;
                long t = video.timeUs();
                if (t < skipTo - 20_000) continue; // Windows jumps to the nearest whole picture before the place
                boolean late = false;
                if (durationUs > 0) t = Math.min(t, durationUs); // the last picture may be later than the end: it would wait forever
                if (!first) {
                    synchronized (lock) {
                        while (!closed && seen == epoch) {
                            long wait = playing ? t - position() : Long.MAX_VALUE;
                            if (wait <= 2000) {
                                late = wait < -LATE_US;
                                break;
                            }
                            lock.wait(playing ? Math.max(1, Math.min(50, wait / 1000)) : 0);
                        }
                        if (closed) return;
                        if (seen != epoch) continue;
                    }
                }
                first = false;
                if (!late) screen.show(b, video.width(), video.height());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | Error e) {
            AppLog.error("Picture stopped", e);
            synchronized (lock) {
                videoEnded = true;
            }
        } finally {
            video.close();
        }
    }

    /** Stops the sound at once and wakes the threads, so that they see the end and let the file go. */
    @Override
    public void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
            if (line != null) {
                line.stop();
                line.flush();
            }
            lock.notifyAll();
        }
    }
}
