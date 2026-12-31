package com.flexstereo.app;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Ui ui;
    private String screen = "";
    private TextView status, now, detail;
    private Button updateButton;
    private HostScreen host;
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 250); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
    }
    @Override protected void onStart() {
        super.onStart();
        if (StereoService.instance == null && Updater.available == 0) Updater.check(this);
        handler.post(refresher);
    }
    @Override protected void onStop() { super.onStop(); handler.removeCallbacks(refresher); }
    @Override protected void onDestroy() { if (host != null) host.close(); super.onDestroy(); }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        ui = new Ui(this);
        if (host != null) host.build(ui);
        else screen = "";
    }

    @Override public void onBackPressed() {
        if (host != null && host.back()) return;
        if (StereoService.instance != null) moveTaskToBack(true); else super.onBackPressed();
    }

    private void refresh() {
        StereoService s = StereoService.instance;
        String want = s == null ? "home" : s.player != null ? "host" : "client";
        if (!want.equals(screen) || (host != null && host.service != s)) {
            screen = want;
            if (host != null) { host.close(); host = null; }
            if (s == null) showHome();
            else if (s.player != null) { host = new HostScreen(this, s); host.build(ui); }
            else showClient();
        }
        if (host != null) { host.refresh(); return; }
        if (s == null) {
            Ui.put(status, StereoService.startError);
            Ui.put(detail, "Version 1.0." + Updater.installed(this) + "  •  " + Updater.message);
            Ui.put(updateButton, Updater.available > 0 ? "Update to 1.0." + Updater.available : "Check for updates");
            updateButton.setEnabled(!Updater.busy);
            return;
        }
        Ui.put(status, s.client.status);
        Stream st = s.client.stream;
        Ui.put(now, st == null ? "Waiting for music" : st.title);
        Ui.put(detail, (s.client.channel == 0 ? "This phone plays LEFT" : "This phone plays RIGHT") + "\n" + sync(s)
                + String.format(Locale.US, "\nWi-Fi round trip %.1f ms", s.client.clock.rttMs()));
    }

    static String sync(StereoService s) {
        return String.format(Locale.US, "Timing error %.1f ms, corrections %d", s.out.renderer.errorMs, s.out.renderer.jumps);
    }

    private LinearLayout page() {
        LinearLayout l = ui.column();
        l.setPadding(ui.dp(24), ui.dp(16), ui.dp(24), ui.dp(16));
        l.setGravity(Gravity.CENTER_VERTICAL);
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setBackgroundColor(Ui.BG);
        s.addView(l);
        setContentView(s);
        return l;
    }

    private void showHome() {
        LinearLayout c = page();
        ArtView logo = new ArtView(this, ui.dp(20));
        c.addView(logo, new LinearLayout.LayoutParams(ui.dp(96), ui.dp(96)));
        c.addView(ui.space(12));
        c.addView(ui.text("FlexStereo", 32, Ui.WHITE));
        c.addView(ui.text("Connect each phone to its own speaker, and put both phones on the same Wi-Fi or hotspot.", 16, Ui.DIM));
        c.addView(ui.space(20));
        c.addView(ui.button("Host: this phone has the music", v -> begin("host", "")));
        c.addView(ui.space(12));
        EditText ip = new EditText(this);
        ip.setHint("Host address (only if searching fails)");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        c.addView(ui.button("Join: this is the second phone", v -> begin("client", ip.getText().toString().trim())));
        c.addView(ip);
        status = ui.text("", 14, 0xFFFFB4A8);
        c.addView(status);
        c.addView(ui.space(12));
        updateButton = ui.button("Check for updates", v -> { if (Updater.available > 0) Updater.install(this); else Updater.check(this); });
        c.addView(updateButton);
        detail = ui.text("", 13, Ui.DIM);
        c.addView(detail);
    }

    static String musicPermission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private void begin(String role, String address) {
        List<String> ask = new ArrayList<>();
        if (role.equals("host") && checkSelfPermission(musicPermission()) != PackageManager.PERMISSION_GRANTED) ask.add(musicPermission());
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        startForegroundService(new Intent(this, StereoService.class).putExtra(StereoService.ROLE, role).putExtra(StereoService.ADDRESS, address));
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { if (host != null) host.loadSongs(); }

    private void showClient() {
        LinearLayout c = page();
        ArtView logo = new ArtView(this, ui.dp(20));
        c.addView(logo, new LinearLayout.LayoutParams(ui.dp(96), ui.dp(96)));
        c.addView(ui.space(12));
        status = ui.text("", 16, Ui.ACCENT);
        now = ui.text("", 26, Ui.WHITE);
        detail = ui.text("", 14, Ui.DIM);
        c.addView(status); c.addView(now); c.addView(detail);
        c.addView(ui.space(16));
        c.addView(ui.text("Control the music from the host phone. The screen can be off.", 14, Ui.DIM));
        c.addView(ui.space(16));
        c.addView(ui.button("Disconnect", v -> stopService(new Intent(this, StereoService.class))));
    }
}
