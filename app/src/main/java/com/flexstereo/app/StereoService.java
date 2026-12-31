package com.flexstereo.app;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.net.wifi.WifiManager;
import android.os.*;

/** Keeps the audio and the connection alive while the screen is off. */
public final class StereoService extends Service {
    static final String ROLE = "role", ADDRESS = "address";
    static volatile StereoService instance;
    static volatile String startError = "";

    HostLink hostLink;
    HostPlayer player;
    ClientLink client;
    AudioOut out;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private WifiManager.MulticastLock multicast;
    private AudioFocusRequest focus;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() { if (player != null) player.tick(); handler.postDelayed(this, 200); }
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (player != null && player.playing) player.pause(); }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        showNotification();
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (instance != null) return START_NOT_STICKY;
        startError = "";
        String role = intent.getStringExtra(ROLE);
        if ("host".equals(role)) {
            hostLink = new HostLink(Build.MODEL, () -> { HostPlayer p = player; if (p != null) p.rejoin(); });
            player = new HostPlayer(this, hostLink);
            SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
            player.delay = sp.getInt("delay", 0);
            player.swapped = sp.getBoolean("swapped", false);
            player.hostVolume = sp.getFloat("hostVolume", 1);
            player.peerVolume = sp.getFloat("peerVolume", 1);
            try { hostLink.start(); }
            catch (java.io.IOException e) {
                startError = "Couldn't start the host. Close other copies of the app and try again.";
                hostLink = null; player = null;
                stopSelf();
                return START_NOT_STICKY;
            }
            out = new AudioOut(player);
            handler.post(ticker);
        } else {
            String a = intent.getStringExtra(ADDRESS);
            client = new ClientLink(Build.MODEL, a == null ? "" : a);
            ClientLink c = client;
            out = new AudioOut(new AudioOut.Source() {
                @Override public Stream stream() { return c.clock.ready() ? c.stream : null; }
                @Override public long clockOffsetNs() { return c.clock.offsetNs(); }
                @Override public int channel() { return c.channel; }
                @Override public float volume() { return c.volume; }
                @Override public int delayMs() { return c.delayMs; }
            });
            client.start();
        }
        out.start();
        holdLocks();
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        instance = this;
        return START_NOT_STICKY;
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
        getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("delay", player.delay).putBoolean("swapped", player.swapped)
                .putFloat("hostVolume", player.hostVolume).putFloat("peerVolume", player.peerVolume).apply();
        player.sendSettings();
    }

    private void showNotification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "Playback", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "play").setSmallIcon(R.drawable.ic_note)
                .setContentTitle("FlexStereo is running").setContentText("Tap to open").setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, n);
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (instance == this) {
            instance = null;
            unregisterReceiver(noisy);
            wake.release(); wifi.release(); multicast.release();
            getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        }
        if (out != null) out.stop();
        if (player != null) player.close();
        if (hostLink != null) hostLink.stop();
        if (client != null) client.stop();
        super.onDestroy();
    }
}
