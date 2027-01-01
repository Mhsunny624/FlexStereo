package com.flexstereo.app;

import static org.junit.Assert.*;
import java.util.Random;
import org.junit.Test;

/** Listens to made-up recordings of speakers in a room. */
public class SyncMeterTest {
    private static SyncMeter.Result hear(boolean same, double noise, double[] late, double[] loud) {
        Random r = new Random(7);
        int n = SyncMeter.needed(late.length, same);
        double[] x = new double[n];
        for (int s = 0; s < late.length; s++) {
            short[] p = SyncMeter.pattern(s, late.length, same);
            int length = p.length / 2;
            for (int echo = 0; echo < 40; echo++) {
                double wait = echo == 0 ? 0 : 0.003 + r.nextDouble() * 0.45, g = loud[s] * (echo == 0 ? 1 : 0.5 * Math.exp(-wait / 0.12));
                int at = (int) Math.round((0.7 - wait - late[s] / 1000) * SyncMeter.RATE);
                for (int i = 0; i < n; i++) x[i] += g * p[Math.floorMod(at + i, length) * 2];
            }
        }
        short[] mic = new short[n];
        for (int i = 0; i < n; i++) mic[i] = (short) Math.max(-32768, Math.min(32767, x[i] + noise * r.nextGaussian()));
        return SyncMeter.measure(mic, late.length, same);
    }
    private static void right(SyncMeter.Result r, double... late) {
        assertEquals(SyncMeter.Result.FINE, r.problem);
        for (int i = 0; i < late.length; i++) assertEquals(late[i] - late[0], r.late[i], 0.5);
    }
    private static double[] d(double... v) { return v; }

    @Test public void equalSpeakers() { right(hear(false, 50, d(0, 80), d(0.1, 0.1)), 0, 80); right(hear(true, 50, d(0, 12), d(0.1, 0.1)), 0, 12); }
    @Test public void oneMuchQuieter() { right(hear(false, 20, d(0, 80), d(0.2, 0.01)), 0, 80); right(hear(false, 20, d(0, -80), d(0.01, 0.2)), 0, -80); right(hear(true, 20, d(0, 12), d(0.2, 0.01)), 0, 12); }
    @Test public void farApart() { right(hear(false, 50, d(0, 500), d(0.1, 0.1)), 0, 500); right(hear(false, 50, d(0, -500), d(0.1, 0.1)), 0, -500); }
    @Test public void four() { right(hear(false, 50, d(0, 200, -150, 60), d(0.1, 0.02, 0.1, 0.05)), 0, 200, -150, 60); right(hear(true, 50, d(0, 8, -6, 3), d(0.1, 0.02, 0.1, 0.05)), 0, 8, -6, 3); }
    @Test public void namesTheSilentOne() {
        for (boolean same : new boolean[]{false, true}) for (int i = 0; i < 2; i++) {
            SyncMeter.Result r = hear(same, 50, d(0, 20), i == 0 ? d(0, 0.1) : d(0.1, 0));
            assertEquals(SyncMeter.Result.QUIET, r.problem); assertEquals(i, r.quiet);
        }
        assertEquals(SyncMeter.Result.NOTHING, hear(false, 50, d(0, 20), d(0, 0)).problem);
    }
}
