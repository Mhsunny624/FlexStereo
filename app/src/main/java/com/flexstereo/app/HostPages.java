package com.flexstereo.app;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.util.*;

/** The host's extra pages: equalizer, settings, sleep timer and the big "now playing" view. */
final class HostPages {
    private HostPages() {}

    // ---- Equalizer ----

    private static final Map<String, float[]> PRESETS = new LinkedHashMap<>();
    static {
        PRESETS.put("Flat", new float[12]);
        PRESETS.put("Bass", new float[]{5, 5, 4, 2, 0, 0, 0, 0, 0, 0, 2, 0});
        PRESETS.put("Vocal", new float[]{-3, -2, -1, 1, 3, 4, 3, 2, 0, -1, 0, 0});
        PRESETS.put("Rock", new float[]{4, 3, 2, 0, -1, -1, 1, 3, 4, 4, 0, 0});
        PRESETS.put("Pop", new float[]{-1, 1, 3, 4, 3, 1, 0, 0, 1, 1, 0, 0});
        PRESETS.put("Jazz", new float[]{3, 2, 1, 2, -1, -1, 0, 1, 2, 3, 0, 0});
        PRESETS.put("Classical", new float[]{3, 2, 1, 0, 0, 0, -1, -1, 2, 3, 0, 0});
        PRESETS.put("Night", new float[]{-5, -4, -2, 0, 1, 2, 2, 0, -2, -3, 0, 0});
    }

