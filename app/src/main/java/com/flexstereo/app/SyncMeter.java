package com.flexstereo.app;

/**
 * Measures how far apart up to four speakers are, and how loud, by listening to chirps.
 * First every speaker has its own kind of chirp, so they can't be mixed up. Once they are roughly in
 * time, all play the same wide chirp in turn, which is more exact and makes loudness comparable.
 */
final class SyncMeter {
    static final int RATE = 44100;
    private static final int STEP = 3, LOW = RATE / STEP, LENGTH = LOW * 8 / 100;
    private static final double SECONDS = 0.08, SLOT = 0.5;
    private static final double[][] KINDS = {{1400, 3100}, {3100, 1400}, {3500, 5600}, {5600, 3500}};
    private static final double[] WIDE = {1000, 5600};
    private SyncMeter() {}

    static final class Result {
        /** How late each speaker is compared with the first, in ms. */
        final double[] late;
        /** Loudness of each speaker, in any unit. */
        final double[] level;
        Result(double[] late, double[] level) { this.late = late; this.level = level; }
    }

    private static double chirp(double t, double[] band) {
        double w = Math.sin(Math.PI * t / SECONDS);
        return w * w * Math.sin(2 * Math.PI * (band[0] * t + (band[1] - band[0]) * t * t / (2 * SECONDS)));
    }

    /** Seconds before the sound repeats. In the second round one turn is left empty, to show where the round starts. */
    private static double period(int phones, boolean same) { return same ? (phones + 1) * SLOT : 2; }

    /** What one phone should repeat, as stereo with both sides alike. */
    static short[] pattern(int phone, int phones, boolean same) {
        short[] out = new short[(int) Math.round(RATE * period(phones, same)) * 2];
        int n = (int) (RATE * SECONDS), at = (int) Math.round(phone * SLOT * RATE);
        for (int i = 0; i < n; i++) out[(at + i) * 2] = out[(at + i) * 2 + 1] = (short) (20000 * chirp(i / (double) RATE, same ? WIDE : KINDS[phone]));
        return out;
    }

    /** How many samples to record for a good result. */
    static int needed(int phones, boolean same) { return (int) (RATE * (period(phones, same) * (same ? 4 : 3) + 0.2)); }

    /** @return null if any speaker can't be heard clearly */
    static Result measure(short[] mic, int phones, boolean same) {
        float[] x = new float[mic.length / STEP];
        for (int i = 0; i < x.length; i++) x[i] = (mic[i * 3] + mic[i * 3 + 1] + mic[i * 3 + 2]) / 3f;
        int period = (int) Math.round(LOW * period(phones, same)), rounds = (x.length - LENGTH) / period;
        if (rounds < 2) return null;
        Result all = between(x, 0, rounds, period, phones, same), a = between(x, 0, rounds / 2, period, phones, same), b = between(x, rounds / 2, rounds, period, phones, same);
        if (all == null || a == null || b == null) return null;
        for (int i = 0; i < phones; i++) if (Math.abs(all.late[i] - a.late[i]) > 3 || Math.abs(all.late[i] - b.late[i]) > 3) return null;
        return all;
    }

    private static Result between(float[] x, int from, int to, int period, int phones, boolean same) {
        int slot = (int) Math.round(SLOT * LOW);
        double[] late = new double[phones], level = new double[phones];
        double[] heard = null;
        int start = 0;
        if (same) {
            heard = correlate(x, from, to, period, WIDE);
            double best = -1;
            int near = LOW / 12;
            for (int s = 0; s < period; s += LOW / 50) { // the start that explains every turn, and the empty one
                double sum = 0;
                for (int i = 0; i < phones; i++) sum += Math.sqrt(largest(heard, s + i * slot, near));
                sum -= Math.sqrt(largest(heard, s + phones * slot, near)) * 2;
                if (sum > best) { best = sum; start = s; }
            }
        }
        double[][] kinds = new double[phones][];
        for (int i = 0; i < phones; i++) kinds[i] = same ? heard : correlate(x, from, to, period, KINDS[i]);
        for (int i = 0; i < phones; i++) {
            double[] h = kinds[i];
            int centre = same ? start + i * slot : 0, reach = same ? LOW / 8 : period / 2;
            double t = arrival(h, centre, reach);
            if (Double.isNaN(t)) return null;
            // A silent speaker's chirp can seem to be heard faintly in another one's.
            if (!same) for (int k = 0; k < phones; k++) if (k != i && largest(kinds[k], (int) t, LOW / 15) > at(h, (int) Math.round(t))) return null;
            late[i] = (t - i * slot) * 1000 / LOW;
            level[i] = Math.sqrt(largest(h, (int) Math.round(t), LOW / 200));
        }
        double span = period * 1000.0 / LOW, first = late[0];
        for (int i = 0; i < phones; i++) { double d = late[i] - first; late[i] = ((d + span / 2) % span + span) % span - span / 2; }
        return new Result(late, level);
    }

    /** Average match with the chirp at each moment of the repeating sound; phase is ignored. */
    private static double[] correlate(float[] x, int from, int to, int period, double[] band) {
        float[] c = new float[LENGTH], q = new float[LENGTH];
        for (int i = 0; i < LENGTH; i++) {
            double t = i / (double) LOW, w = Math.sin(Math.PI * t / SECONDS), p = 2 * Math.PI * (band[0] * t + (band[1] - band[0]) * t * t / (2 * SECONDS));
            c[i] = (float) (w * w * Math.sin(p));
            q[i] = (float) (w * w * Math.cos(p));
        }
        double[] out = new double[period];
        for (int s = from; s < to; s++) for (int i = 0; i < period; i++) {
            int at = s * period + i;
            float a = 0, b = 0;
            for (int k = 0; k < LENGTH; k++) { a += x[at + k] * c[k]; b += x[at + k] * q[k]; }
            out[i] += (double) a * a + (double) b * b;
        }
        return out;
    }

    private static double at(double[] h, int i) { return h[Math.floorMod(i, h.length)]; }
    private static double largest(double[] h, int centre, int reach) {
        double m = 0;
        for (int i = centre - reach; i <= centre + reach; i++) m = Math.max(m, at(h, i));
        return m;
    }

    /** When the direct sound arrives, in fractions of a sample. */
    private static double arrival(double[] h, int centre, int reach) {
        int best = centre;
        double mean = 0;
        for (double v : h) mean += v / h.length;
        for (int i = centre - reach; i < centre + reach; i++) if (at(h, i) > at(h, best)) best = i;
        if (at(h, best) < 12 * mean) return Double.NaN;
        int peak = best;
        // An echo off a wall can be louder than the direct sound, which always comes first.
        for (int i = best - LOW * 12 / 1000; i < best; i++)
            if (at(h, i) > 0.4 * at(h, best) && at(h, i) >= at(h, i + 1) && at(h, i) >= at(h, i - 1)) { peak = i; break; }
        double a = Math.sqrt(at(h, peak - 1)), b = Math.sqrt(at(h, peak)), c = Math.sqrt(at(h, peak + 1)), d = a - 2 * b + c;
        return peak + (d == 0 ? 0 : Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / d)));
    }
}
