package com.flexstereo.app;

import android.annotation.SuppressLint;
import android.media.*;
import java.util.*;

/** Plays chirps on both speakers, listens with this phone's microphone and sets the delay. */
final class AutoSync {
    /** What is happening, in words for the screen. */
    volatile String status = "";
    volatile boolean busy, failed;
    /** How far it has got, 0 to 1. */
    volatile float progress;
    private final StereoService service;
    private final HostPlayer p;

    AutoSync(StereoService s) { service = s; p = s.player; }

    void start() {
        if (busy) return;
        busy = true;
        progress = 0;
        status = "Starting…";
        new Thread(this::run, "auto-sync").start();
    }

    private void run() {
        boolean wasPlaying = p.playing && p.testMode() == 0;
        List<HostLink.Peer> peers = service.hostLink.peers();
        peers.removeIf(x -> x.phone == null);
        int n = peers.size();
        double[] offsets = new double[n], loud = new double[n];
        for (int i = 0; i < n; i++) { offsets[i] = peers.get(i).phone.offset; loud[i] = peers.get(i).phone.loud; }
        String problem = null;
        double apart = 0;
        try {
            if (n == 0) problem = "Connect another phone first.";
            for (int round = 0; round < 3 && problem == null; round++) {
                status = (round == 0 ? "Finding each speaker" : round == 1 ? "Measuring exactly" : "Checking the result") + " (" + (round + 1) + " of 3). Please keep quiet…";
                progress = (round + 0.5f) / 3; // the bar takes its time getting there
                boolean same = round > 0;
                p.playListen(same, peers);
                Net.sleep(round == 0 ? 3400 : 2000);
                progress = (round + 1) / 3f;
                SyncMeter.Result r = measure(n + 1, same);
                if (p.testMode() != HostPlayer.LISTEN) problem = "The measurement was interrupted. Try again.";
                else if (r == null) problem = round == 0 ? "Couldn't hear every speaker clearly. Turn the volume up, keep the room quiet and try again." : "The result didn't hold, so nothing was changed. Try again in a quieter room.";
                else {
                    double low = 0, high = 0;
                    for (int i = 0; i < n; i++) {
                        Phone x = peers.get(i).phone;
                        double late = r.late[i + 1];
                        x.offset -= late;
                        if (same) x.loud = 20 * Math.log10(r.level[i + 1] / r.level[0]);
                        low = Math.min(low, late); high = Math.max(high, late);
                        if (Math.abs(x.offset) > 900) problem = "The speakers are too far apart in time to fix. Reconnect them and try again.";
                    }
                    apart = high - low;
                    if (round == 2 && apart > 10) problem = "One speaker's timing keeps changing. Reconnect it and try again.";
                }
            }
        } catch (RuntimeException e) { problem = "Couldn't use the microphone. Close other apps that are using it and try again."; }
        if (p.testMode() == HostPlayer.LISTEN) p.pause();
        for (int i = 0; i < n; i++) {
            Phone x = peers.get(i).phone;
            if (problem != null) { x.offset = offsets[i]; x.loud = loud[i]; }
            else x.synced = true;
        }
        if (problem == null) service.saveTuning(); else p.sendSettings();
        if (wasPlaying && !p.playing) p.toggle();
        failed = problem != null;
        status = problem != null ? problem : String.format(Locale.US, "Done. The speakers were %.1f ms apart at the last check, and that is corrected too.%s", apart, loudness(peers));
        busy = false;
    }

    private String loudness(List<HostLink.Peer> peers) {
        double low = 0, high = 0;
        for (HostLink.Peer x : peers) { low = Math.min(low, x.phone.loud); high = Math.max(high, x.phone.loud); }
        if (high - low < 1) return " They are equally loud.";
        String d = String.format(Locale.US, " The loudest is %.0f dB above the quietest", high - low);
        return d + (p.matchLoudness ? ", so it is turned down to match." : ".");
    }

    @SuppressLint("MissingPermission")
    private SyncMeter.Result measure(int phones, boolean same) {
        if (p.testMode() != HostPlayer.LISTEN) return null;
        int min = AudioRecord.getMinBufferSize(SyncMeter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioManager am = service.getSystemService(AudioManager.class);
        boolean raw = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        AudioRecord r = new AudioRecord(raw ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SyncMeter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, SyncMeter.RATE));
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) { r.setPreferredDevice(d); break; }
            r.startRecording();
            short[] drop = new short[SyncMeter.RATE / 4], all = new short[SyncMeter.needed(phones, same)];
            r.read(drop, 0, drop.length);
            int at = 0;
            while (at < all.length) {
                int n = r.read(all, at, all.length - at);
                if (n <= 0) throw new IllegalStateException("no sound");
                at += n;
            }
            return SyncMeter.measure(all, phones, same);
        } finally { r.release(); }
    }
}
