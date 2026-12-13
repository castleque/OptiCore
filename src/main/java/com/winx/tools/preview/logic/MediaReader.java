package com.winx.tools.preview.logic;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;

import java.nio.file.Path;

/**
 * Sound or picture of a music or video file, decoded by Windows (Media Foundation): everything the
 * Windows player can play works here too. One reader gives one of the two; used by one thread.
 */
final class MediaReader implements AutoCloseable {

    private static final int FIRST_VIDEO = 0xFFFFFFFC;
    private static final int FIRST_AUDIO = 0xFFFFFFFD;
    private static final int ALL = 0xFFFFFFFE;
    private static final int SOURCE = 0xFFFFFFFF;
    private static final int END_OF_STREAM = 2;
    private static final int TYPE_CHANGED = 0x20;

    private static final Guid.GUID MAJOR = new Guid.GUID("{48eba18e-f8c9-4687-bf11-0a74c9f96a8f}");
    private static final Guid.GUID SUBTYPE = new Guid.GUID("{f7e34c9a-42e8-4714-b74b-cb29d72c35e5}");
    private static final Guid.GUID VIDEO = new Guid.GUID("{73646976-0000-0010-8000-00AA00389B71}");
    private static final Guid.GUID AUDIO = new Guid.GUID("{73647561-0000-0010-8000-00AA00389B71}");
    private static final Guid.GUID RGB32 = new Guid.GUID("{00000016-0000-0010-8000-00AA00389B71}");
    private static final Guid.GUID PCM = new Guid.GUID("{00000001-0000-0010-8000-00AA00389B71}");
    private static final Guid.GUID FRAME_SIZE = new Guid.GUID("{1652c33d-d6b2-4012-b834-72030849a37d}");
    private static final Guid.GUID FRAME_RATE = new Guid.GUID("{c459a2e8-3d2c-4e44-b132-fee5156c7bb0}");
    private static final Guid.GUID ASPECT = new Guid.GUID("{c6376a1e-8d0a-4027-be45-6d9a0ad39bb6}");
    private static final Guid.GUID ROTATION = new Guid.GUID("{c380465d-2271-428c-9b83-ecea3b4a85c1}");
    private static final Guid.GUID STRIDE = new Guid.GUID("{644b4e48-1e02-4516-b0eb-c01ca9d49ac6}");
    private static final Guid.GUID BITS = new Guid.GUID("{f2deb57f-40fa-4764-aa33-ed4f2d1ff669}");
    private static final Guid.GUID RATE = new Guid.GUID("{5faeeae7-0290-4c31-9e8a-c534f68d9dba}");
    private static final Guid.GUID CHANNELS = new Guid.GUID("{37e48bf5-645e-4c5b-89de-ada9e29b696a}");
    private static final Guid.GUID CONVERT = new Guid.GUID("{0f81da2c-b537-4672-a8b2-a681b17307a3}");
    private static final Guid.GUID HARDWARE = new Guid.GUID("{a634a91c-822b-41b9-a494-4de4643612b0}");
    private static final Guid.GUID DURATION = new Guid.GUID("{6c990d33-bb8e-477a-8598-0d5d96fcd88a}");

    private interface Plat extends Library {
        Plat INSTANCE = Native.load("mfplat", Plat.class);

        int MFStartup(int version, int flags);

        int MFCreateAttributes(PointerByReference out, int size);

        int MFCreateMediaType(PointerByReference out);
    }

    private interface ReadWrite extends Library {
        ReadWrite INSTANCE = Native.load("mfreadwrite", ReadWrite.class);

        int MFCreateSourceReaderFromURL(WString url, Pointer attributes, PointerByReference out);
    }

    private final Com reader;
    private final boolean video;
    private final boolean halfRate;
    private final int stream;
    private int width;
    private int height;
    private int stride;
    private long frameRate;
    private int rate;
    private int channels;
    private final PointerByReference sample = new PointerByReference();
    private final IntByReference index = new IntByReference();
    private final IntByReference flags = new IntByReference();
    private final LongByReference time = new LongByReference();
    private boolean ended;
    private byte[] data = new byte[0];

