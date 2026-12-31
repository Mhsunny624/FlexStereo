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
        else { screen = ""; refresh(); }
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
            Ui.put(problem, StereoService.startError);
            Ui.show(problem, !StereoService.startError.isEmpty());
            Ui.put(version, "Version 1.0." + Updater.installed(this) + (Updater.message.isEmpty() ? "" : "\n" + Updater.message));
            Ui.show(updateButton, Updater.available > 0);
            Ui.put(updateButton, "Update to 1.0." + Updater.available);
            updateButton.setEnabled(!Updater.busy);
        } else refreshClient(s.client);
    }

    static String sync(StereoService s) {
        return String.format(Locale.US, "Timing error %.1f ms, corrections %d", s.out.renderer.errorMs, s.out.renderer.jumps);
    }

    private void showHome() {
        String role = getSharedPreferences("settings", MODE_PRIVATE).getString("role", "");
        LinearLayout c = ui.column();
        SpeakerView l = new SpeakerView(this, Ui.ACCENT, null), r = new SpeakerView(this, Ui.ORANGE, null);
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
            words.addView(ui.bold(ui.text(host ? "Continue as host" : "Continue as second phone", 21, Ui.BG)));
            words.addView(ui.text(host ? "This phone played the music last time" : "This phone joined last time", 15, Ui.BG));
            LinearLayout go = ui.line();
            go.setPadding(ui.dp(16), ui.dp(16), ui.dp(20), ui.dp(16));
            go.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            go.addView(ui.image(R.drawable.ic_arrow, 28, Ui.BG));
            c.addView(ui.card(go, Ui.ACCENT, 26, v -> begin(role, "")), ui.wide(-2, 26));
        }
        TextView choose = ui.bold(ui.text(role.isEmpty() ? "What does this phone do?" : "Or choose what this phone does", 15, Ui.WHITE));
        c.addView(choose, ui.wide(-2, 24));
        LinearLayout cards = ui.line();
        cards.setGravity(Gravity.FILL_VERTICAL);
        cards.addView(roleCard("Host", "Has the music and the controls", Ui.ACCENT, v -> begin("host", "")), new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -1, 1);
        second.setMarginStart(ui.dp(12));
        cards.addView(roleCard("Join", "Plays the other side of the music", Ui.ORANGE, v -> begin("client", "")), second);
        c.addView(cards, ui.wide(-2, 10));
        problem = ui.text("", 14, Ui.RED);
        c.addView(problem, ui.wide(-2, 12));
        updateButton = ui.button("", v -> Updater.install(this));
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
        Ui.edge(this, s, top -> c.setPadding(ui.dp(22), top + ui.dp(24), ui.dp(22), ui.dp(12)));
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
                "If you hear an echo, open Speakers on the host and use Fine-tune the sync."};
        for (int i = 0; i < steps.length; i++) c.addView(ui.text((i + 1) + ".  " + steps[i], 15, Ui.WHITE), ui.wide(-2, 6));
        c.addView(ui.text("Still searching? Type the address shown under Speakers on the host:", 15, Ui.DIM), ui.wide(-2, 14));
        EditText ip = new EditText(this);
        ip.setHint("Host address");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        c.addView(ip);
        ScrollView s = new ScrollView(this);
        s.addView(c);
        android.app.AlertDialog box = new android.app.AlertDialog.Builder(this).setTitle("How to connect").setView(s).setNegativeButton("Close", null)
                .setPositiveButton("Join address", (d, w) -> { if (ip.length() > 0) begin("client", ip.getText().toString().trim()); }).show();
        box.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(ui.round(Ui.PANEL, 26), ui.dp(20)));
        for (int b : new int[]{DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE}) {
            box.getButton(b).setAllCaps(false);
            box.getButton(b).setTypeface(ui.semibold);
        }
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
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        StereoService service = StereoService.instance;
        ClientLink link = service.client;
        backdrop = new Backdrop(this);
        shownArt = null;
        speaker = new SpeakerView(this, Ui.ORANGE, () -> service.out.renderer.level);
        side = ui.heading("", 30);
        side.setGravity(Gravity.CENTER);
        stateDot = ui.dot(Ui.ORANGE);
        state = ui.text("", 15, Ui.WHITE);
        LinearLayout line = ui.line(stateDot, state);
        line.setGravity(Gravity.CENTER);

        art = new ArtView(this, ui.dp(20));
        title = ui.bold(ui.text("", 21, Ui.WHITE));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        artist = ui.oneLine("", 15, Ui.WHITE);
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
        TextView note = ui.text("You can turn this screen off. The music keeps playing.", 14, Ui.WHITE);
        note.setGravity(Gravity.CENTER);
        TextView leave = ui.bold(ui.text("Disconnect", 16, Ui.RED));
        leave.setGravity(Gravity.CENTER);
        leave.setMinHeight(ui.dp(48));
        leave.setOnClickListener(v -> stopService(new Intent(this, StereoService.class)));

        TextView quit = ui.bold(ui.text("Exit app", 16, Ui.RED));
        quit.setGravity(Gravity.CENTER);
        quit.setMinHeight(ui.dp(48));
        quit.setOnClickListener(v -> service.exit());

        LinearLayout a = ui.column(), b = ui.column(), c = ui.column();
        a.setGravity(Gravity.CENTER); b.setGravity(Gravity.CENTER);
        a.addView(speaker, new LinearLayout.LayoutParams(ui.dp(wide ? 100 : 150), ui.dp(wide ? 138 : 208)));
        a.addView(side, ui.wide(-2, wide ? 8 : 20)); a.addView(line);
        b.addView(songCard); b.addView(controls, ui.wide(-2, wide ? 10 : 20)); b.addView(note, ui.wide(-2, wide ? 4 : 16)); b.addView(ui.row(leave, quit));
        c.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        c.addView(a, wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1));
        c.addView(b, wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(c);
        FrameLayout root = new FrameLayout(this);
        root.addView(backdrop);
        root.addView(scroll);
        Ui.edge(this, root, top -> c.setPadding(ui.dp(24), top + ui.dp(12), ui.dp(24), ui.dp(12)));
    }

    private void refreshClient(ClientLink c) {
        boolean left = c.channel == 0, on = c.connected();
        int color = left ? Ui.ACCENT : Ui.ORANGE;
        speaker.setColor(color);
        Ui.put(side, !on ? "Looking for the host" : left ? "Playing the left side" : "Playing the right side");
        Ui.paintDot(stateDot, on ? Ui.GREEN : Ui.ORANGE);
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
