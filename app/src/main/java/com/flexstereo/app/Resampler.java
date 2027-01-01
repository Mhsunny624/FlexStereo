package com.flexstereo.app;

/** Changes the sample rate of 16-bit stereo sound, so songs of different kinds can follow each other without a break. */
final class Resampler {
    private static final int HALF = 24, STEPS = 256;
    private final double step;
    private final int half;
    private final float[] table;
    private float[] kept;
    private int have;
    /** Where the next sample is read, counted from the start of what is kept. */
    private double at;

    Resampler(int from, int to) {
        step = from / (double) to;
        double cut = Math.min(1, to / (double) from) * 0.94;
        half = (int) Math.ceil(HALF / cut);
        table = new float[(half + 1) * STEPS + 2];
        for (int i = 0; i < table.length; i++) {
            double x = i / (double) STEPS, w = x >= half ? 0 : 0.42 + 0.5 * Math.cos(Math.PI * x / half) + 0.08 * Math.cos(2 * Math.PI * x / half);
            table[i] = (float) (w * cut * (x == 0 ? 1 : Math.sin(Math.PI * x * cut) / (Math.PI * x * cut)));
        }
        kept = new float[half * 2];
        have = half; // silence before the song
        at = half;
    }

    short[] run(short[] in) {
        int n = in.length / 2;
        if (kept.length < (have + n) * 2) kept = java.util.Arrays.copyOf(kept, (have + n) * 2 + 8192);
        for (int i = 0; i < n * 2; i++) kept[have * 2 + i] = in[i];
        have += n;
        int count = (int) Math.max(0, Math.ceil((have - half - 1 - at) / step));
        short[] out = new short[count * 2];
        for (int k = 0; k < count; k++, at += step) {
            int mid = (int) at;
            float part = (float) (at - mid), l = 0, r = 0;
            for (int j = mid - half + 1; j <= mid + half; j++) {
                float x = Math.abs(j - mid - part) * STEPS;
                int t = (int) x;
                float g = table[t] + (table[t + 1] - table[t]) * (x - t);
                l += kept[j * 2] * g; r += kept[j * 2 + 1] * g;
            }
            out[k * 2] = HostPlayer.clip16(l); out[k * 2 + 1] = HostPlayer.clip16(r);
        }
        int drop = Math.max(0, (int) at - half);
        System.arraycopy(kept, drop * 2, kept, 0, (have - drop) * 2);
        have -= drop;
        at -= drop;
        return out;
    }
    /** What is left at the end of the song. */
    short[] end() { return run(new short[(half + 1) * 2]); }
}
