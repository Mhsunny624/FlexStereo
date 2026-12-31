package com.flexstereo.app;

/** Ring buffer of 16-bit stereo audio, addressed by absolute frame number. */
final class PcmBuffer {
    private final short[] data;
    private final int cap;
    private long start, end;

    PcmBuffer(int frames) { cap = frames; data = new short[frames * 2]; }

    synchronized void write(long frame, short[] src, int frames) {
        if (frame != end) { start = end = frame; }
        for (int i = 0; i < frames; i++) {
            int p = (int) ((frame + i) % cap) * 2;
            data[p] = src[i * 2];
            data[p + 1] = src[i * 2 + 1];
        }
        end = frame + frames;
        if (end - start > cap) start = end - cap;
    }

    synchronized long end() { return end; }

    /** Copies one channel (0 left, 1 right, 2 both mixed); missing audio is silence. */
    synchronized void read(long frame, float[] out, int frames, int channel) {
        for (int i = 0; i < frames; i++) {
            long f = frame + i;
            if (f < start || f >= end) { out[i] = 0; continue; }
            int p = (int) (f % cap) * 2;
            out[i] = channel == 2 ? (data[p] + data[p + 1]) * 0.5f : data[p + channel];
        }
    }
}
