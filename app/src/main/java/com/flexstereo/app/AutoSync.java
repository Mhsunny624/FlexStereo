package com.flexstereo.app;

import android.annotation.SuppressLint;
import android.media.*;

/** Plays chirps on both speakers, listens with this phone's microphone and sets the delay. */
final class AutoSync {
    /** What is happening, in words for the screen. */
    volatile String status = "";
    volatile boolean busy;
    private final StereoService service;
    private final HostPlayer p;

    AutoSync(StereoService s) { service = s; p = s.player; }

    void start() {
        if (busy) return;
        busy = true;
        status = "Starting…";
        new Thread(this::run, "auto-sync").start();
    }

    private void run() {
        boolean wasPlaying = p.playing && p.testMode() == 0;
        int before = p.delay;
        String result;
        try {
            p.playTest(HostPlayer.LISTEN);
            status = "Listening to both speakers. Please keep quiet…";
            Net.sleep(3200);
            double first = measure(5);
            if (Double.isNaN(first)) result = "Couldn't hear both speakers clearly. Put this phone between them, turn the volume up and try again.";
            else {
                int wanted = corrected(p.delay, first);
                if (Math.abs(wanted) > 500) result = "The speakers are too far apart in time to fix. Reconnect both speakers and try again.";
                else {
                    set(wanted);
                    status = "Checking the result…";
                    Net.sleep(2200);
                    double left = measure(4);
                    if (Double.isNaN(left) || Math.abs(left) > 25) {
                        set(before);
                        result = "The result didn't hold, so nothing was changed. Try again in a quieter room.";
                    } else {
                        set(Math.max(-500, Math.min(500, corrected(p.delay, left))));
                        result = "Done. Both speakers are in sync.";
                    }
                }
            }
        } catch (RuntimeException e) {
            set(before);
            result = "Couldn't use the microphone. Close other apps that are using it and try again.";
        }
        if (p.testMode() == HostPlayer.LISTEN) { p.pause(); if (wasPlaying) p.toggle(); }
        status = result;
        busy = false;
    }

    /** @param late how far the right speaker is behind the left one */
    private int corrected(int delay, double late) { return (int) Math.round(delay + (p.swapped ? -late : late)); }
    private void set(int ms) { p.delay = ms; service.saveSettings(); }

    @SuppressLint("MissingPermission")
    private double measure(int seconds) {
        if (p.testMode() != HostPlayer.LISTEN) return Double.NaN;
        int min = AudioRecord.getMinBufferSize(SyncMeter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioManager am = service.getSystemService(AudioManager.class);
        boolean raw = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        AudioRecord r = new AudioRecord(raw ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SyncMeter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, SyncMeter.RATE));
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) { r.setPreferredDevice(d); break; }
            r.startRecording();
            short[] drop = new short[SyncMeter.RATE / 4], all = new short[SyncMeter.RATE * seconds + SyncMeter.RATE / 4];
            r.read(drop, 0, drop.length);
            int at = 0;
            while (at < all.length) {
                int n = r.read(all, at, all.length - at);
                if (n <= 0) throw new IllegalStateException("no sound");
                at += n;
            }
            return SyncMeter.measure(all);
        } finally { r.release(); }
    }
}
