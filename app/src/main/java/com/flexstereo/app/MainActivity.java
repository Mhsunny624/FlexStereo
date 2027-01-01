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
    // First screen
    private TextView problem, version;
    private Button updateButton;
    // Second phone
    private TextView side, state, title, artist;
    private View stateDot, songCard, controls;
    private SpeakerView speaker;
    private ArtView art;
    private Backdrop backdrop;
    private ImageButton playButton;
    private byte[] shownArt;
    private TextView scan;
    private boolean autoConnect;
    private HostScreen host;
    private UpdateBox updateBox;
    private Blob waiting;
    private android.app.AlertDialog question;
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 250); }
    };

    @Override protected void onCreate(Bundle b) {
        Ui.useTheme(this);
        super.onCreate(b);
        ui = new Ui(this);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
    }
    @Override protected void onStart() {
        super.onStart();
        Updater.checkSometimes(this);
        autoConnect = true;
        handler.post(refresher);
    }
    /** Takes up the same role as last time. */
    @Override protected void onResume() {
        super.onResume();
        if (!autoConnect) return;
        autoConnect = false;
        SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        String role = p.getString("role", "");
        if (StereoService.instance == null && p.getBoolean("auto", true) && !role.isEmpty()) begin(role, role.equals("client") ? p.getString("address", "") : "");
    }
    @Override protected void onStop() { super.onStop(); handler.removeCallbacks(refresher); }
    @Override protected void onDestroy() { if (question != null) question.dismiss(); if (updateBox != null) updateBox.dialog.dismiss(); if (host != null) host.destroy(); super.onDestroy(); }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (getSharedPreferences("settings", MODE_PRIVATE).getInt("theme", 0) == Ui.SYSTEM && Ui.day == ((c.uiMode & 0x30) == 0x20)) { recreate(); return; }
        ui = new Ui(this);
        if (host != null) host.build(ui);
        else { screen = ""; refresh(); }
    }

    @Override public void onBackPressed() {
        if (host != null && host.back()) return;
        askToExit();
    }
    private void askToExit() {
        StereoService s = StereoService.instance;
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this).setTitle("Exit FlexStereo?");
        if (s == null) b.setNegativeButton("Cancel", null);
        else {
            b.setMessage(s.player != null ? s.hostLink.connected() ? "The music stops, and FlexStereo closes on the other phones too." : "The music stops and the app closes."
                    : "This speaker stops. The host phone keeps playing.");
            b.setNegativeButton("Keep playing", (d, w) -> moveTaskToBack(true));
        }
        b.setPositiveButton("Exit", (d, w) -> { StereoService now = StereoService.instance; if (now != null) now.exit(); else finishAndRemoveTask(); });
        if (question != null) question.dismiss();
        question = b.show();
        ui.style(question);
    }

    private void refresh() {
        StereoService s = StereoService.instance;
        String want = s == null ? "home" : s.player != null ? "host" : "client";
        if (!want.equals(screen) || (host != null && host.service != s)) {
            screen = want;
            if (host != null) { host.destroy(); host = null; }
            if (s == null) showHome();
            else if (s.player != null) { host = new HostScreen(this, s); host.build(ui); }
            else showClient();
        }
        if (host != null) { host.refresh(); return; }
        if (s == null) {
            Ui.put(problem, StereoService.startError);
            Ui.show(problem, !StereoService.startError.isEmpty());
            Ui.put(version, "Version 1.0." + Updater.installed(this) + (Updater.message.isEmpty() ? "" : "\n" + Updater.message));
            Ui.show(updateButton, Updater.available > 0);
            Ui.put(updateButton, "Update to 1.0." + Updater.available);
            updateButton.setEnabled(!Updater.busy);
        } else refreshClient(s.client);
    }

    void update() {
        if (updateBox != null) updateBox.dialog.dismiss();
        Updater.install(this);
        updateBox = new UpdateBox(this, ui);
    }

    static String sync(StereoService s) {
        return String.format(Locale.US, "Timing error %.1f ms, corrections %d", s.out.renderer.errorMs, s.out.renderer.jumps);
    }

    private void showHome() {
        String role = getSharedPreferences("settings", MODE_PRIVATE).getString("role", "");
        LinearLayout c = ui.column();
        SpeakerView l = new SpeakerView(this, Ui.GLOW, null), r = new SpeakerView(this, Ui.ORANGE, null);
        LinearLayout logo = ui.line();
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(ui.dp(42), ui.dp(58));
        right.setMarginStart(ui.dp(12));
        logo.addView(l, new LinearLayout.LayoutParams(ui.dp(42), ui.dp(58)));
        logo.addView(r, right);
        c.addView(logo);
        c.addView(ui.space(18));
        c.addView(ui.heading("Two phones,\none stereo.", 38));
        c.addView(ui.text("Connect each phone to its own speaker first.", 16, Ui.DIM));
        if (!role.isEmpty()) {
            boolean host = role.equals("host");
            LinearLayout words = ui.column();
            words.addView(ui.bold(ui.text(host ? "Continue as host" : "Continue as second phone", 21, Ui.ON_ACCENT)));
            words.addView(ui.text(host ? "This phone played the music last time" : "This phone joined last time", 15, Ui.ON_ACCENT));
            LinearLayout go = ui.line();
            go.setPadding(ui.dp(16), ui.dp(16), ui.dp(20), ui.dp(16));
            go.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            go.addView(ui.image(R.drawable.ic_arrow, 28, Ui.ON_ACCENT));
            c.addView(ui.card(go, Ui.ACCENT, 26, v -> begin(role, "")), ui.wide(-2, 26));
        }
        TextView choose = ui.bold(ui.text(role.isEmpty() ? "What does this phone do?" : "Or choose what this phone does", 15, Ui.WHITE));
        c.addView(choose, ui.wide(-2, 24));
        LinearLayout cards = ui.line();
        cards.setGravity(Gravity.FILL_VERTICAL);
        cards.addView(roleCard("Host", "Has the music and the controls", Ui.GLOW, v -> begin("host", "")), new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -1, 1);
        second.setMarginStart(ui.dp(12));
        cards.addView(roleCard("Join", "Plays the other side of the music", Ui.ORANGE, v -> begin("client", "")), second);
        c.addView(cards, ui.wide(-2, 10));
        if (!role.isEmpty()) {
            SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
            Switch auto = ui.toggle("Connect when I open the app", sp.getBoolean("auto", true));
            auto.setOnCheckedChangeListener((v, yes) -> sp.edit().putBoolean("auto", yes).apply());
            c.addView(auto, ui.wide(56, 12));
        }
        problem = ui.text("", 14, Ui.RED);
        c.addView(problem, ui.wide(-2, 12));
        updateButton = ui.button("", v -> update());
        c.addView(updateButton, ui.wide(-2, 16));
        c.addView(new View(this), new LinearLayout.LayoutParams(1, ui.dp(12), 1));
        version = ui.text("", 14, Ui.DIM);
        version.setMinHeight(ui.dp(48));
        version.setGravity(Gravity.CENTER_VERTICAL);
        version.setOnClickListener(v -> Updater.check(this));
        TextView help = ui.bold(ui.text("Need help connecting?", 14, Ui.ACCENT));
        help.setMinHeight(ui.dp(48));
        help.setGravity(Gravity.CENTER_VERTICAL);
        help.setOnClickListener(v -> showHelp());
        LinearLayout foot = ui.line();
        foot.addView(version, new LinearLayout.LayoutParams(0, -2, 1));
        foot.addView(help);
        c.addView(foot);
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setBackgroundColor(Ui.BG);
        s.addView(c);
        Ui.edge(this, s, false, top -> c.setPadding(ui.dp(22), top + ui.dp(24), ui.dp(22), ui.dp(12)));
    }

    private View roleCard(String name, String what, int color, View.OnClickListener l) {
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(14), ui.dp(16), ui.dp(12), ui.dp(16));
        c.addView(new SpeakerView(this, color, null), new LinearLayout.LayoutParams(ui.dp(44), ui.dp(61)));
        c.addView(ui.bold(ui.text(name, 19, Ui.WHITE)), ui.wide(-2, 10));
        c.addView(ui.text(what, 14, Ui.DIM));
        return ui.card(c, Ui.PANEL, 24, l);
    }

    private void showHelp() {
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(24), ui.dp(16), ui.dp(24), 0);
        String[] steps = {"Connect this phone to one speaker in Bluetooth settings, and the other phone to the other speaker.",
                "Put both phones on the same Wi-Fi, or turn on one phone's hotspot and join it with the other.",
                "Tap Host on the phone with the music, and Join on the other.",
                "If you hear an echo, open Speakers on the host and tap Sync automatically."};
        for (int i = 0; i < steps.length; i++) c.addView(ui.text((i + 1) + ".  " + steps[i], 15, Ui.WHITE), ui.wide(-2, 6));
        c.addView(ui.text("Still searching? Scan the code under Speakers on the host, or type the address shown there:", 15, Ui.DIM), ui.wide(-2, 14));
        EditText ip = new EditText(this);
        ip.setHint("Host address");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        c.addView(ip);
        ScrollView s = new ScrollView(this);
        s.addView(c);
        android.app.AlertDialog box = new android.app.AlertDialog.Builder(this).setTitle("How to connect").setView(s).setNegativeButton("Close", null).setNeutralButton("Scan code", (d, w) -> scan())
                .setPositiveButton("Join address", (d, w) -> { if (ip.length() > 0) begin("client", ip.getText().toString().replaceAll("[^0-9.,]", "")); }).show();
        ui.style(box);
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

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (host == null) return;
        if (code == 2) host.microphone(results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED);
        else host.loadSongs();
    }

    void disconnect() { stopService(new Intent(this, StereoService.class)); }
    private void scan() { startActivityForResult(new Intent(this, ScanActivity.class), 3); }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != 3) return;
        autoConnect = false;
        if (result != RESULT_OK || data == null) return;
        String address = data.getStringExtra(ScanActivity.ADDRESS);
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("address", address).apply();
        StereoService s = StereoService.instance;
        if (s != null && s.client != null) s.client.setAddress(address);
        else if (s == null) begin("client", address);
    }

    private void showClient() {
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        StereoService service = StereoService.instance;
        ClientLink link = service.client;
        backdrop = new Backdrop(this);
        shownArt = null;
        speaker = new SpeakerView(this, Ui.ORANGE, () -> service.out.renderer.level);
        ui.fg = Ui.LIGHT;
        side = ui.heading("", 30);
        side.setGravity(Gravity.CENTER);
        stateDot = ui.dot(Ui.ORANGE);
        state = ui.text("", 15, Ui.LIGHT);
        waiting = new Blob(this, Ui.ORANGE, 0);
        LinearLayout.LayoutParams w = new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26));
        w.setMarginEnd(ui.dp(8));
        waiting.setLayoutParams(w);
        LinearLayout line = ui.line(waiting, stateDot, state);
        line.setGravity(Gravity.CENTER);

        art = new ArtView(this, ui.dp(20));
        title = ui.bold(ui.text("", 21, Ui.LIGHT));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        artist = ui.oneLine("", 15, Ui.LIGHT);
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(12), 0, 0, 0);
        words.addView(title); words.addView(artist);
        LinearLayout card = ui.line();
        card.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        card.setBackground(ui.round(0x24FFFFFF, 28));
        card.addView(art, new LinearLayout.LayoutParams(ui.dp(92), ui.dp(92)));
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        songCard = card;
        playButton = ui.playButton(Ui.ORANGE, v -> link.command(0));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ui.dp(78), ui.dp(78));
        gap.setMargins(ui.dp(22), 0, ui.dp(22), 0);
        LinearLayout buttons = ui.line(ui.icon(R.drawable.ic_prev, "Previous", 60, v -> link.command(2)));
        buttons.addView(playButton, gap);
        buttons.addView(ui.icon(R.drawable.ic_next, "Next", 60, v -> link.command(1)));
        buttons.setGravity(Gravity.CENTER);
        controls = buttons;
        TextView note = ui.text("You can turn this screen off. The music keeps playing.", 14, Ui.LIGHT);
        note.setGravity(Gravity.CENTER);
        TextView leave = ui.bold(ui.text("Disconnect", 16, Ui.SOFT_RED));
        leave.setGravity(Gravity.CENTER);
        leave.setMinHeight(ui.dp(48));
        leave.setOnClickListener(v -> disconnect());

        TextView quit = ui.bold(ui.text("Exit app", 16, Ui.SOFT_RED));
        quit.setGravity(Gravity.CENTER);
        quit.setMinHeight(ui.dp(48));
        quit.setOnClickListener(v -> service.exit());

        LinearLayout a = ui.column(), b = ui.column(), c = ui.column();
        a.setGravity(Gravity.CENTER); b.setGravity(Gravity.CENTER);
        a.addView(speaker, new LinearLayout.LayoutParams(ui.dp(wide ? 100 : 150), ui.dp(wide ? 138 : 208)));
        a.addView(side, ui.wide(-2, wide ? 8 : 20)); a.addView(line);
        scan = ui.bold(ui.text("Scan the host's code instead", 16, Ui.GLOW));
        scan.setGravity(Gravity.CENTER);
        scan.setMinHeight(ui.dp(48));
        scan.setOnClickListener(v -> scan());
        a.addView(scan);
        updateButton = ui.button("", v -> update());
        updateButton.setTextColor(Ui.LIGHT);
        updateButton.setBackground(ui.round(0x24FFFFFF, 18));
        b.addView(updateButton, ui.wide(54, 0));
        ui.fg = Ui.WHITE;
        b.addView(songCard, ui.wide(-2, 10)); b.addView(controls, ui.wide(-2, wide ? 10 : 20)); b.addView(note, ui.wide(-2, wide ? 4 : 16)); b.addView(ui.row(leave, quit));
        c.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        c.addView(a, wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1));
        c.addView(b, wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(c);
        FrameLayout root = new FrameLayout(this);
        root.addView(backdrop);
        root.addView(scroll);
        Ui.edge(this, root, true, top -> c.setPadding(ui.dp(24), top + ui.dp(12), ui.dp(24), ui.dp(12)));
    }

    private void refreshClient(ClientLink c) {
        boolean on = c.connected();
        int color = Ui.side(c.channel);
        Ui.show(scan, !on);
        Ui.show(updateButton, Updater.available > 0);
        Ui.put(updateButton, "Update to 1.0." + Updater.available);
        speaker.setColor(color);
        Ui.put(side, !on ? "Looking for the host" : c.channel == Phone.LEFT ? "Playing the left side" : c.channel == Phone.RIGHT ? "Playing the right side" : "Playing both sides");
        Ui.paintDot(stateDot, on ? Ui.GREEN : Ui.ORANGE);
        boolean still = on && c.clock.ready();
        Ui.show(waiting, !still);
        Ui.show(stateDot, still);
        Ui.put(state, !on ? c.status : c.clock.ready() ? "In sync with the host phone" : "Syncing…");
        Stream st = c.stream;
        String t = c.title != null ? c.title : st != null ? st.title : "Waiting for music";
        Ui.put(title, t);
        Ui.put(artist, c.artist == null ? "" : c.artist);
        Ui.show(artist, c.artist != null);
        if (songCard.getVisibility() != (on ? View.VISIBLE : View.INVISIBLE)) songCard.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        boolean can = c.title != null;
        controls.setVisibility(can ? View.VISIBLE : View.INVISIBLE);
        Ui.playing(playButton, c.playing, color);
        byte[] jpeg = c.art;
        if (jpeg != shownArt) {
            shownArt = jpeg;
            android.graphics.Bitmap b = jpeg == null ? null : android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            art.setArt(b);
            backdrop.setArt(b);
        }
    }
}
