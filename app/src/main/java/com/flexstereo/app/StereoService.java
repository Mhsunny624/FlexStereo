package com.flexstereo.app;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.*;
import android.media.session.*;
import android.net.wifi.WifiManager;
import android.os.*;
import java.util.List;

/** Keeps the audio and the connection alive while the screen is off. */
public final class StereoService extends Service {
    static final String ROLE = "role", ADDRESS = "address";
    static volatile StereoService instance;
    static volatile String startError = "";

    HostLink hostLink;
    HostPlayer player;
    ClientLink client;
    AudioOut out;
    AutoSync autoSync;
    private VolumeControl volume;
    private MediaSession session;
    private Song shownSong;
    private Bitmap sessionArt;
    private boolean shownPlaying;
    private long shownPos = -10000, shownAt;
    private float appliedVolume = -1;
    private float[] appliedEq;
    private int ticks, ticks2;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private WifiManager.MulticastLock multicast;
    private AudioFocusRequest focus;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (client != null && client.exit) { exit(); return; } // the host closed the app on every phone
            if (client != null && client.ended) { startError = client.full ? "Four phones are already connected to that host." : "The host phone disconnected."; stopSelf(); return; }
            if (player != null) {
                player.tick();
                if (player.asleep) { exit(); return; }
                countPlay();
                if (player.playing && ++ticks % 25 == 0) savePlace();
            }
            if (ticks2++ % 8 == 0) checkSpeaker();
            if (client != null && ticks2 % 50 == 1) checkBattery();
            if (client != null && client.eq != appliedEq) { appliedEq = client.eq; out.renderer.eq.set(appliedEq); }
            pollVolume();
            updateSession();
            handler.postDelayed(this, 200);
        }
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (player != null && player.playing) player.pause(); }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (instance != null && intent != null && intent.getAction() != null) { control(intent.getAction()); return START_NOT_STICKY; }
        showNotification();
        if (intent == null || intent.getStringExtra(ROLE) == null) { stopSelf(); return START_NOT_STICKY; }
        if (instance != null) return START_NOT_STICKY;
        startError = "";
        String role = intent.getStringExtra(ROLE);
        if ("host".equals(role)) {
            hostLink = new HostLink(Build.MODEL, new HostLink.Listener() {
                @Override public void onJoined(HostLink.Peer p) {
                    HostPlayer h = player;
                    if (h == null) return;
                    welcome(p.phone);
                    handler.post(() -> unwarn(p.phone, 2));
                    h.rejoin();
                }
                @Override public void onVolume(HostLink.Peer p, float v) { handler.post(() -> peerVolumeChanged(p.phone, v)); }
                @Override public void onReady(HostLink.Peer p) { handler.post(() -> tellPeer(p, true)); }
                @Override public void onEqReady(HostLink.Peer p) { handler.post(() -> applyEq()); }
                @Override public void onSpeaker(HostLink.Peer p) { handler.post(() -> { if (player != null) { recall(p.phone); player.sendSettings(); speakerChanged(p.phone); } }); }
                @Override public void onBattery(HostLink.Peer p) { handler.post(() -> batteryChanged(p.phone)); }
                @Override public void onLeft(HostLink.Peer p) { handler.post(() -> { if (player != null) { player.sendSettings(); phoneLeft(p.phone); } }); }
                @Override public void onCommand(int c) { handler.post(() -> control(c == 0 ? "toggle" : c == 1 ? "next" : "previous")); }
            });
            player = new HostPlayer(this, hostLink);
            SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
            player.me.channel = sp.getInt("side_host", sp.getBoolean("swapped", false) ? Phone.RIGHT : Phone.LEFT);
            player.me.speaker = speakerName();
            player.matchLoudness = sp.getBoolean("matchLoudness", true);
            player.crossfade = sp.getInt("crossfade", 0);
            player.evenVolume = sp.getBoolean("evenVolume", true);
            player.queue.setShuffle(sp.getBoolean("shuffle", false));
            player.queue.repeat = sp.getInt("repeat", PlayQueue.OFF);
            player.sameVolume = sp.getBoolean("sameVolume", true);
            volume = new VolumeControl(device(), true);
            player.me.volume = volume.current();
            try { hostLink.start(); }
            catch (java.io.IOException e) {
                startError = "Couldn't start the host. Close other copies of the app and try again.";
                hostLink = null; player = null;
                stopSelf();
                return START_NOT_STICKY;
            }
            out = new AudioOut(player);
            applyEq();
            autoSync = new AutoSync(this);
            startSession();
        } else {
            String a = intent.getStringExtra(ADDRESS);
            client = new ClientLink(Build.MODEL.replace("|", " ") + "|" + phoneId(), a == null ? "" : a);
            client.setSpeaker(speakerName());
            volume = new VolumeControl(device(), false);
            ClientLink c = client;
            out = new AudioOut(new AudioOut.Source() {
                @Override public Stream stream() { return c.clock.ready() ? c.stream : null; }
                @Override public long clockOffsetNs() { return c.clock.offsetNs(); }
                @Override public int channel() { return c.channel; }
                @Override public double delayMs() { return c.delayMs; }
                @Override public float gain() { return c.gain; }
            });
            client.start();
        }
        out.start();
        handler.post(ticker);
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("role", client == null ? "host" : "client").apply();
        holdLocks();
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        instance = this;
        return START_NOT_STICKY;
    }

    // ---- Warnings about the other phones ----

    private void checkBattery() {
        Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level >= 0 && scale > 0) client.setBattery(level * 100 / scale, i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
    }
    private final java.util.Set<String> lowBattery = new java.util.HashSet<>();
    private void batteryChanged(Phone x) {
        if (x.low()) { if (lowBattery.add(x.id)) warn(x, 0, x.name + "'s battery is low", "It has about " + x.battery + "% left. Plug it in to keep both sides playing."); }
        else if (x.charging || x.battery > 20) { if (lowBattery.remove(x.id)) unwarn(x, 0); }
    }
    private void speakerChanged(Phone x) {
        if (!x.speaker.isEmpty()) { x.had = x.speaker; if (x.lost) { x.lost = false; unwarn(x, 1); } return; }
        if (x.had.isEmpty() || x.lost) return;
        handler.postDelayed(() -> { // speakers sometimes drop out for a moment
            if (!x.speaker.isEmpty() || x.lost || player == null || !player.phones().contains(x)) return;
            x.lost = true;
            warn(x, 1, x.had + " disconnected", "Connect it to " + x.name + " again in Bluetooth settings.");
        }, 4000);
    }
    private void phoneLeft(Phone x) {
        lowBattery.remove(x.id);
        unwarn(x, 0); unwarn(x, 1);
        handler.postDelayed(() -> {
            if (player == null) return;
            for (Phone o : player.phones()) if (o.id.equals(x.id)) return; // it came back
            warn(x, 2, x.name + " disconnected", (x.had.isEmpty() ? "Its speaker" : x.had) + " has stopped playing. Open FlexStereo on that phone to join again.");
        }, 6000);
    }
    private void warn(Phone x, int kind, String title, String text) {
        NotificationManager m = getSystemService(NotificationManager.class);
        NotificationChannel c = new NotificationChannel("warnings", "Warnings about other phones", NotificationManager.IMPORTANCE_HIGH);
        c.setSound(null, null); // it would be heard through the speakers
        c.enableVibration(true);
        m.createNotificationChannel(c);
        m.notify(x.id, 10 + kind, new Notification.Builder(this, "warnings").setSmallIcon(R.drawable.ic_note).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setTimeoutAfter(30 * 60_000)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
    }
    private void unwarn(Phone x, int kind) { getSystemService(NotificationManager.class).cancel(x.id, 10 + kind); }

    private Song counting;
    private long countedAt;
    private boolean counted;
    /** A song counts as played after half a minute, or half of a short one. */
    private void countPlay() {
        Song s = player.song();
        if (s == null || !player.playing || player.testMode() != 0) return;
        long at = player.positionMs();
        if (s != counting || at < 3000 && countedAt > 20000) { counting = s; counted = false; }
        countedAt = at;
        if (counted || at < Math.min(30000, s.durationMs / 2)) return;
        counted = true;
        new Saved(this).heard(s.id);
    }

    private VolumeControl.Device device() {
        AudioManager am = getSystemService(AudioManager.class);
        return new VolumeControl.Device() {
            @Override public int get() { return am.getStreamVolume(AudioManager.STREAM_MUSIC); }
            @Override public int max() { return am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); }
            @Override public void set(int step) {
                try { am.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0); } catch (SecurityException ignored) { }
            }
            @Override public String speaker() {
                StringBuilder b = new StringBuilder();
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    if (bluetooth(d)) b.append(d.getId()).append(',');
                }
                return b.toString();
            }
        };
    }

    private void pollVolume() {
        if (volume == null) return;
        if (client != null) {
            float v = client.volume;
            if (v != appliedVolume) { appliedVolume = v; if (v >= 0) volume.set(v); }
        }
        float changed = volume.poll(SystemClock.elapsedRealtime());
        if (changed < 0) return;
        if (client != null) { client.volume = appliedVolume = changed; client.reportVolume(changed); }
        else if (player != null) {
            player.me.volume = changed;
            if (player.sameVolume) changeAll(changed);
        }
    }

    private String phoneId() {
        SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
        String id = sp.getString("phoneId", "");
        if (id.isEmpty()) { id = Long.toHexString(new java.security.SecureRandom().nextLong()); sp.edit().putString("phoneId", id).apply(); }
        return id;
    }

    /** Gives a phone that has just joined its side, volume and delay. */
    private void welcome(Phone x) {
        int left = 0, right = 0;
        for (Phone o : player.phones()) if (o != x) { if (o.channel == Phone.LEFT) left++; else if (o.channel == Phone.RIGHT) right++; }
        x.channel = getSharedPreferences("settings", MODE_PRIVATE).getInt("side_" + x.id, left <= right ? Phone.LEFT : Phone.RIGHT);
        x.volume = player.me.volume;
        recall(x);
    }
    void setSide(Phone x, int side) {
        x.channel = side;
        getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("side_" + x.id, side).apply();
        player.sendSettings();
    }

    private String tuneKey(Phone x) { return "tune_" + player.me.speaker + "|" + x.id + "|" + x.speaker; }
    /** Uses the delay and loudness measured earlier for this pair of speakers, if any. */
    private void recall(Phone x) {
        if (x == player.me) return;
        SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
        String[] v = sp.getString(tuneKey(x), "").split(",");
        x.synced = false;
        x.remembered = v.length == 2;
        try {
            x.offset = x.remembered ? Double.parseDouble(v[0]) : -sp.getInt("delay", 0); // "delay" is from versions for two phones
            x.loud = x.remembered ? Double.parseDouble(v[1]) : 0;
        } catch (NumberFormatException e) { x.offset = x.loud = 0; }
    }
    void saveTuning() {
        SharedPreferences.Editor e = getSharedPreferences("settings", MODE_PRIVATE).edit();
        for (Phone x : player.phones()) if (x != player.me) e.putString(tuneKey(x), x.offset + "," + x.loud);
        e.apply();
        player.sendSettings();
    }
    /** Notices when this phone moves to another speaker. */
    private void checkSpeaker() {
        String now = speakerName();
        if (client != null) { client.setSpeaker(now); return; }
        if (player == null || now.equals(player.me.speaker)) return;
        player.me.speaker = now;
        for (Phone x : player.phones()) recall(x);
        player.sendSettings();
    }

    private void changeAll(float v) { for (Phone x : player.phones()) x.volume = v; player.sendSettings(); }
    /** Host only: volume of one phone, or of all when they are kept the same. */
    void changeVolume(Phone x, float v) {
        x.volume = v;
        if (x == player.me || player.sameVolume) volume.set(v);
        if (player.sameVolume) changeAll(v); else player.sendSettings();
    }

    /** That phone's own buttons were used. It already has this volume, so nothing is sent back to it. */
    private void peerVolumeChanged(Phone from, float v) {
        if (player == null || instance != this) return;
        from.volume = v;
        if (!player.sameVolume) return;
        for (Phone x : player.phones()) x.volume = v;
        volume.set(v);
        player.sendSettings(from);
    }
    void setSameVolume(boolean same) {
        player.sameVolume = same;
        if (same) for (Phone x : player.phones()) x.volume = player.me.volume;
        saveSettings();
    }

    private void holdLocks() {
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FlexStereo:play");
        wake.acquire(12 * 60 * 60 * 1000L);
        WifiManager w = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifi = w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FlexStereo");
        wifi.acquire();
        multicast = w.createMulticastLock("FlexStereo");
        multicast.acquire();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(change -> {
                    if ((change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                            && player != null && player.playing) player.pause();
                }, handler).build();
        requestFocus();
    }

    void requestFocus() { getSystemService(AudioManager.class).requestAudioFocus(focus); }

    void saveSettings() {
        getSharedPreferences("settings", MODE_PRIVATE).edit()
                .putBoolean("sameVolume", player.sameVolume).putBoolean("matchLoudness", player.matchLoudness)
                .putBoolean("shuffle", player.queue.shuffle()).putInt("repeat", player.queue.repeat).apply();
        player.sendSettings();
    }

    /** Uses the saved equalizer settings on both phones. */
    void applyEq() {
        if (player == null || out == null) return;
        Saved s = new Saved(this);
        float[] g = s.eqOn() ? s.eq() : new float[Equalizer.SIZE];
        out.renderer.eq.set(g);
        for (HostLink.Peer p : hostLink.peers()) hostLink.sendEq(p, g);
    }

    void refreshWidget() { Widget.update(this, shownSong, sessionArt, shownPlaying); }

    void saveQueue() {
        List<Song> l;
        synchronized (player) { l = player.queue.items(); }
        new Saved(this).saveQueue(l.size() > 3000 ? l.subList(0, 3000) : l);
        savePlace();
    }
    private void savePlace() {
        Song s = player.song();
        if (s != null) new Saved(this).savePlace(s.id, player.testMode() == 0 ? player.positionMs() : 0);
    }

    /** Stops the music and closes the app, on the other phones too when this is the host. */
    void exit() {
        if (hostLink != null) hostLink.exiting = true;
        for (ActivityManager.AppTask t : getSystemService(ActivityManager.class).getAppTasks()) t.finishAndRemoveTask();
        stopSelf();
    }
    /** The app was swiped away from the recent apps. */
    @Override public void onTaskRemoved(Intent root) { if (hostLink != null) hostLink.exiting = true; stopSelf(); }

    private void control(String action) {
        if (action.equals("exit")) { exit(); return; }
        if (player == null) return;
        switch (action) {
            case "toggle": requestFocus(); player.toggle(); break;
            case "next": requestFocus(); player.next(); break;
            case "previous": requestFocus(); player.previous(); break;
        }
    }

    /** Shows the current song on the other phones too. */
    private void tellPeers(boolean song) { if (hostLink != null) for (HostLink.Peer p : hostLink.peers()) tellPeer(p, song); }
    private void tellPeer(HostLink.Peer p, boolean song) {
        if (hostLink == null) return;
        if (song && shownSong != null) {
            hostLink.sendSong(p, shownSong.title, shownSong.artist);
            sendArt(p);
        }
        hostLink.sendState(p, shownPlaying);
    }
    private void sendArt(HostLink.Peer to) {
        if (sessionArt == null) return;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        sessionArt.compress(Bitmap.CompressFormat.JPEG, 82, o);
        hostLink.sendArt(to, o.toByteArray());
    }

    /** Name of the Bluetooth speaker this phone is using, or empty. */
    String speakerName() {
        for (AudioDeviceInfo d : getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if (bluetooth(d)) return d.getProductName().toString();
        return "";
    }
    private static boolean bluetooth(AudioDeviceInfo d) {
        int t = d.getType();
        return t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 || t == 27; // 26, 27: Bluetooth LE
    }

    private void startSession() {
        session = new MediaSession(this, "FlexStereo");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (!player.playing) control("toggle"); }
            @Override public void onPause() { if (player.playing) player.pause(); }
            @Override public void onStop() { onPause(); }
            @Override public void onSkipToNext() { control("next"); }
            @Override public void onSkipToPrevious() { control("previous"); }
            @Override public void onCustomAction(String name, android.os.Bundle extras) { control(name); }
            @Override public void onSeekTo(long ms) { player.seek(ms); }
        }, handler);
        session.setActive(true);
    }

    /** Keeps the notification and lock screen in step with the player. */
    private void updateSession() {
        if (session == null) return;
        Song song = player.song();
        boolean playing = player.playing && player.testMode() == 0;
        long pos = player.positionMs(), now = SystemClock.elapsedRealtime();
        long expected = shownPos + (shownPlaying ? now - shownAt : 0);
        if (song == shownSong && playing == shownPlaying && Math.abs(pos - expected) < 1500) return;
        boolean changed = song != shownSong;
        shownSong = song; shownPlaying = playing; shownPos = pos; shownAt = now;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SEEK_TO
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .addCustomAction("exit", "Exit", R.drawable.ic_power)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, playing ? 1 : 0).build());
        if (song != null) { if (changed) saveQueue(); else savePlace(); }
        if (changed) {
            sessionArt = null;
            if (song != null) new Saved(this).played(song.id);
            if (song != null) Art.load(this, song, 512, b -> {
                if (session == null || shownSong != song || b == null) return;
                sessionArt = b;
                for (HostLink.Peer p : hostLink.peers()) sendArt(p);
                setMetadata(song);
                showNotification();
                Widget.update(this, shownSong, sessionArt, shownPlaying);
            });
            setMetadata(song);
        }
        tellPeers(changed);
        showNotification();
        Widget.update(this, song, sessionArt, playing);
    }

    private void setMetadata(Song s) {
        MediaMetadata.Builder m = new MediaMetadata.Builder();
        if (s != null) m.putString(MediaMetadata.METADATA_KEY_TITLE, s.title).putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album).putLong(MediaMetadata.METADATA_KEY_DURATION, s.durationMs);
        if (sessionArt != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, sessionArt);
        session.setMetadata(m.build());
    }

    private Notification.Action action(int icon, String label, String name) {
        PendingIntent p = PendingIntent.getService(this, 0, new Intent(this, StereoService.class).setAction(name), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, p).build();
    }

    private void showNotification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "Playback", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b = new Notification.Builder(this, "play").setSmallIcon(R.drawable.ic_note)
                .setContentTitle("FlexStereo is running").setContentText("Tap to open").setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (session != null && shownSong != null) b.setContentTitle(shownSong.title).setContentText(shownSong.artist).setLargeIcon(sessionArt)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false)
                .addAction(action(R.drawable.ic_prev, "Previous", "previous"))
                .addAction(action(shownPlaying ? R.drawable.ic_pause : R.drawable.ic_play, shownPlaying ? "Pause" : "Play", "toggle"))
                .addAction(action(R.drawable.ic_next, "Next", "next"))
                .addAction(action(R.drawable.ic_power, "Exit", "exit"))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        else b.addAction(action(R.drawable.ic_power, "Exit", "exit"));
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, n);
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (player != null) { savePlace(); Widget.update(this, shownSong, sessionArt, false, false); }
        if (instance == this) {
            instance = null;
            unregisterReceiver(noisy);
            wake.release(); wifi.release(); multicast.release();
            getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        }
        if (session != null) { session.release(); session = null; }
        if (out != null) out.stop();
        if (player != null) player.close();
        if (hostLink != null) hostLink.stop();
        if (client != null) client.stop();
        super.onDestroy();
    }
}
