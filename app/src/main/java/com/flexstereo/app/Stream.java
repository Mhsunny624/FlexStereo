package com.flexstereo.app;

/** One continuous run of audio. Frame 0 is heard at startNs on the host clock. */
final class Stream {
    final int epoch, rate;
    final long startNs;
    final PcmBuffer buffer;
    final String title;

    Stream(int epoch, int rate, long startNs, String title) {
        this.epoch = epoch; this.rate = rate; this.startNs = startNs; this.title = title;
        buffer = new PcmBuffer(rate * 12);
    }
}
