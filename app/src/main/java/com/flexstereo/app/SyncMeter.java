package com.flexstereo.app;

/**
 * Measures how far apart two speakers are by listening to them. The left speaker plays a rising
 * chirp every second and the right one a falling chirp half a second later.
 */
final class SyncMeter {
    static final int RATE = 44100;
    private static final int STEP = 3, LOW = RATE / STEP, LENGTH = LOW * 8 / 100;
    private SyncMeter() {}

    private static double chirp(double t, double seconds, boolean rising) {
        double a = rising ? 1500 : 5000, b = rising ? 5000 : 1500;
        double window = Math.sin(Math.PI * t / seconds);
        return window * window * Math.sin(2 * Math.PI * (a * t + (b - a) * t * t / (2 * seconds)));
    }

    /** One second of stereo sound, to be repeated. */
    static short[] pattern() {
        short[] out = new short[RATE * 2];
        int n = RATE * 8 / 100;
        for (int i = 0; i < n; i++) {
            out[i * 2] = (short) (20000 * chirp(i / (double) RATE, 0.08, true));
            out[(RATE / 2 + i) * 2 + 1] = (short) (20000 * chirp(i / (double) RATE, 0.08, false));
        }
        return out;
    }

    /** @return how many milliseconds the right speaker is behind the left one (negative: ahead), or NaN if it can't be heard clearly */
    static double measure(short[] mic) {
        int n = mic.length / STEP;
        float[] x = new float[n];
        for (int i = 0; i < n; i++) x[i] = (mic[i * 3] + mic[i * 3 + 1] + mic[i * 3 + 2]) / 3f;
        int seconds = (n - LENGTH) / LOW;
        if (seconds < 2) return Double.NaN;
        double all = between(x, 0, seconds), a = between(x, 0, seconds / 2), b = between(x, seconds / 2, seconds);
        return Math.abs(all - a) < 4 && Math.abs(all - b) < 4 ? all : Double.NaN; // false when any is NaN
    }

    private static double between(float[] x, int from, int to) {
        double left = arrival(x, from, to, true), right = arrival(x, from, to, false);
        if (Double.isNaN(left) || Double.isNaN(right)) return Double.NaN;
        double d = right - left - LOW / 2.0;
        d = ((d + LOW / 2.0) % LOW + LOW) % LOW - LOW / 2.0;
        return d * 1000 / LOW;
    }

    /** When in each second the chirp arrives, in samples. */
    private static double arrival(float[] x, int from, int to, boolean rising) {
        float[] chirp = new float[LENGTH];
        for (int i = 0; i < LENGTH; i++) chirp[i] = (float) chirp(i / (double) LOW, 0.08, rising);
        double[] folded = new double[LOW];
        for (int s = from; s < to; s++) for (int i = 0; i < LOW; i++) {
            int at = s * LOW + i;
            float sum = 0;
            for (int k = 0; k < LENGTH; k++) sum += x[at + k] * chirp[k];
            folded[i] += (double) sum * sum;
        }
        int best = 0;
        double mean = 0;
        for (int i = 0; i < LOW; i++) { mean += folded[i] / LOW; if (folded[i] > folded[best]) best = i; }
        if (folded[best] < 25 * mean) return Double.NaN;
        // An echo off a wall can be louder than the direct sound, which always comes first.
        for (int back = LOW * 12 / 1000; back > 0; back--) {
            int i = Math.floorMod(best - back, LOW);
            if (folded[i] > 0.35 * folded[best] && folded[i] >= folded[Math.floorMod(i + 1, LOW)] && folded[i] >= folded[Math.floorMod(i - 1, LOW)]) return i;
        }
        return best;
    }
}