    /** @param maxWidth a larger video is made smaller while decoding */
    MediaReader(Path file, boolean video, int maxWidth) {
        this.video = video;
        this.halfRate = FileKind.extension(file).matches("mkv|webm");
        this.stream = video ? FIRST_VIDEO : FIRST_AUDIO;
        Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED);
        Com.check(Plat.INSTANCE.MFStartup(0x20070, 1));
        PointerByReference p = new PointerByReference();
        Com.check(Plat.INSTANCE.MFCreateAttributes(p, 2));
        try (Com a = new Com(p.getValue())) {
            a.must(21, CONVERT, 1);
            a.must(21, HARDWARE, 1);
            PointerByReference r = new PointerByReference();
            Com.check(ReadWrite.INSTANCE.MFCreateSourceReaderFromURL(new WString(file.toAbsolutePath().toString()), a.self, r));
            reader = new Com(r.getValue());
        }
        try {
            reader.must(4, ALL, 0);
            reader.must(4, stream, 1);
            if (video) videoType(maxWidth);
            else audioType();
        } catch (RuntimeException e) {
            reader.close();
            throw e;
        }
    }

    private void videoType(int maxWidth) {
        int w;
        int h;
        try (Com nativeType = type(true)) {
            long size = getLong(nativeType, FRAME_SIZE, 0);
            long aspect = getLong(nativeType, ASPECT, 1L << 32 | 1);
            frameRate = getLong(nativeType, FRAME_RATE, 0);
            // Windows reports half of the real rate for MKV and WebM and would leave out every second picture
            long per = frameRate & 0xFFFFFFFFL;
            if (halfRate && per > 1 && (double) (frameRate >>> 32) / per <= 60) frameRate = frameRate >>> 32 << 32 | per / 2;
            w = (int) (size >>> 32);
            h = (int) size;
            // not square pixels
            if ((int) aspect > 0 && aspect >>> 32 > 0) w = (int) Math.round((double) w * (aspect >>> 32) / (int) aspect);
            // filmed with the phone upright: Windows turns the picture, the frame has to be turned for it
            if (getInt(nativeType, ROTATION, 0) % 180 == 90) {
                int swap = w;
                w = h;
                h = swap;
            }
        }
        double k = Math.min(1, (double) maxWidth / Math.max(w, h));
        width = Math.max(2, (int) (w * k) / 2 * 2);
        height = Math.max(2, (int) (h * k) / 2 * 2);
        if (!setType(VIDEO, RGB32, true)) {
            Com.check(setType(VIDEO, RGB32, false) ? 0 : -1);
        }
        refresh();
    }

    private void audioType() {
        Com.check(setType(AUDIO, PCM, true) || setType(AUDIO, PCM, false) ? 0 : -1);
        refresh();
    }

    /** Asks Windows to decode into this format. Returns false when it cannot, so another one may be tried. */
    private boolean setType(Guid.GUID major, Guid.GUID subtype, boolean exact) {
        PointerByReference p = new PointerByReference();
        Com.check(Plat.INSTANCE.MFCreateMediaType(p));
        try (Com t = new Com(p.getValue())) {
            t.must(24, MAJOR, major);
            t.must(24, SUBTYPE, subtype);
            if (exact && video) t.must(22, FRAME_SIZE, (long) width << 32 | height);
            if (exact && video && frameRate != 0) t.must(22, FRAME_RATE, frameRate);
            if (exact && !video) {
                t.must(21, BITS, 16);
                t.must(21, CHANNELS, 2);
            }
            return reader.call(7, stream, null, t.self) >= 0;
        }
    }

    /** Reads the real size, the step between the rows and the sound format: they may change during the file. */
    private void refresh() {
        try (Com t = type(false)) {
            if (video) {
                long size = getLong(t, FRAME_SIZE, (long) width << 32 | height);
                width = (int) (size >>> 32);
                height = (int) size;
                stride = getInt(t, STRIDE, width * 4);
            } else {
                rate = getInt(t, RATE, 44100);
                channels = getInt(t, CHANNELS, 2);
                if (getInt(t, BITS, 16) != 16) throw new IllegalStateException("not 16 bits");
            }
        }
    }

    private Com type(boolean original) {
        PointerByReference p = new PointerByReference();
        if (original) reader.must(5, stream, 0, p);
        else reader.must(6, stream, p);
        return new Com(p.getValue());
    }

    private static int getInt(Com attributes, Guid.GUID key, int missing) {
        IntByReference v = new IntByReference();
        return attributes.call(7, key, v) >= 0 ? v.getValue() : missing;
    }

    private static long getLong(Com attributes, Guid.GUID key, long missing) {
        LongByReference v = new LongByReference();
        return attributes.call(8, key, v) >= 0 ? v.getValue() : missing;
    }

    int width() { return width; }
    int height() { return height; }
    int rate() { return rate; }
    int channels() { return channels; }
    /** Time of the last sample, microseconds. */
    long timeUs() { return time.getValue() / 10; }

    /** Microseconds; 0 = unknown. */
    long durationUs() {
        Memory v = new Memory(24);
        v.clear();
        return reader.call(12, SOURCE, DURATION, v) >= 0 ? v.getLong(8) / 10 : 0;
    }

    void seek(long us) {
        Memory v = new Memory(24); // PROPVARIANT, VT_I8
        v.clear();
        v.setShort(0, (short) 20);
        v.setLong(8, us * 10);
        reader.call(8, new Guid.GUID(), v);
        ended = false;
    }

    /** The next piece; null at the end. The array is reused by the next call when {@code into} fits. */
    byte[] read(int[] length) {
        while (!ended) {
            sample.setValue(null);
            if (reader.call(9, stream, 0, index, flags, time, sample) < 0) break;
            if ((flags.getValue() & TYPE_CHANGED) != 0) refresh();
            if ((flags.getValue() & END_OF_STREAM) != 0) ended = true;
            if (sample.getValue() == null) continue;
            try (Com s = new Com(sample.getValue())) {
                PointerByReference p = new PointerByReference();
                s.must(41, p);
                try (Com buffer = new Com(p.getValue())) {
                    PointerByReference bytes = new PointerByReference();
                    IntByReference n = new IntByReference();
                    buffer.must(3, bytes, null, n);
                    if (data.length < n.getValue()) data = new byte[n.getValue()];
                    bytes.getValue().read(0, data, 0, n.getValue());
                    buffer.call(4);
                    length[0] = n.getValue();
                    return data;
                }
            }
        }
        ended = true;
        return null;
    }

    /** The next picture as opaque BGRA rows from the top; null at the end. */
    byte[] frame(byte[] into) {
        int[] n = new int[1];
        byte[] b = read(n);
        if (b == null) return null;
        int row = width * 4;
        byte[] out = into != null && into.length == row * height ? into : new byte[row * height];
        int step = Math.abs(stride);
        for (int y = 0; y < height; y++) {
            int from = (stride < 0 ? height - 1 - y : y) * step;
            if (from + row <= n[0]) System.arraycopy(b, from, out, y * row, row);
        }
        for (int i = 3; i < out.length; i += 4) out[i] = (byte) 255;
        return out;
    }

    @Override
    public void close() {
        reader.close();
    }
}
