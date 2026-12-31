package com.flexstereo.app;

/**
 * Chooses which audio to write so that it is heard at the right moment. Small timing
 * errors are removed by playing up to 0.2% faster or slower; large ones by a jump.
 */
final class Renderer {
    private static final double SMOOTH = 0.1, GAIN = 0.025, MAX_BEND = 0.002;
    private double pos, avg;
    private int epoch = -1, bad;
    private float[] in = new float[0];
    volatile double errorMs;
    volatile int jumps;

    void reset() { epoch = -1; }

    /** @param heardNs when the first output frame will be heard, on the host clock, minus this speaker's delay */
    void render(Stream s, double heardNs, short[] out, int frames, int channel, float volume) {
        double want = (heardNs - s.startNs) * s.rate / 1e9;
        double err = want - pos;
        if (s.epoch != epoch) {
            epoch = s.epoch; pos = want; avg = 0; bad = 0; err = 0;
        } else if (Math.abs(err) > 0.05 * s.rate) {
            if (++bad >= 8) { pos = want; avg = 0; bad = 0; err = 0; jumps++; }
        } else bad = 0;
        if (bad == 0) avg += SMOOTH * (err - avg);
        errorMs = avg * 1000 / s.rate;
        double step = 1 + Math.max(-MAX_BEND, Math.min(MAX_BEND, avg * GAIN / frames));
        long first = (long) Math.floor(pos);
        int need = (int) (frames * step) + 3;
        if (in.length < need) in = new float[need + 16];
        s.buffer.read(first, in, need, channel);
        double p = pos - first;
        for (int i = 0; i < frames; i++, p += step) {
            int k = (int) p;
            float f = (float) (p - k);
            float v = (in[k] + (in[k + 1] - in[k]) * f) * volume;
            short o = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
            out[i * 2] = o;
            out[i * 2 + 1] = o;
        }
        pos += frames * step;
    }
}
