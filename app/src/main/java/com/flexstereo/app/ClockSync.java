package com.flexstereo.app;

/**
 * Host clock minus local clock. Busy Wi-Fi only ever makes a round trip slower, so the quickest trips
 * are trusted, and a line through them follows the small, steady drift between two phones' clocks.
 */
final class ClockSync {
    private static final int N = 240;
    private static final double MAX_DRIFT = 1e-4;
    private final long[] when = new long[N], offset = new long[N], rtt = new long[N];
    private int count;
    private long base;
    private double level, drift; // offset = base + level + drift * (time - origin)
    private long origin;

    synchronized void add(long sent, long hostTime, long received) {
        int i = count++ % N;
        when[i] = received;
        rtt[i] = received - sent;
        offset[i] = hostTime - (sent + (received - sent) / 2);
        fit(received);
    }
    synchronized boolean ready() { return count >= 8; }
    synchronized void reset() { count = 0; level = drift = 0; }
    synchronized long offsetNs() { return offsetAt(System.nanoTime()); }
    synchronized long offsetAt(long now) { return count == 0 ? 0 : base + Math.round(level + drift * (now - origin)); }
    synchronized double rttMs() {
        long m = Long.MAX_VALUE;
        for (int i = 0; i < Math.min(count, N); i++) m = Math.min(m, rtt[i]);
        return count == 0 ? 0 : m / 1e6;
    }

    private void fit(long now) {
        int n = Math.min(count, N);
        long[] sorted = java.util.Arrays.copyOf(rtt, n);
        java.util.Arrays.sort(sorted);
        long limit = sorted[n / 5], best = sorted[0];
        long from = Long.MAX_VALUE;
        for (int i = 0; i < n; i++) from = Math.min(from, when[i]);
        int b = 0;
        for (int i = 1; i < n; i++) if (rtt[i] < rtt[b]) b = i;
        origin = now;
        base = offset[b];
        level = drift = 0;
        if (n < 40 || now - from < 15_000_000_000L) return;
        double w = 0, t = 0, o = 0, tt = 0, to = 0;
        for (int i = 0; i < n; i++) {
            if (rtt[i] > limit) continue;
            double k = 1 / (1 + Math.pow((rtt[i] - best) / 300_000.0, 2)), x = (when[i] - now) / 1e9, y = offset[i] - base;
            w += k; t += k * x; o += k * y; tt += k * x * x; to += k * x * y;
        }
        double spread = tt / w - t / w * t / w;
        double slope = spread < 25 ? 0 : (to / w - t / w * o / w) / spread;
        slope = Math.max(-MAX_DRIFT * 1e9, Math.min(MAX_DRIFT * 1e9, slope));
        level = o / w - slope * t / w;
        drift = slope / 1e9;
    }
}
