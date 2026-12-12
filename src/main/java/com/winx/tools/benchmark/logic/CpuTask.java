package com.winx.tools.benchmark.logic;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Random;
import java.util.zip.Deflater;

import static com.winx.core.L.tr;

/**
 * The four CPU jobs of SRS 7.2. Each worker owns its buffers (no sharing between threads) and
 * every {@link Worker#op()} returns a checksum: the same input must always give the same result,
 * so in the stress test a different checksum is a calculation error — a sign of an unstable CPU.
 */
public enum CpuTask {

    SHA256("SHA-256", "MB/s", 1.0) {
        @Override Worker newWorker() {
            byte[] data = data(1 << 20, 1);
            MessageDigest md;
            try {
                md = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
            return () -> {
                byte[] h = md.digest(data);
                return ByteBuffer.wrap(h).getLong();
            };
        }
    },

    PRIMES(tr("Простые числа"), tr("проходов/с"), 1.0) {
        static final int LIMIT = 5_000_000;

        @Override Worker newWorker() {
            // odd numbers only, one bit each: 312 KB, fits the core's own cache, so all threads scale
            long[] bits = new long[(LIMIT / 2 >> 6) + 1];
            return () -> {
                java.util.Arrays.fill(bits, 0);
                long count = 1; // the prime 2
                int half = LIMIT / 2;
                for (int i = 1; i <= half; i++) { // i stands for 2i+1
                    if ((bits[i >> 6] & (1L << i)) != 0) continue;
                    long p = 2L * i + 1;
                    if (p > LIMIT) break;
                    count++;
                    for (long j = p * p / 2; j <= half; j += p) bits[(int) (j >> 6)] |= 1L << j;
                }
                return count; // 348 513 primes below 5 000 000
            };
        }
    },

    MATRIX(tr("Матрицы 256×256"), "GFLOPS", 2.0 * 256 * 256 * 256 / 1e9) {
        static final int N = 256;

        @Override Worker newWorker() {
            double[] a = new double[N * N];
            double[] b = new double[N * N];
            double[] c = new double[N * N];
            Random r = new Random(7);
            for (int i = 0; i < a.length; i++) {
                a[i] = r.nextDouble();
                b[i] = r.nextDouble();
            }
            return () -> {
                java.util.Arrays.fill(c, 0);
                for (int i = 0; i < N; i++) {
                    int ri = i * N;
                    for (int k = 0; k < N; k++) {
                        double v = a[ri + k];
                        int rk = k * N;
                        for (int j = 0; j < N; j++) c[ri + j] += v * b[rk + j];
                    }
                }
                double sum = 0;
                for (double v : c) sum += v;
                return Double.doubleToLongBits(sum);
            };
        }
    },

    DEFLATE(tr("Сжатие"), "MB/s", 1.0) {
        @Override Worker newWorker() {
            byte[] input = text(1 << 20);
            byte[] out = new byte[input.length + 1024];
            Deflater d = new Deflater(Deflater.DEFAULT_COMPRESSION);
            return () -> {
                d.reset();
                d.setInput(input);
                d.finish();
                long total = 0;
                while (!d.finished()) total += d.deflate(out);
                return total * 31 + out[17];
            };
        }
    };

    /** Runs one unit of work; returns its checksum. */
    @FunctionalInterface
    public interface Worker {
        long op();
    }

    private final String title;
    private final String unit;
    private final double workPerOp;

    CpuTask(String title, String unit, double workPerOp) {
        this.title = title;
        this.unit = unit;
        this.workPerOp = workPerOp;
    }

    public String title() {
        return title;
    }

    /** Unit of {@link #rate}: MB/s, GFLOPS, passes per second. */
    public String unit() {
        return unit;
    }

    /** Rate in {@link #unit()} from operations done in a time. */
    public double rate(long ops, long nanos) {
        return nanos <= 0 ? 0 : ops * workPerOp / (nanos / 1e9);
    }

    abstract Worker newWorker();

    public Worker worker() {
        return newWorker();
    }

    /** Random but repeatable bytes: SHA input. */
    static byte[] data(int size, long seed) {
        byte[] b = new byte[size];
        new Random(seed).nextBytes(b);
        return b;
    }

    /** Text-like bytes that compress about 3×, like real files. */
    static byte[] text(int size) {
        String[] words = {"opticore ", "windows ", "benchmark ", tr("память "), tr("диск "), tr("процессор "), "the ", "and ",
                "data ", "file ", "1024 ", "\n", "test ", "speed ", tr("очистка "), tr("сортировка ")};
        Random r = new Random(3);
        byte[] out = new byte[size];
        int pos = 0;
        while (pos < size) {
            byte[] w = words[r.nextInt(words.length)].getBytes(java.nio.charset.StandardCharsets.UTF_8);
            int n = Math.min(w.length, size - pos);
            System.arraycopy(w, 0, out, pos, n);
            pos += n;
        }
        return out;
    }
}
