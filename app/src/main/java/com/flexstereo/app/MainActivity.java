package com.flexstereo.app;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.os.*;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int DIM = 0xFF9AA5AB;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String screen = "";
    private TextView hostVolumeText, peerVolumeText, status, now, time, delayText, detail;
    private SeekBar hostVolume, peerVolume, seek, delayBar;
    private Button updateButton, playButton, swap, clicks, sides;
    private ArrayAdapter<Song> adapter;
    private boolean dragging;
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 300); }
    };

    @Override protected void onCreate(Bundle b) { super.onCreate(b); setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC); }
    @Override protected void onStart() { super.onStart(); if (StereoService.instance == null && Updater.available == 0) Updater.check(this); handler.post(refresher); }
    @Override protected void onStop() { super.onStop(); handler.removeCallbacks(refresher); }

    private void refresh() {
        StereoService s = StereoService.instance;
        String want = s == null ? "home" : s.player != null ? "host" : "client";
        if (!want.equals(screen)) {
            screen = want;
            if (s == null) showHome(); else if (s.player != null) showHost(s); else showClient();
        }
        if (s == null) { 
            status.setText(StereoService.startError);
            detail.setText("Version 1.0." + Updater.installed(this) + "  •  " + Updater.message);
            updateButton.setText(Updater.available > 0 ? "Update to 1.0." + Updater.available : "Check for updates");
            updateButton.setEnabled(!Updater.busy);
            return;
        }
        String sync = String.format(Locale.US, "Timing error %.1f ms, corrections %d", s.out.renderer.errorMs, s.out.renderer.jumps);
        if (s.player == null) {
            status.setText(s.client.status);
            Stream st = s.client.stream;
            now.setText(st == null ? "Waiting for music" : st.title);
            detail.setText((s.client.channel == 0 ? "This phone plays LEFT" : "This phone plays RIGHT") + "\n" + sync
                    + String.format(Locale.US, "\nWi-Fi round trip %.1f ms", s.client.clock.rttMs()));
            return;
        }
        HostPlayer p = s.player;
        List<String> ips = HostLink.addresses();
        status.setText(s.hostLink.connected() ? "Connected to " + s.hostLink.peerName()
                : "Waiting for the second phone. This phone's address: " + (ips.isEmpty() ? "no Wi-Fi or hotspot" : String.join(" or ", ips)));
        int test = p.testMode();
        Song song = p.song();
        now.setText(!p.error.isEmpty() ? p.error : test == HostPlayer.CLICKS ? "Sync clicks" : test == HostPlayer.SIDES
                ? "Left: one beep. Right: two beeps." : song == null ? "Choose a song" : song.title);
        playButton.setText(p.playing ? "Pause" : "Play");
        clicks.setText(test == HostPlayer.CLICKS ? "Stop clicks" : "Sync clicks");
        sides.setText(test == HostPlayer.SIDES ? "Stop check" : "Left/right check");
        swap.setText(p.swapped ? "This phone: RIGHT (tap to swap)" : "This phone: LEFT (tap to swap)");
        long dur = song == null ? 0 : song.durationMs, pos = Math.min(p.positionMs(), dur);
        if (test != 0) pos = 0;
        if (!dragging) { seek.setMax((int) Math.max(1, dur)); seek.setProgress((int) pos); time.setText(clock(pos) + " / " + clock(dur)); }
        detail.setText(sync);
        int hv = Math.round(p.hostVolume * 100), pv = Math.round(p.peerVolume * 100);
        hostVolumeText.setText((p.sameVolume ? "Volume on both phones: " : "This phone: ") + hv + "%");
        peerVolumeText.setText("Other phone: " + pv + "%");
        int separate = p.sameVolume ? View.GONE : View.VISIBLE;
        peerVolumeText.setVisibility(separate);
        peerVolume.setVisibility(separate);
        if (!hostVolume.isPressed()) hostVolume.setProgress(hv);
        if (!peerVolume.isPressed()) peerVolume.setProgress(pv);
    }

    private static String clock(long ms) { return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60); }

    private void showHome() {
        LinearLayout c = page();
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(text("FlexStereo", 32, Color.WHITE));
        c.addView(text("Connect each phone to its own speaker, and put both phones on the same Wi-Fi or hotspot.", 16, DIM));
        c.addView(space(20));
        c.addView(button("Host: this phone has the music", v -> begin("host", "")));
        c.addView(space(20));
        EditText ip = new EditText(this);
        ip.setHint("Host address (only if searching fails)");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        c.addView(button("Join: this is the second phone", v -> begin("client", ip.getText().toString().trim())));
        c.addView(ip);
        status = text("", 14, 0xFFFFB4A8);
        c.addView(status);
        c.addView(space(12));
        updateButton = button("Check for updates", v -> { if (Updater.available > 0) Updater.install(this); else Updater.check(this); });
        c.addView(updateButton);
        detail = text("", 13, DIM);
        c.addView(detail);
        setContentView(c);
    }

    private void begin(String role, String address) {
        List<String> ask = new ArrayList<>();
        String media = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (role.equals("host") && checkSelfPermission(media) != PackageManager.PERMISSION_GRANTED) ask.add(media);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        startForegroundService(new Intent(this, StereoService.class).putExtra(StereoService.ROLE, role).putExtra(StereoService.ADDRESS, address));
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { loadSongs(); }

    private void showHost(StereoService s) {
        HostPlayer p = s.player;
        LinearLayout c = page();
        status = text("", 14, 0xFF5EC8B8);
        c.addView(status);
        now = text("", 20, Color.WHITE);
        now.setMaxLines(2);
        c.addView(now);
        seek = new SeekBar(this);
        seek.setContentDescription("Song position");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int v, boolean user) { if (user) time.setText(clock(v) + " / " + clock(b.getMax())); }
            public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            public void onStopTrackingTouch(SeekBar b) { dragging = false; p.seek(b.getProgress()); }
        });
        c.addView(seek);
        time = text("", 13, DIM);
        c.addView(time);
        playButton = button("Play", v -> { s.requestFocus(); p.toggle(); });
        c.addView(row(button("Previous", v -> p.play(p.index - 1)), playButton, button("Next", v -> p.play(p.index + 1))));

        CheckBox same = new CheckBox(this);
        same.setText("Same volume on both phones");
        same.setChecked(p.sameVolume);
        same.setOnCheckedChangeListener((v, on) -> s.setSameVolume(on));
        c.addView(same);
        hostVolumeText = text("", 14, Color.WHITE);
        hostVolume = slider(100, Math.round(p.hostVolume * 100), v -> s.changeHostVolume(v / 100f), "Volume");
        peerVolumeText = text("", 14, Color.WHITE);
        peerVolume = slider(100, Math.round(p.peerVolume * 100), v -> s.changePeerVolume(v / 100f), "Other phone's volume");
        c.addView(hostVolumeText); c.addView(hostVolume); c.addView(peerVolumeText); c.addView(peerVolume);

        ListView list = new ListView(this);
        LinearLayout tune = new LinearLayout(this);
        tune.setOrientation(LinearLayout.VERTICAL);
        ScrollView tuneScroll = new ScrollView(this);
        tuneScroll.setBackgroundResource(R.color.bg);
        tuneScroll.addView(tune);
        tuneScroll.setVisibility(View.GONE);
        Button[] tab = new Button[1];
        tab[0] = button("Speaker setup", v -> {
            boolean open = tuneScroll.getVisibility() == View.GONE;
            tuneScroll.setVisibility(open ? View.VISIBLE : View.GONE);
            list.setVisibility(open ? View.GONE : View.VISIBLE);
            tab[0].setText(open ? "Back to songs" : "Speaker setup");
        });
        c.addView(row(tab[0], button("Disconnect", v -> stopService(new Intent(this, StereoService.class)))));

        swap = button("", v -> { p.swapped = !p.swapped; s.saveSettings(); });
        tune.addView(swap);
        sides = button("Left/right check", v -> test(s, HostPlayer.SIDES));
        clicks = button("Sync clicks", v -> test(s, HostPlayer.CLICKS));
        tune.addView(row(sides, clicks));
        tune.addView(text("Play the sync clicks and move the slider until two clicks become one.", 14, DIM));
        delayText = text("", 16, Color.WHITE);
        tune.addView(delayText);
        delayBar = slider(1000, p.delay + 500, v -> setDelay(s, v - 500), "Delay");
        tune.addView(delayBar);
        tune.addView(row(button("−5 ms", v -> nudge(s, -5)), button("Reset", v -> nudge(s, -p.delay)), button("+5 ms", v -> nudge(s, 5))));
        showDelay(p.delay);
        detail = text("", 12, DIM);
        tune.addView(detail);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        list.setAdapter(adapter);
        TextView empty = text("No songs found. Allow access to music in Android settings, or copy songs to this phone.", 15, DIM);
        list.setOnItemClickListener((a, v, i, id) -> { s.requestFocus(); p.play(i); });
        FrameLayout body = new FrameLayout(this);
        body.addView(empty);
        body.addView(list);
        body.addView(tuneScroll);
        list.setEmptyView(empty);
        c.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(c);
        loadSongs();
    }

    private void test(StereoService s, int kind) {
        if (s.player.testMode() == kind) s.player.pause();
        else { s.requestFocus(); s.player.playTest(kind); }
    }
    private void nudge(StereoService s, int by) { delayBar.setProgress(Math.max(0, Math.min(1000, s.player.delay + by + 500))); setDelay(s, delayBar.getProgress() - 500); }
    private void setDelay(StereoService s, int ms) { s.player.delay = ms; s.saveSettings(); showDelay(ms); }
    private void showDelay(int ms) {
        delayText.setText(ms == 0 ? "No delay" : ms > 0 ? "This phone's speaker delayed " + ms + " ms" : "Other speaker delayed " + -ms + " ms");
    }

    private void loadSongs() {
        StereoService s = StereoService.instance;
        if (s == null || s.player == null || adapter == null) return;
        String media = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(media) != PackageManager.PERMISSION_GRANTED) return;
        new Thread(() -> {
            List<Song> found = new ArrayList<>();
            try (Cursor q = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION},
                    MediaStore.Audio.Media.IS_MUSIC + "!=0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
                while (q != null && q.moveToNext()) {
                    String title = q.getString(1), artist = q.getString(2);
                    found.add(new Song(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, q.getLong(0)),
                            title == null ? "Unknown" : title, artist == null || artist.equals("<unknown>") ? "" : artist, q.getLong(3)));
                }
            } catch (RuntimeException ignored) { }
            handler.post(() -> {
                HostPlayer p = s.player;
                synchronized (p) {
                    Song current = p.song();
                    p.songs = found;
                    if (current != null) {
                        p.index = -1;
                        for (int i = 0; i < found.size(); i++) if (found.get(i).uri.equals(current.uri)) p.index = i;
                    }
                }
                adapter.clear();
                adapter.addAll(found);
            });
        }).start();
    }

    private void showClient() {
        LinearLayout c = page();
        c.setGravity(Gravity.CENTER_VERTICAL);
        status = text("", 16, 0xFF5EC8B8);
        now = text("", 26, Color.WHITE);
        detail = text("", 14, DIM);
        c.addView(status); c.addView(now); c.addView(detail);
        c.addView(space(16));
        c.addView(text("Control the music from the host phone. The screen can be off.", 14, DIM));
        c.addView(space(16));
        c.addView(button("Disconnect", v -> stopService(new Intent(this, StereoService.class))));
        setContentView(c);
    }

    private interface IntAction { void run(int v); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private LinearLayout page() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(16), dp(16), dp(8));
        return l;
    }
    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(dp(4), dp(4), dp(4), dp(4));
        return t;
    }
    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setOnClickListener(l);
        return b;
    }
    private View space(int h) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h))); return v; }
    private LinearLayout row(View... views) {
        LinearLayout l = new LinearLayout(this);
        for (View v : views) l.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        return l;
    }
    private SeekBar slider(int max, int value, IntAction a, String label) {
        SeekBar b = new SeekBar(this);
        b.setMax(max); b.setProgress(value); b.setContentDescription(label);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) a.run(v); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        return b;
    }
}
