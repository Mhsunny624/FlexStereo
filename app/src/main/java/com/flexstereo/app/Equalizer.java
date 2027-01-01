package com.flexstereo.app;

/** Ten bands plus bass and treble. Both phones run it with the same settings. */
final class Equalizer {
    static final int[] BANDS = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    static final int SIZE = BANDS.length + 2, BASS = BANDS.length, TREBLE = BASS + 1, MAX_DB = 12;
    private volatile float[] gains = new float[SIZE];
    private float[] used;
    private int rate;
    private double[][] c = {}; // b0 b1 b2 a1 a2 and two memory cells
    private double trim = 1;

    void set(float[] db) {
        float[] g = new float[SIZE];
        for (int i = 0; i < Math.min(SIZE, db.length); i++) g[i] = Float.isNaN(db[i]) ? 0 : Math.max(-MAX_DB, Math.min(MAX_DB, db[i]));
        gains = g;
    }

    /** Call before each block. */
    void prepare(int sampleRate) {
        float[] g = gains;
        if (g == used && rate == sampleRate) return;
        used = g;
        rate = sampleRate;
        double[][] made = new double[SIZE][];
        int n = 0;
        for (int i = 0; i < SIZE; i++) {
            double f = i == BASS ? 110 : i == TREBLE ? 7000 : BANDS[i];
            if (Math.abs(g[i]) < 0.05 || f > rate * 0.45) continue;
            made[n++] = filter(i == BASS ? 1 : i == TREBLE ? 2 : 0, f, g[i]);
        }
        c = java.util.Arrays.copyOf(made, n);
        double most = 0;
        for (double f = 20; f < rate * 0.48; f *= 1.06) most = Math.max(most, responseDb(c, f, rate));
        trim = Math.pow(10, -most / 20); // leaves room for the boost, so it can't distort
    }

    float process(float in) {
        if (c.length == 0) return in;
        double x = in * trim;
        for (double[] f : c) {
            double y = f[0] * x + f[5];
            f[5] = f[1] * x - f[3] * y + f[6];
            f[6] = f[2] * x - f[4] * y;
            x = y;
        }
        return (float) x;
    }

    private double[] filter(int kind, double f, double db) {
        double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / rate, cos = Math.cos(w), sin = Math.sin(w), b0, b1, b2, a0, a1, a2;
        if (kind == 0) {
            double al = sin / (2 * 1.41);
            b0 = 1 + al * A; b1 = -2 * cos; b2 = 1 - al * A; a0 = 1 + al / A; a1 = -2 * cos; a2 = 1 - al / A;
        } else {
            double s = kind == 1 ? 1 : -1, r = 2 * Math.sqrt(A) * sin / 2 * Math.sqrt(2);
            b0 = A * ((A + 1) - s * (A - 1) * cos + r);
            b1 = s * 2 * A * ((A - 1) - s * (A + 1) * cos);
            b2 = A * ((A + 1) - s * (A - 1) * cos - r);
            a0 = (A + 1) + s * (A - 1) * cos + r;
            a1 = -s * 2 * ((A - 1) + s * (A + 1) * cos);
            a2 = (A + 1) + s * (A - 1) * cos - r;
        }
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0, 0, 0};
    }

    private static double responseDb(double[][] filters, double f, int rate) {
        double w = 2 * Math.PI * f / rate, c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w), db = 0;
        for (double[] k : filters) {
            double nr = k[0] + k[1] * c1 + k[2] * c2, ni = k[1] * s1 + k[2] * s2, dr = 1 + k[3] * c1 + k[4] * c2, di = k[3] * s1 + k[4] * s2;
            db += 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
        }
        return db;
    }
}
