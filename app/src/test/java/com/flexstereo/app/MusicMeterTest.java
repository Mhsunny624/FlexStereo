package com.flexstereo.app;

import static org.junit.Assert.*;
import java.util.Random;
import org.junit.Test;

/** Plays made-up music from two speakers into a made-up room. */
public class MusicMeterTest {
    private static final int F = 44100;

    /** @param width how different the two sides are, 0 to 1 */
    private static Stream music(double width) {
        Random r = new Random(3);
        int n = 12 * F - 1;
        float[][] x = new float[2][n];
        int[] notes = {220, 262, 294, 330, 392, 440, 523, 659};
        for (double t = 0; t < 12; t += 0.2) for (int v = 0; v < 3; v++) {
            double f = notes[r.nextInt(8)], pan = Math.PI / 2 * (0.5 + (r.nextDouble() - 0.5) * width), d = 0.15 + r.nextDouble() * 0.4;
            int at = (int) (t * F);
            for (int i = 0; i < d * 4 * F && at + i < n; i++) {
                double s = i / (double) F, y = 0;
                for (int h = 1; h < 9; h++) y += Math.sin(2 * Math.PI * f * h * s + h * h) / h;
                y *= 900 * Math.exp(-s / d) * Math.min(1, s / 0.005);
                x[0][at + i] += y * Math.cos(pan); x[1][at + i] += y * Math.sin(pan);
            }
        }
        short[] pcm = new short[n * 2];
        for (int i = 0; i < n * 2; i++) pcm[i] = (short) Math.max(-32768, Math.min(32767, x[i % 2][i / 2] + 300 * r.nextGaussian() * (i % 2 == 0 ? 1 : 0.9)));
        if (width == 0) for (int i = 0; i < n; i++) pcm[i * 2 + 1] = pcm[i * 2];
        Stream s = new Stream(1, F, 1_000_000_000L, "");
        // the buffer forgets after 12 seconds, so this song is all it ever holds
        s.buffer.write(0, pcm, n);
        return s;
    }
    private static MusicMeter.Result hear(Stream s, double late, double second, double from) {
        Random r = new Random(5);
        int n = (int) ((12 - from - 0.5) * F), echoes = 40;
        float[] l = new float[12 * F], rr = new float[12 * F];
        s.buffer.read(0, l, l.length, 0); s.buffer.read(0, rr, rr.length, 1);
        double[] heard = new double[n];
        for (int side = 0; side < 2; side++) for (int e = 0; e < echoes; e++) {
            double wait = 0.15 + (side == 1 ? late / 1000 : 0) + (e == 0 ? 0 : 0.003 + r.nextDouble() * 0.2), g = (side == 1 ? second : 1) * (e == 0 ? 0.4 : 0.06);
            int back = (int) Math.round((from - wait) * F);
            float[] x = side == 0 ? l : rr;
            for (int i = 0; i < n; i++) if (back + i >= 0) heard[i] += g * x[back + i];
        }
        float[] mic = new float[n / 3];
        for (int i = 0; i < mic.length; i++) mic[i] = (float) ((heard[i * 3] + heard[i * 3 + 1] + heard[i * 3 + 2]) / 3 + 20 * r.nextGaussian());
        float[] a = new float[mic.length + (int) ((MusicMeter.LATEST + MusicMeter.EARLIEST) * MusicMeter.RATE)], b = new float[a.length];
        long start = s.startNs + (long) ((from - MusicMeter.LATEST) * 1e9);
        for (int at = 0; at < a.length; at += 5000) { // in pieces, as while recording
            MusicMeter.copy(s, start, 0, a, at, Math.min(a.length, at + 5000));
            MusicMeter.copy(s, start, 1, b, at, Math.min(a.length, at + 5000));
        }
        return MusicMeter.measure(mic, a, b);
    }

    @Test public void findsTheDifference() {
        Stream s = music(1);
        for (double late : new double[]{0, 7, -22}) {
            MusicMeter.Result r = hear(s, late, 1, 1.5);
            assertEquals(MusicMeter.Result.FINE, r.problem);
            assertEquals(late, r.late, 0.3);
        }
        assertEquals(7, hear(s, 7, 0.3, 1.5).late, 0.3);
    }
    @Test public void doesNotGuess() {
        assertEquals(MusicMeter.Result.SAME, hear(music(0), 7, 1, 1.5).problem);
        assertNotEquals(MusicMeter.Result.FINE, hear(music(1), 7, 0, 1.5).problem);
        assertEquals(MusicMeter.Result.NOTHING, MusicMeter.measure(new float[50000], new float[72050], new float[72050]).problem);
    }
}
