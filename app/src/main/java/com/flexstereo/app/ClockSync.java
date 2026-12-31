package com.flexstereo.app;

/** Host clock minus local clock, taken from the fastest of the recent round trips. */
final class ClockSync {
    private static final int N = 16;
    private final long[] offset = new long[N], rtt = new long[N];
    private int count;

    synchronized void add(long sent, long hostTime, long received) {
        int i = count++ % N;
        rtt[i] = received - sent;
        offset[i] = hostTime - (sent + (received - sent) / 2);
    }
    synchronized boolean ready() { return count >= 8; }
    synchronized void reset() { count = 0; }
    private int best() {
        int b = 0;
        for (int i = 1; i < Math.min(count, N); i++) if (rtt[i] < rtt[b]) b = i;
        return b;
    }
    synchronized long offsetNs() { return count == 0 ? 0 : offset[best()]; }
    synchronized double rttMs() { return count == 0 ? 0 : rtt[best()] / 1e6; }
}
