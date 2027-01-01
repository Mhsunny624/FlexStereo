package com.flexstereo.app;

import android.content.*;
import java.io.IOException;
import java.util.*;

/** Finds how loud a song sounds, from short samples of it, so that all songs can play equally loud. */
final class Loudness {
    /** The level all songs are brought to, in LUFS, as used by most music services. */
    static final double TARGET = -14;
    private static final double MOST = 6, LEAST = -14;
    private static final int PLACES = 8;
    private Loudness() {}

    /** Gain for a song, remembered after the first time. Measuring takes around a second. */
    static float gain(Context c, Song s) {
        SharedPreferences kept = c.getSharedPreferences("loudness", Context.MODE_PRIVATE);
        String key = s.id + "-" + s.durationMs;
        float[] known = {kept.getFloat(key, Float.NaN), kept.getFloat(key + "p", 1)};
        if (Float.isNaN(known[0])) {
            Meter m = null;
            SongReader r = null;
            try {
                r = new SongReader(c, s, 0);
                for (int i = 0; i < PLACES; i++) {
                    r.seek(r.lengthMs() * (2 * i + 1) / (2 * PLACES));
                    for (int frames = 0, rate = 1; frames < rate * 2; ) {
                        short[] pcm = r.next();
                        if (pcm == null) break;
                        rate = r.rate();
                        if (m == null) m = new Meter(rate);
                        m.add(pcm);
                        frames += pcm.length / 2;
                    }
                }
            } catch (IOException | RuntimeException e) { return 1; }
            finally { if (r != null) r.close(); }
            if (m == null) return 1;
            known = new float[]{(float) m.lufs(), m.peak()};
            kept.edit().putFloat(key, known[0]).putFloat(key + "p", known[1]).apply();
        }
        return gain(known[0], known[1]);
    }
    /** Quiet songs come up only as far as their loudest moment allows. */
    static float gain(double lufs, double peak) {
        if (lufs < -60) return 1;
        double g = Math.pow(10, Math.max(LEAST, Math.min(MOST, TARGET - lufs)) / 20);
        return (float) (g > 1 ? Math.max(1, Math.min(g, 0.95 / Math.max(peak, 1e-3))) : g);
    }

    /** Loudness as people hear it (ITU-R BS.1770). */
    static final class Meter {
        private final double[][] filters;
        private final double[][] z = new double[4][2];
        private final int block;
        private final List<Double> blocks = new ArrayList<>();
        private double sum;
        private int n, peak;

        Meter(int rate) {
            double k = Math.tan(Math.PI * 1681.974450955533 / rate), q = 0.7071752369554196, vh = Math.pow(10, 3.999843853973347 / 20), vb = Math.pow(vh, 0.4996667741545416), a0 = 1 + k / q + k * k;
            double[] shelf = {(vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
            k = Math.tan(Math.PI * 38.13547087602444 / rate); q = 0.5003270373238773; a0 = 1 + k / q + k * k;
            filters = new double[][]{shelf, {1, -2, 1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0}};
            block = rate * 2 / 5;
        }
        private double run(double x, int ch, int f) {
            double[] c = filters[f], s = z[ch * 2 + f];
            double y = c[0] * x + s[0];
            s[0] = c[1] * x - c[3] * y + s[1];
            s[1] = c[2] * x - c[4] * y;
            return y;
        }
        void add(short[] pcm) {
            for (int i = 0; i < pcm.length; i++) {
                peak = Math.max(peak, Math.abs(pcm[i]));
                double y = run(run(pcm[i] / 32768.0, i & 1, 0), i & 1, 1);
                sum += y * y;
                if ((i & 1) == 1 && ++n == block) { blocks.add(sum / n); sum = 0; n = 0; }
            }
        }
        float peak() { return peak / 32768f; }
        private static double level(double power) { return -0.691 + 10 * Math.log10(Math.max(power, 1e-12)); }
        private double above(double gate) {
            double all = 0;
            int count = 0;
            for (double b : blocks) if (level(b) > gate) { all += b; count++; }
            return count == 0 ? -100 : level(all / count);
        }
        double lufs() { double first = above(-70); return first <= -70 ? -100 : above(first - 10); }
    }
}
