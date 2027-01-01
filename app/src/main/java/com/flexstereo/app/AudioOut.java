package com.flexstereo.app;

import android.media.*;
import android.os.Process;

/** Plays through whichever speaker the phone is connected to, keeping to the shared clock. */
final class AudioOut {
    interface Source {
        Stream stream();
        /** Host clock minus this phone's clock. */
        long clockOffsetNs();
        int channel();
        double delayMs();
        /** 0 to 1. */
        float gain();
    }

    private static final int CHUNK = 1024;
    final Renderer renderer = new Renderer();
    private final Source source;
    private volatile boolean running = true;

    AudioOut(Source s) { source = s; }
    void start() { new Thread(this::loop, "audio-out").start(); }
    void stop() { running = false; }

    private static AudioTrack open(int rate) {
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min * 2, CHUNK * 4 * 4)).build();
        t.play();
        return t;
    }

    private void loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioTrack track = null;
        int rate = 44100;
        long written = 0, opened = 0;
        AudioTimestamp ts = new AudioTimestamp();
        short[] out = new short[CHUNK * 2];
        double delay = source.delayMs();
        while (running) {
            try {
                Stream s = source.stream();
                if (track == null || (s != null && s.rate != rate)) {
                    if (track != null) track.release();
                    track = null;
                    if (s != null) rate = s.rate;
                    track = open(rate);
                    written = 0;
                    opened = System.nanoTime();
                    renderer.reset();
                }
                if (delay != source.delayMs()) { delay = source.delayMs(); renderer.reset(); } // take up a new delay at once
                long now = System.nanoTime();
                boolean exact = track.getTimestamp(ts) && ts.framePosition > 0 && now - ts.nanoTime < 2_000_000_000L;
                double heard = exact ? ts.nanoTime + (written - ts.framePosition) * 1e9 / rate
                        : now + (written - (track.getPlaybackHeadPosition() & 0xffffffffL)) * 1e9 / rate;
                // Right after opening, the speaker's timing isn't known yet, so stay silent.
                if (s == null || (!exact && now - opened < 1_500_000_000L)) {
                    java.util.Arrays.fill(out, (short) 0);
                    renderer.reset();
                } else {
                    renderer.render(s, heard + source.clockOffsetNs() - source.delayMs() * 1e6, out, CHUNK, source.channel(), source.gain());
                }
                int n = track.write(out, 0, out.length);
                if (n < 0) { track.release(); track = null; Net.sleep(200); }
                else written += n / 2;
            } catch (RuntimeException e) {
                if (track != null) track.release();
                track = null;
                Net.sleep(500);
            }
        }
        if (track != null) track.release();
    }
}
