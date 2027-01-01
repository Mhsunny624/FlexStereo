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
    /** The speakers being listened to, and how far each stands out from the background, in dB. */
    volatile List<Phone> speakers = new ArrayList<>();
    volatile double[] clear = new double[0];
    private final StereoService service;
    private final HostPlayer p;

    AutoSync(StereoService s) { service = s; p = s.player; }

    void start() {
        if (busy) return;
        busy = true;
        progress = 0;
        failed = false;
        status = "Starting…";
        new Thread(this::run, "auto-sync").start();
    }

    private static String name(Phone x) { return x.speaker.isEmpty() ? x.name : x.speaker; }

    private void run() {
        boolean wasPlaying = p.playing && p.testMode() == 0;
        List<HostLink.Peer> peers = service.hostLink.peers();
        peers.removeIf(x -> x.phone == null);
        int n = peers.size();
        double[] offsets = new double[n], loud = new double[n];
        for (int i = 0; i < n; i++) { offsets[i] = peers.get(i).phone.offset; loud[i] = peers.get(i).phone.loud; }
        List<Phone> all = new ArrayList<>();
        all.add(p.me);
        for (HostLink.Peer x : peers) all.add(x.phone);
        clear = new double[n + 1];
        speakers = all;
        String problem = null;
        double apart = 0;
        try {
            if (n == 0) problem = "Connect another phone first.";
            boolean play = true;
            // Steps: 0 finds the speakers, 1 measures exactly, 2 checks. A failed step is heard again before giving up.
            for (int step = 0, tries = 0, failures = 0; step < 3 && problem == null; tries++) {
                status = (step == 0 ? "Finding each speaker" : step == 1 ? "Measuring exactly" : "Checking the result") + (failures > 0 ? ", trying again" : "") + ". Please keep quiet…";
                progress = Math.max(progress, (step + 0.5f) / 3); // the bar takes its time getting there
                boolean same = step > 0;
                if (play) { p.playListen(same, peers); Net.sleep(step == 0 ? 3400 : 2000); }
                SyncMeter.Result r = measure(n + 1, same);
                if (p.testMode() != HostPlayer.LISTEN || r == null) { problem = "The measurement was interrupted. Try again."; break; }
                if (!r.fine()) {
                    play = false; // the same sound goes on, by now with steadier timing
                    if (++failures >= 2 && step > 0) { step = 0; play = true; failures = 1; }
                    else if (failures >= 3) problem = why(r, all);
                    if (tries >= 6) problem = why(r, all);
                    continue;
                }
                progress = Math.max(progress, (step + 1) / 3f);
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
                play = true;
                failures = 0;
                if (step == 2 && apart > 3 && tries < 6) continue; // not settled yet, so check once more
                if (step == 2 && apart > 10) problem = "One speaker's timing keeps changing. Reconnect it and try again.";
                step++;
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

    /** What went wrong, and what to do about it. */
    static String why(SyncMeter.Result r, List<Phone> all) {
        if (r.problem == SyncMeter.Result.NOTHING) return "Couldn't hear any speaker. Turn the volume up, and keep this phone's microphone uncovered.";
        if (r.problem == SyncMeter.Result.MOVING) return "The timing kept changing while listening. Wait a few seconds and try again. If it keeps happening, reconnect the speakers.";
        int loudest = 0;
        for (int i = 1; i < all.size(); i++) if (r.clear[i] > r.clear[loudest]) loudest = i;
        String quiet = name(all.get(r.quiet));
        return "Couldn't hear " + quiet + (loudest == r.quiet ? "" : " next to " + name(all.get(loudest))) + ". Move this phone closer to " + quiet + ", or turn that speaker up, and try again.";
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
                SyncMeter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, SyncMeter.RATE * 8)); // four seconds, so nothing is lost while working out the levels
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) { r.setPreferredDevice(d); break; }
            r.startRecording();
            short[] drop = new short[SyncMeter.RATE / 4], all = new short[SyncMeter.needed(phones, same)];
            r.read(drop, 0, drop.length);
            int at = 0, turn = 0;
            while (at < all.length) {
                int n = r.read(all, at, Math.min(all.length - at, SyncMeter.RATE / 4));
                if (n <= 0) throw new IllegalStateException("no sound");
                at += n;
                if (p.testMode() != HostPlayer.LISTEN) return null;
                double[] now = SyncMeter.clear(all, at, turn, phones, same);
                if (now != null) { clear = now; turn++; }
            }
            return SyncMeter.measure(all, phones, same);
        } finally { r.release(); }
    }
}
