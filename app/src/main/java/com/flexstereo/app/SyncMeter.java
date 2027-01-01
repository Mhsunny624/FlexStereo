package com.flexstereo.app;

/**
 * Measures how far apart up to four speakers are, and how loud, by listening to chirps.
 * First every speaker has its own kind of chirp, so they can't be mixed up. Once they are roughly in
 * time, all play the same wide chirp in turn, which is more exact and makes loudness comparable.
 */
final class SyncMeter {
    static final int RATE = 44100;
    private static final int STEP = 3, LOW = RATE / STEP, LENGTH = LOW * 8 / 100;
    private static final double SECONDS = 0.08;
    private static final double[][] KINDS = {{1400, 3100}, {3100, 1400}, {3500, 5600}, {5600, 3500}};
    private static final double[] WIDE = {1000, 5600};
    private SyncMeter() {}

    static final class Result {
        static final int FINE = 0, QUIET = 1, NOTHING = 2, MOVING = 3;
        /** FINE, or why the measurement can't be used: a speaker too quiet to hear, none heard, or unsteady timing. */
        int problem;
        /** The speaker that is too quiet, when that is the problem. */
        int quiet = -1;
        /** How late each speaker is compared with the first, in ms. */
        final double[] late;
        /** Loudness of each speaker, in any unit, or 0 if it wasn't heard. */
        final double[] level;
        /** How far each speaker stands out from the background, in dB. */
        final double[] clear;
        private Result(int phones) { late = new double[phones]; level = new double[phones]; clear = new double[phones]; }
        boolean fine() { return problem == FINE; }
    }

    private static double chirp(double t, double[] band) {
        double w = Math.sin(Math.PI * t / SECONDS);
        return w * w * Math.sin(2 * Math.PI * (band[0] * t + (band[1] - band[0]) * t * t / (2 * SECONDS)));
    }

    /** Seconds between two speakers' turns. At first they may be far out of step, so they need more room. */
    private static double slot(boolean same) { return same ? 0.6 : 1.1; }
    /** Seconds before the sound repeats. In the second round one turn is left empty, to show where the round starts. */
    private static double period(int phones, boolean same) { return (same ? phones + 1 : Math.max(2, phones)) * slot(same); }

    /** What one phone should repeat, as stereo with both sides alike. */
    static short[] pattern(int phone, int phones, boolean same) {
        short[] out = new short[(int) Math.round(RATE * period(phones, same)) * 2];
        int n = (int) (RATE * SECONDS), at = (int) Math.round(phone * slot(same) * RATE);
        for (int i = 0; i < n; i++) out[(at + i) * 2] = out[(at + i) * 2 + 1] = (short) (20000 * chirp(i / (double) RATE, same ? WIDE : KINDS[phone]));
        return out;
    }

    /** How many samples to record for a good result. */
    static int needed(int phones, boolean same) { return (int) (RATE * (period(phones, same) * (same ? 4 : 3) + 0.2)); }

    private static float[] low(short[] mic, int from, int count) {
        float[] x = new float[count];
        for (int i = 0; i < count; i++) { int k = (from + i) * STEP; x[i] = (mic[k] + mic[k + 1] + mic[k + 2]) / 3f; }
        return x;
    }

    static Result measure(short[] mic, int phones, boolean same) {
        float[] x = low(mic, 0, mic.length / STEP);
        int period = (int) Math.round(LOW * period(phones, same)), rounds = (x.length - LENGTH) / period;
        Result all = between(x, 0, rounds, period, phones, same);
        if (!all.fine()) return all;
        Result a = between(x, 0, rounds / 2, period, phones, same), b = between(x, rounds / 2, rounds, period, phones, same);
        double most = same ? 3 : 15; // the first round only has to come close
        for (int i = 0; i < phones; i++)
            if (a.level[i] > 0 && Math.abs(all.late[i] - a.late[i]) > most || b.level[i] > 0 && Math.abs(all.late[i] - b.late[i]) > most) all.problem = Result.MOVING;
        if (!a.fine() && !b.fine()) { all.problem = a.problem; all.quiet = a.quiet; }
        if (all.problem == Result.MOVING) for (int i = 0; i < phones; i++) if (all.clear[i] < 15) { all.problem = Result.QUIET; all.quiet = i; } // noise, rather than a moving sound
        return all;
    }

    /** How clearly each speaker was heard in one turn of the recording, in dB, or null if it isn't complete yet. */
    static double[] clear(short[] mic, int recorded, int turn, int phones, boolean same) {
        int period = (int) Math.round(LOW * period(phones, same)), from = turn * period, count = period + LENGTH;
        return (from + count) * STEP > recorded ? null : between(low(mic, from, count), 0, 1, period, phones, same).clear;
    }