    static void equalizer(HostScreen h) {
        HostScreen.Page page = h.page("Equalizer");
        Ui ui = h.ui;
        float[] g = h.saved.eq();
        boolean[] on = {h.saved.eqOn()};
        LinearLayout chips = ui.line();
        EqView[] bars = new EqView[1];
        SeekBar[] tones = new SeekBar[2];
        TextView[] names = {ui.bold(ui.text("", 16, Ui.WHITE)), ui.bold(ui.text("", 16, Ui.WHITE))};
        Switch power = ui.toggle("Equalizer on all phones", on[0]);
        Runnable[] show = new Runnable[1];
        Runnable save = () -> { h.saved.saveEq(on[0], g); h.service.applyEq(); show[0].run(); };
        show[0] = () -> {
            bars[0].set(g, on[0]);
            for (int i = 0; i < 2; i++) {
                float v = g[Equalizer.BASS + i];
                Ui.put(names[i], (i == 0 ? "Bass  " : "Treble  ") + (v > 0 ? "+" : "") + Math.round(v) + " dB");
                if (!tones[i].isPressed()) tones[i].setProgress(Math.round(v) + 12);
            }
            chips.removeAllViews();
            Map<String, float[]> mine = h.saved.presets(), all = new LinkedHashMap<>(PRESETS);
            all.putAll(mine);
            for (Map.Entry<String, float[]> e : all.entrySet()) {
                boolean now = Arrays.equals(e.getValue(), g);
                TextView t = ui.chip(e.getKey(), now);
                t.setOnClickListener(v -> { Ui.tick(v); System.arraycopy(e.getValue(), 0, g, 0, g.length); on[0] = true; power.setChecked(true); save.run(); });
                if (mine.containsKey(e.getKey())) t.setOnLongClickListener(v -> {
                    ui.style(new AlertDialog.Builder(h.a).setTitle("Delete \"" + e.getKey() + "\"?").setNegativeButton("Keep", null)
                            .setPositiveButton("Delete", (d, w) -> { mine.remove(e.getKey()); h.saved.savePresets(mine); show[0].run(); }).show());
                    return true;
                });
                chips.addView(t);
            }
        };
        power.setOnCheckedChangeListener((v, yes) -> { if (on[0] != yes) { on[0] = yes; save.run(); } });
        page.body.addView(power, ui.wide(56, 16));
        HorizontalScrollView s = new HorizontalScrollView(h.a);
        s.setHorizontalScrollBarEnabled(false);
        s.addView(chips);
        page.body.addView(s, ui.wide(-2, 14));
        bars[0] = new EqView(h.a, ui.regular, (band, db) -> { g[band] = db; if (!on[0]) { on[0] = true; power.setChecked(true); } save.run(); });
        LinearLayout card = ui.column();
        card.setBackground(ui.round(Ui.PANEL, 26));
        card.setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(4));
        card.addView(bars[0], new LinearLayout.LayoutParams(-1, ui.dp(250)));
        page.body.addView(card, ui.wide(-2, 14));
        LinearLayout tone = ui.column();
        tone.setBackground(ui.round(Ui.PANEL, 26));
        tone.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(4));
        for (int i = 0; i < 2; i++) {
            int n = i;
            tones[i] = ui.slider(24, 12, v -> { g[Equalizer.BASS + n] = v - 12; if (!on[0]) { on[0] = true; power.setChecked(true); } save.run(); }, i == 0 ? "Bass" : "Treble");
            tone.addView(names[i]); tone.addView(tones[i]);
        }
        page.body.addView(tone, ui.wide(-2, 10));
        page.body.addView(ui.button("Save as a preset", v -> h.ask("Name this preset", "", name -> {
            if (PRESETS.containsKey(name)) { Toast.makeText(h.a, "That name is taken", Toast.LENGTH_SHORT).show(); return; }
            Map<String, float[]> mine = h.saved.presets();
            mine.put(name, g.clone());
            h.saved.savePresets(mine);
            show[0].run();
        })), ui.wide(-2, 10));
        page.body.addView(ui.text("Hold one of your own presets to delete it.", 13, Ui.DIM));
        show[0].run();
        page.dialog.show();
    }

    // ---- Settings ----

    static void settings(HostScreen h) {
        HostScreen.Page page = h.page("Settings");
        Ui ui = h.ui;
        android.content.SharedPreferences prefs = h.prefs;
        LinearLayout c = page.body;
        c.addView(ui.bold(ui.text("Look", 18, Ui.WHITE)), ui.wide(-2, 18));
        LinearLayout looks = ui.line();
        String[] names = {"Dark", "Black", "Light", "Same as phone"};
        int theme = prefs.getInt("theme", Ui.DARK);
        for (int i = 0; i < names.length; i++) {
            int n = i;
            TextView t = ui.chip(names[i], i == theme);
            t.setOnClickListener(v -> { prefs.edit().putInt("theme", n).apply(); h.close(); h.a.recreate(); });
            looks.addView(t);
        }
        HorizontalScrollView s = new HorizontalScrollView(h.a);
        s.setHorizontalScrollBarEnabled(false);
        s.addView(looks);
        c.addView(s, ui.wide(-2, 8));
        c.addView(ui.bold(ui.text("Colour", 18, Ui.WHITE)), ui.wide(-2, 20));
        LinearLayout dots = ui.line();
        int accent = prefs.getInt("accent", 0);
        for (int i = 0; i < Ui.ACCENTS.length; i++) {
            int n = i;
            ImageButton b = ui.icon(i == accent ? R.drawable.ic_check : R.drawable.ic_blank, Ui.ACCENT_NAMES[i] + (i == accent ? ", chosen" : ""), 56, v -> { prefs.edit().putInt("accent", n).apply(); h.close(); h.a.recreate(); });
            b.setColorFilter(Ui.day ? 0xFFFFFFFF : Ui.INK);
            b.setBackground(ui.round(Ui.day ? Ui.DAY_ACCENTS[i] : Ui.ACCENTS[i], 20));
            ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginEnd(ui.dp(12));
            dots.addView(b);
        }
        c.addView(dots, ui.wide(-2, 8));
        if (Ui.canMatchWallpaper()) {
            Switch match = ui.toggle("Match my wallpaper", accent == Ui.WALLPAPER);
            match.setOnCheckedChangeListener((v, yes) -> { prefs.edit().putInt("accent", yes ? Ui.WALLPAPER : 0).apply(); h.close(); h.a.recreate(); });
            c.addView(match, ui.wide(56, 12));
        }
        Switch covers = ui.toggle("Player colours from the album cover", prefs.getBoolean("coverColours", true));
        covers.setOnCheckedChangeListener((v, yes) -> { prefs.edit().putBoolean("coverColours", yes).apply(); h.tintAgain(); });
        c.addView(covers, ui.wide(56, 10));
        c.addView(ui.bold(ui.text("Starting", 18, Ui.WHITE)), ui.wide(-2, 20));
        Switch auto = ui.toggle("Connect when I open the app", prefs.getBoolean("auto", true));
        auto.setOnCheckedChangeListener((v, yes) -> prefs.edit().putBoolean("auto", yes).apply());
        c.addView(auto, ui.wide(56, 8));
        c.addView(ui.bold(ui.text("Lyrics", 18, Ui.WHITE)), ui.wide(-2, 20));
        Switch online = ui.toggle("Find missing lyrics online", prefs.getBoolean("onlineLyrics", true));
        online.setOnCheckedChangeListener((v, yes) -> { prefs.edit().putBoolean("onlineLyrics", yes).apply(); h.lyricsAgain(); });
        c.addView(online, ui.wide(56, 8));
        c.addView(ui.text("Sends the song's title and artist to lrclib.net when its file has no lyrics.", 13, Ui.DIM), ui.wide(-2, 4));
        c.addView(ui.bold(ui.text("Sound", 18, Ui.WHITE)), ui.wide(-2, 20));
        c.addView(ui.text("Between songs", 15, Ui.WHITE), ui.wide(-2, 4));
        LinearLayout gaps = ui.line();
        int[] seconds = {0, 3, 6, 10};
        List<TextView> chips = new ArrayList<>();
        for (int n : seconds) {
            TextView t = ui.chip(n == 0 ? "No gap" : "Blend " + n + " s", h.p.crossfade == n);
            t.setOnClickListener(v -> {
                prefs.edit().putInt("crossfade", n).apply();
                h.p.crossfade = n;
                h.p.renew();
                for (int i = 0; i < seconds.length; i++) ui.paintChip(chips.get(i), seconds[i] == n);
            });
            chips.add(t);
            gaps.addView(t);
        }
        HorizontalScrollView g = new HorizontalScrollView(h.a);
        g.setHorizontalScrollBarEnabled(false);
        g.addView(gaps);
        c.addView(g, ui.wide(-2, 4));
        Switch even = ui.toggle("Play all songs equally loud", h.p.evenVolume);
        even.setOnCheckedChangeListener((v, yes) -> { prefs.edit().putBoolean("evenVolume", yes).apply(); h.p.evenVolume = yes; h.p.renew(); });
        c.addView(even, ui.wide(56, 12));
        c.addView(ui.link("Equalizer", "Bands, bass, treble and presets", v -> equalizer(h)), ui.wide(-2, 8));
        c.addView(ui.link("Speakers", "Volume, left and right, and sync", v -> h.showSpeakers()), ui.wide(-2, 8));
        c.addView(ui.bold(ui.text("About", 18, Ui.WHITE)), ui.wide(-2, 20));
        h.updateRow = ui.text("", 15, Ui.DIM);
        c.addView(h.updateRow);
        h.updateButton = ui.button("", v -> { if (Updater.available > 0) h.a.update(); else Updater.check(h.a); });
        c.addView(h.updateButton, ui.wide(-2, 6));
        h.refresh();
        page.dialog.show();
    }

    // ---- Sleep timer ----

    static void sleep(HostScreen h) {
        Ui ui = h.ui;
        HostPlayer p = h.p;
        LinearLayout c = ui.column();
        c.addView(ui.text("The music fades out, then all phones disconnect.", 15, Ui.DIM));
        int[] minutes = {15, 30, 45, 60, 90};
        for (int m : minutes) c.addView(ui.item(m + " minutes", v -> set(h, m, false)));
        c.addView(ui.item("When this song ends", v -> set(h, 0, true)));
        if (p.sleepAt != 0 || p.sleepAfterSong) c.addView(ui.item("Turn off the timer", v -> set(h, 0, false)));
        ScrollView s = new ScrollView(h.a);
        s.addView(c);
        h.sheet("Sleep timer", s, false);
    }
    private static void set(HostScreen h, int minutes, boolean song) {
        h.p.setSleep(minutes, song);
        h.close();
        Toast.makeText(h.a, song ? "Stops after this song" : minutes > 0 ? "Stops in " + minutes + " minutes" : "Sleep timer is off", Toast.LENGTH_SHORT).show();
        h.refresh();
    }

    // ---- Now playing on a stand ----

    /** Large art, a clock and the moving speakers, with the screen kept on. */
    static final class Stand {
        final Dialog dialog;
        private final TextView clock, title, artist;
        private final ArtView art;
        private final Backdrop back;
        private Song shown;
        private final HostScreen h;

        Stand(HostScreen h) {
            this.h = h;
            Ui ui = h.ui;
            boolean wide = h.a.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            dialog = new Dialog(h.a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            ui.fg = Ui.LIGHT;
            clock = ui.heading("", wide ? 76 : 88);
            title = ui.heading("", 28);
            artist = ui.oneLine("", 18, Ui.LIGHT);
            ui.fg = Ui.WHITE;
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            for (TextView t : new TextView[]{clock, title, artist}) t.setGravity(Gravity.CENTER);
            art = new ArtView(h.a, ui.dp(28));
            back = new Backdrop(h.a);
            SpeakerView.Level level = () -> h.service.out.renderer.level;
            LinearLayout middle = ui.line();
            int sw = ui.dp(wide ? 84 : 62), sh = ui.dp(wide ? 117 : 86);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -1, 1);
            l.setMargins(ui.dp(14), 0, ui.dp(14), 0);
            middle.addView(new SpeakerView(h.a, Ui.GLOW, level), new LinearLayout.LayoutParams(sw, sh));
            middle.addView(art, l);
            middle.addView(new SpeakerView(h.a, Ui.ORANGE, level), new LinearLayout.LayoutParams(sw, sh));
            LinearLayout words = ui.column(), c = ui.column();
            words.setGravity(Gravity.CENTER);
            c.setGravity(Gravity.CENTER);
            c.setPadding(ui.dp(20), ui.dp(wide ? 12 : 48), ui.dp(20), ui.dp(wide ? 12 : 48));
            if (wide) {
                c.setOrientation(LinearLayout.HORIZONTAL);
                words.addView(clock); words.addView(title); words.addView(artist);
                c.addView(middle, new LinearLayout.LayoutParams(0, -1, 3));
                c.addView(words, new LinearLayout.LayoutParams(0, -1, 2));
            } else {
                c.addView(clock);
                c.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
                c.addView(title); c.addView(artist);
            }
            FrameLayout root = new FrameLayout(h.a);
            root.addView(back); root.addView(c);
            root.setContentDescription("Now playing. Tap to close.");
            root.setOnClickListener(v -> dialog.dismiss());
            dialog.setContentView(root);
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            refresh();
        }

        void refresh() {
            Ui.put(clock, android.text.format.DateFormat.getTimeFormat(h.a).format(new Date()).replaceAll("\\s?[AaPp]\\.?[Mm]\\.?$", ""));
            Song s = h.p.song();
            if (s == shown || s == null) return;
            shown = s;
            Ui.put(title, s.title); Ui.put(artist, s.artist);
            Art.load(h.a, s, 900, b -> { if (shown == s) { art.setArt(b); back.setArt(b); } });
        }
    }

    // ---- Code for the second phone to scan ----

    static Bitmap code(List<String> addresses) {
        try {
            BitMatrix m = new QRCodeWriter().encode(Net.MAGIC + "|" + String.join(",", addresses), BarcodeFormat.QR_CODE, 0, 0);
            int n = m.getWidth(), k = 12;
            int[] px = new int[n * k * n * k];
            for (int y = 0; y < n * k; y++) for (int x = 0; x < n * k; x++) px[y * n * k + x] = m.get(x / k, y / k) ? 0xFF000000 : 0xFFFFFFFF;
            return Bitmap.createBitmap(px, n * k, n * k, Bitmap.Config.ARGB_8888);
        } catch (com.google.zxing.WriterException e) { return null; }
    }
}