    private static Result between(float[] x, int from, int to, int period, int phones, boolean same) {
        Result r = new Result(phones);
        int slot = (int) Math.round(slot(same) * LOW), heard = 0;
        double[] at = new double[phones];
        if (same) heard = inTurn(correlate(x, from, to, period, WIDE), slot, at, r);
        else {
            double[][] kinds = new double[phones][];
            for (int i = 0; i < phones; i++) kinds[i] = correlate(x, from, to, period, KINDS[i]);
            heard = byKind(kinds, at, r);
        }
        if (heard < phones) {
            r.problem = heard == 0 ? Result.NOTHING : Result.QUIET;
            for (int i = phones - 1; i >= 0; i--) if (r.level[i] == 0) r.quiet = i;
        }
        double span = period * 1000.0 / LOW, first = at[0];
        for (int i = 0; i < phones; i++) { double d = (at[i] - first - i * slot) * 1000 / LOW; r.late[i] = ((d + span / 2) % span + span) % span - span / 2; }
        return r;
    }

    /** All speakers play the same sound, one after the other, and are already nearly in step. */
    private static int inTurn(double[] h, int slot, double[] at, Result r) {
        int phones = at.length, top = 0, start = 0, near = LOW * 6 / 100, heard = 0;
        for (int k = 0; k < h.length; k++) if (h[k] > h[top]) top = k;
        double best = -Double.MAX_VALUE;
        for (int turn = 0; turn < phones; turn++) { // whose turn the loudest was, judging by the others and the empty one
            int s = top - turn * slot;
            double sum = 0;
            for (int i = 0; i < phones; i++) sum += Math.sqrt(largest(h, s + i * slot, near));
            sum -= Math.sqrt(largest(h, s + phones * slot, near)) * 2;
            if (sum > best) { best = sum; start = s; }
        }
        double floor = 0;
        for (int i = -near; i <= near; i++) floor += at(h, start + phones * slot + i) / (2 * near + 1);
        for (int i = 0; i < phones; i++) if (take(h, start + i * slot, near, null, floor, i, at, r)) heard++;
        return heard;
    }

    /**
     * Every speaker has its own sound. The loudest is found first and its moment left out when looking for the
     * next, because a loud sound is also faintly heard as every other kind.
     */
    private static int byKind(double[][] kinds, double[] at, Result r) {
        int phones = at.length, period = kinds[0].length, heard = 0;
        boolean[] used = new boolean[period], done = new boolean[phones];
        for (int round = 0; round < phones; round++) {
            int who = -1;
            double most = -1;
            for (int i = 0; i < phones; i++) {
                if (done[i]) continue;
                double m = 0;
                for (int k = 0; k < period; k++) if (!used[k]) m = Math.max(m, kinds[i][k]);
                if (m > most) { most = m; who = i; }
            }
            done[who] = true;
            double[] h = kinds[who];
            int peak = 0;
            for (int k = 0; k < period; k++) if (!used[k] && (used[peak] || h[k] > h[peak])) peak = k;
            double floor = 0;
            int n = 0, before = LOW / 10, after = LOW * 35 / 100;
            for (int k = 0; k < period; k++) if (!used[k] && Math.floorMod(k - peak + before, period) > before + after) { floor += h[k]; n++; }
            boolean echo = false; // of a louder one, which then sounds more like that one's kind
            for (int i = 0; i < phones; i++) if (i != who && r.level[i] > 0 && largest(kinds[i], peak, LOW / 15) > h[peak]) echo = true;
            if (n == 0 || echo || !take(h, peak, 1, used, floor / n, who, at, r)) continue;
            heard++;
            for (int k = -before; k < after; k++) used[Math.floorMod(peak + k, period)] = true;
        }
        return heard;
    }

    /** Notes when and how clearly speaker i is heard near a moment. */
    private static boolean take(double[] h, int centre, int reach, boolean[] used, double floor, int i, double[] at, Result r) {
        int best = centre;
        for (int k = centre - reach; k <= centre + reach; k++) if (at(h, k) > at(h, best) && (used == null || !used[Math.floorMod(k, h.length)])) best = k;
        double top = at(h, best);
        r.clear[i] = Math.max(0, 10 * Math.log10(top / Math.max(1e-9, floor)));
        if (top < 12 * floor || top < 1) return false;
        at[i] = arrival(h, best);
        r.level[i] = Math.sqrt(top);
        return true;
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
    private static double arrival(double[] h, int best) {
        int peak = best;
        // An echo off a wall can be louder than the direct sound, which always comes first.
        for (int i = best - LOW * 12 / 1000; i < best; i++)
            if (at(h, i) > 0.4 * at(h, best) && at(h, i) >= at(h, i + 1) && at(h, i) >= at(h, i - 1)) { peak = i; break; }
        double a = Math.sqrt(at(h, peak - 1)), b = Math.sqrt(at(h, peak)), c = Math.sqrt(at(h, peak + 1)), d = a - 2 * b + c;
        return peak + (d == 0 ? 0 : Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / d)));
    }
}
