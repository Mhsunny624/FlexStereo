package com.flexstereo.app;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/** The host's single window: library underneath, full player sliding over it, and pop-up sheets. */
final class HostScreen {
    private static final int HOME = 0, LIBRARY = 1, SEARCH = 2;
    private static final String[] TABS = {"Songs", "Albums", "Artists", "Folders"};
    private static final String[] SORTS = {"Title", "Artist", "Recently added", "Longest first"};
    private static final int MAX_HISTORY = 8;

    /** An album, artist or folder. */
    private static final class Group {
        final String name, detail; final List<Song> songs = new ArrayList<>();
        Group(String n, String d) { name = n; detail = d; }
    }

    final StereoService service;
    private final Activity a;
    private final HostPlayer p;
    private final SharedPreferences prefs;
    private Ui ui;
    private List<Song> library = new ArrayList<>();
    private boolean loaded;
    // What the library shows
    private int tab, sort;
    private Group open;
    private int page = HOME;
    private String query = "";
    private final List<Object> rows = new ArrayList<>();
    private final Rows adapter = new Rows();
    // Views
    private FrameLayout root;
    private View player, behind, lower;
    private boolean playerOpen;
    private LinearLayout homeBody, libraryTop, searchBar, tabBar, groupBar, pages, nav, mini;
    private ScrollView home;
    private TextView groupTitle, empty, miniTitle, miniArtist, title, artist, album, elapsed, total, strip, stripDetail, stripVolume, homeState, homeDetail;
    private View homeDot;
    private ListView list;
    private GridView grid;
    private final Covers covers = new Covers();
    private int columns, cover;
    private EditText searchBox;
    private ArtView miniArt, art;
    private ImageButton miniPlay, playButton, shuffle, repeat, heart;
    private WaveView wave;
    private Backdrop backdrop;
    private Song shown;
    private final Saved saved;
    // Speakers page and other sheets
    private Dialog sheet;
    private SpeakerView leftSpeaker, rightSpeaker;
    private Button clicks, sides;
    private View stateDot;
    private TextView stateText, leftName, rightName, hostVolumeText, hostVolumeValue, peerVolumeText, peerVolumeValue, delayText, detail;
    private SeekBar hostVolume, peerVolume, delayBar;
    private boolean speakers;

    HostScreen(Activity a, StereoService s) {
        this.a = a; service = s; p = s.player;
        saved = new Saved(a);
        prefs = a.getSharedPreferences("settings", Context.MODE_PRIVATE);
        tab = prefs.getInt("tab", 0);
        sort = prefs.getInt("sort", 0);
        loadSongs();
    }

    void close() { if (sheet != null) sheet.dismiss(); }

    // ---- Building ----

    void build(Ui u) {
        ui = u;
        close();
        boolean wide = a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        columns = wide ? 4 : 2;
        cover = (a.getResources().getDisplayMetrics().widthPixels - ui.dp(40) - ui.dp(14) * (columns - 1)) / columns;
        root = new FrameLayout(a);
        root.setBackgroundColor(Ui.BG);
        behind = buildLibrary();
        root.addView(behind);
        FrameLayout layer = new FrameLayout(a);
        layer.setClickable(true); // keeps taps from reaching the library underneath
        backdrop = new Backdrop(a);
        LinearLayout controls = buildPlayer(wide);
        layer.addView(backdrop);
        layer.addView(controls);
        player = layer;
        root.addView(player);
        settle();
        Ui.edge(a, root, top -> { pages.setPadding(0, top, 0, 0); controls.setPadding(0, top, 0, 0); });
        shown = null;
        showRows();
        refresh();
    }

    private View buildLibrary() {
        pages = ui.column();

        homeBody = ui.column();
        homeBody.setPadding(ui.dp(16), ui.dp(16), 0, ui.dp(20));
        home = new ScrollView(a);
        home.addView(homeBody);

        libraryTop = ui.line();
        libraryTop.setPadding(ui.dp(16), ui.dp(12), ui.dp(8), 0);
        libraryTop.addView(ui.heading("Library", 32), new LinearLayout.LayoutParams(0, -2, 1));
        libraryTop.addView(ui.icon(R.drawable.ic_sort, "Sort", 48, this::chooseSort));
        pages.addView(libraryTop);

        searchBox = new EditText(a);
        searchBox.setHint("Songs, artists, albums");
        searchBox.setTypeface(ui.regular);
        searchBox.setTextSize(18);
        searchBox.setBackground(null);
        searchBox.setSingleLine();
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT);
        searchBox.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchBox.setText(query);
        searchBox.setOnEditorActionListener((v, id, e) -> { remember(); keyboard(false); return true; });
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int i, int n, int m) { }
            public void onTextChanged(CharSequence s, int i, int n, int m) { }
            public void afterTextChanged(Editable s) { query = s.toString().trim(); if (page == SEARCH) showRows(); }
        });
        ImageView glass = ui.image(R.drawable.ic_search, 24, Ui.DIM);
        searchBar = ui.line(glass);
        searchBar.setBackground(ui.round(Ui.PANEL, 20));
        searchBar.setPadding(ui.dp(16), ui.dp(3), ui.dp(4), ui.dp(3));
        searchBar.addView(searchBox, new LinearLayout.LayoutParams(0, ui.dp(50), 1));
        searchBar.addView(ui.icon(R.drawable.ic_close, "Clear search", 48, v -> searchBox.setText("")));
        LinearLayout.LayoutParams bar = ui.wide(-2, 16);
        bar.setMargins(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(10));
        pages.addView(searchBar, bar);

        tabBar = ui.line();
        tabBar.setPadding(ui.dp(16), ui.dp(8), ui.dp(8), ui.dp(12));
        for (int i = 0; i < TABS.length; i++) {
            int n = i;
            TextView t = ui.bold(ui.text(TABS[i], 15, Ui.WHITE));
            t.setSingleLine();
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.dp(4), 0, ui.dp(4), 0);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ui.dp(48), 1);
            l.setMarginEnd(ui.dp(8));
            tabBar.addView(ui.card(t, Ui.PANEL, 18, v -> { tab = n; prefs.edit().putInt("tab", n).apply(); showRows(); list.setSelection(0); }), l);
        }
        pages.addView(tabBar);

        groupTitle = ui.heading("", 22);
        groupTitle.setSingleLine();
        groupTitle.setEllipsize(TextUtils.TruncateAt.END);
        groupBar = ui.line(ui.icon(R.drawable.ic_back, "Back", 48, v -> back()));
        groupBar.setPadding(ui.dp(4), ui.dp(12), ui.dp(8), ui.dp(8));
        groupBar.addView(groupTitle, new LinearLayout.LayoutParams(0, -2, 1));
        groupBar.addView(ui.icon(R.drawable.ic_shuffle, "Shuffle these songs", 48, v -> { if (open != null) playMixed(open.songs); }));
        groupBar.addView(ui.icon(R.drawable.ic_play, "Play these songs", 48, v -> { if (open != null) play(open.songs, 0); }));
        pages.addView(groupBar);

        list = new ListView(a);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((l, v, i, id) -> tapRow(i));
        grid = new GridView(a);
        grid.setNumColumns(columns);
        grid.setColumnWidth(cover);
        grid.setStretchMode(GridView.NO_STRETCH);
        grid.setHorizontalSpacing(ui.dp(14));
        grid.setVerticalSpacing(ui.dp(18));
        grid.setPadding(ui.dp(20), ui.dp(4), 0, ui.dp(16));
        grid.setClipToPadding(false);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setAdapter(covers);
        grid.setOnItemClickListener((l, v, i, id) -> tapRow(i));
        empty = ui.text("", 15, Ui.DIM);
        empty.setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24));
        FrameLayout body = new FrameLayout(a);
        body.addView(empty); body.addView(list); body.addView(grid); body.addView(home);
        pages.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        miniArt = new ArtView(a, ui.dp(14));
        miniTitle = ui.bold(ui.oneLine("", 15, Ui.WHITE));
        miniArtist = ui.oneLine("", 13, 0xFFC8DAD5);
        miniTitle.setPadding(ui.dp(4), 0, 0, 0); miniArtist.setPadding(ui.dp(4), 0, 0, 0);
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(8), 0, 0, 0);
        words.addView(miniTitle); words.addView(miniArtist);
        miniPlay = ui.icon(R.drawable.ic_play, "Play", 50, v -> toggle());
        mini = ui.line();
        mini.setPadding(ui.dp(9), 0, ui.dp(6), 0);
        mini.addView(miniArt, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        mini.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        mini.addView(miniPlay);
        mini.addView(ui.icon(R.drawable.ic_next, "Next", 50, v -> { service.requestFocus(); p.next(); refresh(); }));
        mini.setContentDescription("Open player");
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-1, ui.dp(64));
        m.setMargins(ui.dp(10), 0, ui.dp(10), 0);
        pages.addView(ui.card(mini, Ui.RAISED, 22, v -> openPlayer(true)), m);

        nav = ui.line();
        String[] names = {"Home", "Library", "Search"};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_library, R.drawable.ic_search};
        for (int i = 0; i < 3; i++) {
            int n = i;
            LinearLayout item = ui.column();
            item.setGravity(Gravity.CENTER);
            item.addView(ui.image(icons[i], 24, Ui.DIM));
            TextView t = ui.bold(ui.text(names[i], 13, Ui.DIM));
            item.addView(t, new LinearLayout.LayoutParams(-2, -2));
            item.setOnClickListener(v -> goTo(n));
            ui.press(item);
            nav.addView(item, new LinearLayout.LayoutParams(0, ui.dp(66), 1));
        }
        pages.addView(nav);
        return pages;
    }

    private LinearLayout buildPlayer(boolean wide) {
        LinearLayout top = ui.line(ui.icon(R.drawable.ic_down, "Close player", 48, v -> openPlayer(false)));
        top.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        album = ui.bold(ui.oneLine("", 14, 0xFFD5E3DF));
        album.setGravity(Gravity.CENTER);
        top.addView(album, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(ui.icon(R.drawable.ic_queue, "Play queue", 48, v -> showQueue()));

        art = new ArtView(a, ui.dp(28));
        art.setPadding(ui.dp(26), ui.dp(8), ui.dp(26), ui.dp(8));
        art.setContentDescription("Album art. Swipe sideways to change song, or down to close.");
        art.setOnTouchListener(new ArtTouch());

        title = ui.heading("", wide ? 24 : 30);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, 0, 0, 0);
        artist = ui.oneLine("", 16, 0xFFC3D3CF);
        artist.setPadding(0, 0, 0, 0);
        heart = ui.icon(R.drawable.ic_heart, "Add to favourites", 48, v -> {
            Song s = p.song();
            if (s == null) return;
            saved.toggleFavourite(s.id);
            paintHeart();
            if (page == HOME) showHome();
        });
        LinearLayout names = ui.column();
        names.addView(title); names.addView(artist);
        LinearLayout head = ui.line();
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(heart);
        wave = new WaveView(a, new WaveView.Listener() {
            @Override public void onDrag(float at) { Ui.put(elapsed, Ui.time((long) (at * duration()))); }
            @Override public void onSeek(float at) { p.seek((long) (at * duration())); }
        });
        elapsed = ui.text("0:00", 13, 0xFFC3D3CF);
        total = ui.text("0:00", 13, 0xFFC3D3CF);
        total.setGravity(Gravity.END);

        shuffle = ui.icon(R.drawable.ic_shuffle, "Shuffle", 48, v -> setShuffle(!p.queue.shuffle()));
        repeat = ui.icon(R.drawable.ic_repeat, "Repeat", 48, v -> {
            synchronized (p) { p.queue.repeat = (p.queue.repeat + 1) % 3; }
            service.saveSettings();
            refresh();
        });
        playButton = ui.playButton(Ui.ACCENT, v -> toggle());
        LinearLayout controls = ui.line(shuffle, stretch(), ui.icon(R.drawable.ic_prev, "Previous", 60, v -> { service.requestFocus(); p.previous(); refresh(); }), stretch(),
                playButton, stretch(), ui.icon(R.drawable.ic_next, "Next", 60, v -> { service.requestFocus(); p.next(); refresh(); }), stretch(), repeat);

        SpeakerView.Level level = () -> playerOpen && !speakers ? service.out.renderer.level : 0;
        LinearLayout pair = ui.line();
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ui.dp(26), ui.dp(36));
        gap.setMarginStart(ui.dp(8));
        pair.addView(new SpeakerView(a, Ui.ACCENT, level), new LinearLayout.LayoutParams(ui.dp(26), ui.dp(36)));
        pair.addView(new SpeakerView(a, Ui.ORANGE, level), gap);
        strip = ui.bold(ui.oneLine("", 15, Ui.WHITE));
        stripDetail = ui.oneLine("", 13, 0xFFC3D3CF);
        strip.setPadding(0, 0, 0, 0); stripDetail.setPadding(0, 0, 0, 0);
        stripVolume = ui.bold(ui.text("", 16, Ui.WHITE));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(14), 0, ui.dp(8), 0);
        words.addView(strip); words.addView(stripDetail);
        LinearLayout speakersCard = ui.line(pair);
        speakersCard.setPadding(ui.dp(18), 0, ui.dp(14), 0);
        speakersCard.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        speakersCard.addView(stripVolume);
        ui.card(speakersCard, 0x1CFFFFFF, 22, v -> showSpeakers());

        LinearLayout low = ui.column();
        low.setGravity(Gravity.CENTER_VERTICAL);
        low.setPadding(ui.dp(24), 0, ui.dp(24), ui.dp(16));
        low.addView(head, ui.wide(-2, wide ? 0 : 12));
        low.addView(wave, ui.wide(wide ? 44 : 60, wide ? 4 : 12));
        low.addView(ui.row(elapsed, total));
        low.addView(controls, ui.wide(-2, wide ? 0 : 8));
        low.addView(speakersCard, ui.wide(wide ? 54 : 64, wide ? 8 : 22));
        lower = low;

        LinearLayout c = ui.column();
        c.addView(top);
        if (wide) {
            LinearLayout both = ui.line();
            both.addView(art, new LinearLayout.LayoutParams(0, -1, 2));
            both.addView(low, new LinearLayout.LayoutParams(0, -1, 3));
            c.addView(both, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            c.addView(art, new LinearLayout.LayoutParams(-1, 0, 1));
            c.addView(low);
        }
        return c;
    }

    private View stretch() { View v = new View(a); v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1)); return v; }
    // ---- Player ----

    private long duration() { Song s = p.song(); return s == null ? 0 : s.durationMs; }
    private void toggle() { service.requestFocus(); p.toggle(); refresh(); }
    private void play(List<Song> songs, int i) { service.requestFocus(); p.play(new ArrayList<>(songs), i); refresh(); }
    private void playMixed(List<Song> songs) {
        if (songs.isEmpty()) return;
        setShuffle(true);
        play(songs, new Random().nextInt(songs.size()));
    }
    private void setShuffle(boolean on) { synchronized (p) { p.queue.setShuffle(on); } service.saveSettings(); refresh(); }

    private void openPlayer(boolean on) {
        if (on && p.song() == null) return;
        boolean was = playerOpen;
        playerOpen = on;
        player.animate().cancel();
        behind.setVisibility(View.VISIBLE);
        View v = player;
        if (!on) {
            player.animate().alpha(1).translationY(root.getHeight()).setDuration(240).withEndAction(() -> { if (v == player) settle(); }).start();
            return;
        }
        keyboard(false);
        if (was) return;
        player.setVisibility(View.VISIBLE);
        player.setTranslationY(0);
        player.setAlpha(0);
        player.post(() -> { // the small cover grows into the large one
            if (v != player || !playerOpen) return;
            int[] from = new int[2], to = new int[2];
            miniArt.getLocationInWindow(from);
            art.getLocationInWindow(to);
            float full = Math.min(art.getWidth() - 2 * art.getPaddingLeft(), art.getHeight() - 2 * art.getPaddingTop());
            if (full > 0 && mini.getVisibility() == View.VISIBLE) {
                float k = miniArt.getWidth() / full;
                art.setScaleX(k); art.setScaleY(k);
                art.setTranslationX(from[0] + miniArt.getWidth() / 2f - to[0] - art.getWidth() / 2f);
                art.setTranslationY(from[1] + miniArt.getHeight() / 2f - to[1] - art.getHeight() / 2f);
                art.animate().scaleX(1).scaleY(1).translationX(0).translationY(0).setDuration(320).setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
            }
            lower.setTranslationY(ui.dp(70));
            lower.animate().translationY(0).setDuration(320).setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
            player.animate().alpha(1).setDuration(200).withEndAction(() -> { if (v == player) settle(); }).start();
        });
    }

    /** Hides whichever layer is covered, so it can't be drawn, tapped or read out. */
    private void settle() {
        Ui.show(player, playerOpen);
        behind.setVisibility(playerOpen ? View.INVISIBLE : View.VISIBLE);
    }

    /** Sideways swipe changes song, downward swipe closes the player. */
    private final class ArtTouch implements View.OnTouchListener {
        private float x, y;
        private int axis;
        @Override public boolean onTouch(View v, MotionEvent e) {
            float dx = e.getRawX() - x, dy = e.getRawY() - y;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x = e.getRawX(); y = e.getRawY(); axis = 0; return true;
                case MotionEvent.ACTION_MOVE:
                    if (axis == 0 && Math.max(Math.abs(dx), Math.abs(dy)) > ui.dp(12)) axis = Math.abs(dx) > Math.abs(dy) ? 1 : 2;
                    if (axis == 1) { v.setTranslationX(dx); v.setAlpha(1 - Math.min(0.7f, Math.abs(dx) / v.getWidth())); }
                    if (axis == 2) { behind.setVisibility(View.VISIBLE); player.setTranslationY(Math.max(0, dy)); }
                    return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                    if (axis == 1) {
                        if (up && Math.abs(dx) > v.getWidth() / 4f) {
                            service.requestFocus();
                            if (dx < 0) p.next(); else { synchronized (p) { p.queue.previous(); p.jump(p.queue.index()); } }
                            v.setTranslationX(dx < 0 ? v.getWidth() : -v.getWidth());
                            refresh();
                        }
                        v.animate().translationX(0).alpha(1).setDuration(200).start();
                    }
                    if (axis == 2) {
                        if (up && dy > ui.dp(110)) {
                            playerOpen = false;
                            View page = player;
                            page.animate().translationY(root.getHeight()).setDuration(180)
                                    .withEndAction(() -> { if (page == player) settle(); }).start();
                        } else player.animate().translationY(0).setDuration(180).withEndAction(HostScreen.this::settle).start();
                    }
                    return true;
            }
            return false;
        }
    }

    private void showSong(Song s) {
        shown = s;
        adapter.notifyDataSetChanged();
        Ui.show(mini, s != null);
        wave.setBars(null);
        covers.notifyDataSetChanged();
        if (s == null) { if (playerOpen) openPlayer(false); return; }
        Ui.put(title, s.title); Ui.put(artist, s.artist); Ui.put(album, s.album);
        Ui.put(miniTitle, s.title); Ui.put(miniArtist, s.artist);
        paintHeart();
        WaveView w = wave;
        Waveform.load(a, s, b -> { if (shown == s) w.setBars(b); });
        ArtView small = miniArt, big = art;
        Backdrop back = backdrop;
        Art.load(a, s, 160, b -> { if (shown == s) small.setArt(b); });
        Art.load(a, s, 900, b -> { if (shown == s) { big.setArt(b); back.setArt(b); } });
        if (page == HOME) root.postDelayed(this::showHome, 400); // after it has joined the recently played songs
    }

    private void paintHeart() {
        boolean on = shown != null && saved.isFavourite(shown.id);
        heart.setImageResource(on ? R.drawable.ic_heart_on : R.drawable.ic_heart);
        heart.setColorFilter(on ? Ui.ACCENT : Ui.WHITE);
        heart.setContentDescription(on ? "Remove from favourites" : "Add to favourites");
    }

    void refresh() {
        if (ui == null) return;
        Song s = p.song();
        if (s != shown || (s == null && mini.getVisibility() == View.VISIBLE)) showSong(s);
        int test = p.testMode();
        boolean playing = p.playing && test == 0;
        Ui.playing(miniPlay, playing, 0);
        Ui.playing(playButton, playing, Ui.ACCENT);
        if (s != null && !wave.dragging) {
            long dur = Math.max(1, s.durationMs), pos = Math.min(p.positionMs(), dur);
            if (test == 0) { wave.setProgress(pos / (float) dur); Ui.put(elapsed, Ui.time(pos)); }
            Ui.put(total, Ui.time(s.durationMs));
        }
        boolean mixed = p.queue.shuffle();
        int rep = p.queue.repeat;
        paint(shuffle, mixed, "Shuffle " + (mixed ? "on" : "off"));
        String label = rep == PlayQueue.OFF ? "Repeat off" : rep == PlayQueue.ALL ? "Repeat all" : "Repeat one";
        if (!label.contentEquals(repeat.getContentDescription())) {
            repeat.setImageResource(rep == PlayQueue.ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
            paint(repeat, rep != PlayQueue.OFF, label);
        }
        Status now = status();
        Ui.put(strip, now.title);
        Ui.put(stripDetail, now.detail);
        Ui.put(stripVolume, p.sameVolume ? Math.round(p.hostVolume * 100) + "%" : "");
        if (homeState != null) {
            Ui.put(homeState, p.error.isEmpty() ? now.title : p.error);
            Ui.put(homeDetail, now.detail);
            Ui.paintDot(homeDot, now.good ? Ui.GREEN : Ui.ORANGE);
        }
        if (speakers) refreshSpeakers(test, now);
    }

    private static final class Status { boolean good; String title, detail, here, there; }

    private Status status() {
        Status s = new Status();
        boolean on = service.hostLink.connected();
        String speaker = service.speakerName(), other = service.hostLink.peerName();
        s.good = on && !speaker.isEmpty();
        s.here = (speaker.isEmpty() ? "No speaker" : speaker) + ", this phone";
        s.there = on ? other : "Not connected";
        s.title = !on ? "Waiting for the second phone" : speaker.isEmpty() ? "No Bluetooth speaker yet" : "Both phones connected";
        s.detail = !on ? "Open FlexStereo on it and tap Join" : speaker.isEmpty() ? "Connect one to this phone"
                : p.swapped ? other + " left, " + speaker + " right" : speaker + " left, " + other + " right";
        return s;
    }

    private static void paint(ImageButton b, boolean on, String label) {
        if (label.contentEquals(b.getContentDescription())) return;
        b.setContentDescription(label);
        b.setColorFilter(on ? Ui.ACCENT : Ui.WHITE);
    }

    // ---- Home ----

    private void goTo(int n) {
        if (page == n && n != LIBRARY) { home.smoothScrollTo(0, 0); return; }
        if (page == SEARCH) { remember(); keyboard(false); }
        page = n;
        open = null;
        showRows();
        if (n == SEARCH) keyboard(true);
    }

    private List<Song> byId(List<Long> ids) {
        Map<Long, Song> m = new HashMap<>();
        for (Song s : library) m.put(s.id, s);
        List<Song> out = new ArrayList<>();
        for (long i : ids) if (m.containsKey(i)) out.add(m.get(i));
        return out;
    }

    private void showHome() {
        if (page != HOME) return;
        homeBody.removeAllViews();
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        LinearLayout top = ui.line();
        top.setPadding(0, 0, ui.dp(8), 0);
        top.addView(ui.heading(h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening", 32), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(ui.icon(R.drawable.ic_power, "Exit", 48, v -> service.exit()));
        homeBody.addView(top);

        homeDot = ui.dot(Ui.ORANGE);
        homeState = ui.bold(ui.oneLine("", 15, Ui.WHITE));
        homeDetail = ui.oneLine("", 13, Ui.DIM);
        homeState.setPadding(0, 0, 0, 0); homeDetail.setPadding(0, 0, 0, 0);
        LinearLayout words = ui.column();
        words.addView(homeState); words.addView(homeDetail);
        LinearLayout card = ui.line(homeDot);
        card.setPadding(ui.dp(16), ui.dp(11), ui.dp(12), ui.dp(11));
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(ui.image(R.drawable.ic_chevron, 20, Ui.DIM));
        card.setContentDescription("Speakers");
        LinearLayout.LayoutParams l = ui.wide(-2, 12);
        l.setMargins(ui.dp(4), ui.dp(12), ui.dp(20), 0);
        homeBody.addView(ui.card(card, Ui.PANEL, 20, v -> showSpeakers()), l);

        if (library.isEmpty()) {
            homeBody.addView(ui.text(!loaded ? "No access to your music yet. Allow \"Music and audio\" for FlexStereo in Android settings."
                    : "No songs found. Copy some music to this phone, then open the app again.", 15, Ui.DIM), ui.wide(-2, 24));
            refreshStatusSoon();
            return;
        }
        List<Song> recent = byId(saved.recent());
        if (!recent.isEmpty()) {
            section("Recently played", null, null);
            LinearLayout strip = covers();
            for (int i = 0; i < recent.size(); i++) {
                Song s = recent.get(i);
                strip.addView(coverCard(s, s.title, s.artist, v -> { if (p.song() == s) openPlayer(true); else play(recent, recent.indexOf(s)); }));
            }
        }
        List<Song> newest = new ArrayList<>(library);
        newest.sort((x, y) -> Long.compare(y.added, x.added));
        Map<String, Song> albums = new LinkedHashMap<>();
        for (Song s : newest) { if (albums.size() >= 12) break; albums.putIfAbsent(s.album, s); }
        section("Recently added", null, null);
        LinearLayout strip = covers();
        for (Song s : albums.values()) strip.addView(coverCard(s, s.album, s.artist, v -> openGroup(1, s)));

        List<Song> loved = byId(saved.favourites());
        section("Your favourites", loved.isEmpty() ? null : "Shuffle all", v -> playMixed(loved));
        if (loved.isEmpty()) homeBody.addView(ui.text("Tap the heart in the player to keep a song here.", 15, Ui.DIM));
        for (int i = 0; i < Math.min(5, loved.size()); i++) {
            int n = i;
            View row = songRow(loved.get(i), null);
            row.setOnClickListener(v -> play(loved, n));
            homeBody.addView(row);
        }
        if (loved.size() > 5) {
            TextView all = ui.bold(ui.text("Show all " + loved.size(), 15, Ui.ACCENT));
            all.setMinHeight(ui.dp(48));
            all.setGravity(Gravity.CENTER_VERTICAL);
            all.setOnClickListener(v -> { Group g = new Group("Your favourites", ""); g.songs.addAll(loved); page = LIBRARY; open = g; showRows(); list.setSelection(0); });
            homeBody.addView(all);
        }
        refreshStatusSoon();
    }

    private void refreshStatusSoon() { root.post(this::refresh); }

    private void section(String name, String action, View.OnClickListener l) {
        LinearLayout r = ui.line();
        r.addView(ui.bold(ui.text(name, 18, Ui.WHITE)), new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            TextView t = ui.bold(ui.text(action, 14, Ui.ACCENT));
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.dp(16), 0, ui.dp(20), 0);
            t.setOnClickListener(l);
            r.addView(t, new LinearLayout.LayoutParams(-2, ui.dp(48)));
        }
        r.setMinimumHeight(ui.dp(48));
        homeBody.addView(r, ui.wide(-2, 10));
    }
    private LinearLayout covers() {
        LinearLayout r = ui.line();
        r.setGravity(Gravity.TOP);
        HorizontalScrollView s = new HorizontalScrollView(a);
        s.setHorizontalScrollBarEnabled(false);
        s.addView(r);
        homeBody.addView(s);
        return r;
    }
    private View coverCard(Song s, String name, String by, View.OnClickListener l) {
        int size = ui.dp(140);
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(4), 0, ui.dp(10), 0);
        ArtView v = new ArtView(a, ui.dp(22));
        c.addView(v, new LinearLayout.LayoutParams(size, size));
        c.addView(ui.bold(ui.oneLine(name, 15, Ui.WHITE)), new LinearLayout.LayoutParams(size, -2));
        TextView t = ui.oneLine(by, 13, Ui.DIM);
        t.setPadding(ui.dp(4), 0, 0, 0);
        c.addView(t, new LinearLayout.LayoutParams(size, -2));
        c.setOnClickListener(l);
        ui.press(c);
        Art.load(a, s, 360, v::setArt);
        return c;
    }
    /** @param kind 1 album, 2 artist */
    private void openGroup(int kind, Song s) {
        for (Group g : groups(kind)) if (g.songs.contains(s)) open = g;
        if (page == SEARCH) { remember(); keyboard(false); }
        page = LIBRARY;
        showRows();
        list.setSelection(0);
    }

    // ---- Library ----

    void loadSongs() {
        if (a.checkSelfPermission(MainActivity.musicPermission()) != PackageManager.PERMISSION_GRANTED) return;
        new Thread(() -> {
            List<Song> found = Song.loadAll(a);
            a.runOnUiThread(() -> { library = found; loaded = true; if (ui != null) showRows(); });
        }).start();
    }

    private void sortSongs(List<Song> l) {
        Comparator<Song> byTitle = (x, y) -> x.title.compareToIgnoreCase(y.title);
        Comparator<Song> by = sort == 1 ? (x, y) -> x.artist.compareToIgnoreCase(y.artist)
                : sort == 2 ? (x, y) -> Long.compare(y.added, x.added)
                : sort == 3 ? (x, y) -> Long.compare(y.durationMs, x.durationMs) : byTitle;
        l.sort(by.thenComparing(byTitle));
    }

    private static boolean has(String s, String q) { return s.toLowerCase(Locale.ROOT).contains(q); }

    private List<Group> groups(int kind) {
        Map<String, Group> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Song s : library) {
            String key = kind == 1 ? s.album : kind == 2 ? s.artist : s.folder;
            String name = kind == 3 ? key.substring(key.lastIndexOf('/') + 1) : key;
            m.computeIfAbsent(key, k -> new Group(name, kind == 1 ? s.artist : kind == 3 ? k : "")).songs.add(s);
        }
        List<Group> out = new ArrayList<>(m.values());
        for (Group g : out) sortSongs(g.songs);
        return out;
    }

    private void showRows() {
        rows.clear();
        boolean searching = page == SEARCH, history = searching && query.isEmpty();
        if (history) rows.addAll(history());
        else if (searching) {
            String q = query.toLowerCase(Locale.ROOT);
            List<Song> hits = new ArrayList<>();
            for (Song s : library) if (has(s.title, q) || has(s.artist, q) || has(s.album, q)) hits.add(s);
            sortSongs(hits);
            rows.addAll(hits);
        } else if (open != null) rows.addAll(open.songs);
        else if (tab == 0) { List<Song> all = new ArrayList<>(library); sortSongs(all); rows.addAll(all); }
        else rows.addAll(groups(tab));
        boolean albums = page == LIBRARY && open == null && tab == 1;
        Ui.show(home, page == HOME);
        Ui.show(libraryTop, page == LIBRARY && open == null);
        Ui.show(searchBar, searching);
        Ui.show(tabBar, page == LIBRARY && open == null);
        Ui.show(groupBar, page == LIBRARY && open != null);
        Ui.show(list, page != HOME && !albums);
        Ui.show(grid, albums);
        for (int i = 0; i < 3; i++) {
            LinearLayout item = (LinearLayout) nav.getChildAt(i);
            int color = i == page ? Ui.ACCENT : Ui.DIM;
            ((ImageView) item.getChildAt(0)).setColorFilter(color);
            ((TextView) item.getChildAt(1)).setTextColor(color);
            item.setSelected(i == page);
        }
        if (open != null) Ui.put(groupTitle, open.name);
        for (int i = 0; i < TABS.length; i++) {
            TextView t = (TextView) tabBar.getChildAt(i);
            t.setTextColor(i == tab ? Ui.BG : 0xFFD5E3DF);
            ((GradientDrawable) ((RippleDrawable) t.getBackground()).getDrawable(0)).setColor(i == tab ? Ui.ACCENT : Ui.PANEL);
            t.setSelected(i == tab);
        }
        Ui.put(empty, history ? "Type to search. Your recent searches will show here." : searching ? "Nothing found for \"" + query + "\"."
                : !loaded ? "No access to your music yet. Allow \"Music and audio\" for FlexStereo in Android settings."
                : "No songs found. Copy some music to this phone, then open the app again.");
        Ui.show(empty, page != HOME && rows.isEmpty());
        adapter.notifyDataSetChanged();
        covers.notifyDataSetChanged();
        showHome();
    }

    private void tapRow(int i) {
        Object o = rows.get(i);
        if (o instanceof String) { searchBox.setText((String) o); searchBox.setSelection(searchBox.length()); return; }
        if (o instanceof Group) { open = (Group) o; showRows(); list.setSelection(0); return; }
        if (page == SEARCH) { remember(); keyboard(false); }
        List<Song> songs = new ArrayList<>();
        for (Object r : rows) songs.add((Song) r);
        play(songs, i);
    }

    boolean back() {
        if (playerOpen) { openPlayer(false); return true; }
        if (open != null) { open = null; showRows(); return true; }
        if (page != HOME) { goTo(HOME); return true; }
        return false;
    }

    private void keyboard(boolean on) {
        InputMethodManager m = a.getSystemService(InputMethodManager.class);
        if (on) { searchBox.requestFocus(); searchBox.post(() -> m.showSoftInput(searchBox, 0)); }
        else m.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
    }
    private List<String> history() {
        String h = prefs.getString("history", "");
        return h.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(h.split("\n")));
    }
    private void remember() {
        if (query.isEmpty()) return;
        List<String> h = history();
        h.removeIf(x -> x.equalsIgnoreCase(query));
        h.add(0, query);
        prefs.edit().putString("history", String.join("\n", h.subList(0, Math.min(MAX_HISTORY, h.size())))).apply();
    }

    private void chooseSort(View anchor) {
        PopupMenu m = new PopupMenu(a, anchor);
        for (int i = 0; i < SORTS.length; i++) m.getMenu().add(1, i, i, SORTS[i]).setChecked(i == sort);
        m.getMenu().setGroupCheckable(1, true, true);
        m.setOnMenuItemClickListener(x -> {
            sort = x.getItemId();
            prefs.edit().putInt("sort", sort).apply();
            if (open != null) sortSongs(open.songs);
            showRows();
            return true;
        });
        m.show();
    }

    private void songMenu(View anchor, Song s) {
        PopupMenu m = new PopupMenu(a, anchor);
        String[] items = {"Play next", "Add to queue", "Go to album", "Go to artist", saved.isFavourite(s.id) ? "Remove from favourites" : "Add to favourites"};
        for (int i = 0; i < items.length; i++) m.getMenu().add(0, i, i, items[i]);
        m.setOnMenuItemClickListener(x -> {
            int id = x.getItemId();
            if (id == 4) { saved.toggleFavourite(s.id); paintHeart(); showHome(); return true; }
            if (id < 2) {
                p.add(s, id == 0);
                Toast.makeText(a, id == 0 ? "Plays next" : "Added to queue", Toast.LENGTH_SHORT).show();
                refresh();
                return true;
            }
            openGroup(id - 1, s);
            return true;
        });
        m.show();
    }

    private static final class Holder { ArtView art; TextView a, b, time; ImageButton more; Object row; }

    private View songRow(Object row, View v) {
        Holder h;
        if (v == null) {
            h = new Holder();
            h.art = new ArtView(a, ui.dp(13));
            h.a = ui.oneLine("", 16, Ui.WHITE);
            h.b = ui.oneLine("", 13, Ui.DIM);
            h.a.setPadding(0, 0, 0, 0); h.b.setPadding(0, 0, 0, 0);
            h.time = ui.text("", 13, Ui.DIM);
            Holder k = h;
            h.more = ui.icon(R.drawable.ic_more, "Song options", 48, x -> songMenu(x, (Song) k.row));
            h.more.setFocusable(false);
            h.more.setColorFilter(Ui.DIM);
            LinearLayout words = ui.column();
            words.setPadding(ui.dp(14), 0, ui.dp(4), 0);
            words.addView(h.a); words.addView(h.b);
            LinearLayout l = ui.line();
            l.setPadding(row instanceof Song && page == HOME ? ui.dp(4) : ui.dp(20), ui.dp(7), ui.dp(4), ui.dp(7));
            l.setMinimumHeight(ui.dp(62));
            l.addView(h.art, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            l.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            l.addView(h.time);
            l.addView(h.more);
            l.setTag(h);
            v = l;
        } else h = (Holder) v.getTag();
        h.row = row;
        boolean song = row instanceof Song;
        Ui.show(h.more, song); Ui.show(h.time, song);
        Ui.show(h.art, !(row instanceof String)); Ui.show(h.b, !(row instanceof String));
        Song pic = null;
        if (song) {
            Song s = pic = (Song) row;
            h.a.setText(s.title); h.b.setText(s.artist); h.time.setText(Ui.time(s.durationMs));
            h.a.setTextColor(shown != null && s.id == shown.id ? Ui.ACCENT : Ui.WHITE);
        } else if (row instanceof Group) {
            Group g = (Group) row;
            pic = g.songs.get(0);
            h.a.setText(g.name);
            h.b.setText(g.songs.size() + (g.songs.size() == 1 ? " song" : " songs") + (g.detail.isEmpty() ? "" : ", " + g.detail));
            h.a.setTextColor(Ui.WHITE);
        } else { h.a.setText((String) row); h.a.setTextColor(Ui.WHITE); }
        h.art.setArt(null);
        if (pic != null) Art.load(a, pic, 160, b -> { if (h.row == row) h.art.setArt(b); });
        return v;
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup parent) { return songRow(rows.get(i), v); }
    }

    /** Albums as large covers. */
    private final class Covers extends BaseAdapter {
        @Override public int getCount() { return page == LIBRARY && open == null && tab == 1 ? rows.size() : 0; }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                h = new Holder();
                h.art = new ArtView(a, ui.dp(24));
                h.a = ui.bold(ui.oneLine("", 16, Ui.WHITE));
                h.b = ui.oneLine("", 13, Ui.DIM);
                h.b.setPadding(ui.dp(4), 0, 0, 0);
                LinearLayout c = ui.column();
                c.addView(h.art, new LinearLayout.LayoutParams(cover, cover));
                c.addView(h.a, ui.wide(-2, 4)); c.addView(h.b);
                c.setLayoutParams(new AbsListView.LayoutParams(cover, -2));
                c.setTag(h);
                v = c;
            } else h = (Holder) v.getTag();
            Group g = (Group) rows.get(i);
            Holder k = h;
            h.row = g;
            h.a.setText(g.name); h.b.setText(g.detail);
            h.art.setArt(null);
            Art.load(a, g.songs.get(0), 360, b -> { if (k.row == g) k.art.setArt(b); });
            return v;
        }
    }

    // ---- Sheets ----

    private Dialog sheet(String heading, View content, boolean tall) {
        close();
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(16), ui.dp(8), ui.dp(8), ui.dp(16));
        GradientDrawable g = ui.round(Ui.PANEL, 0);
        float r = ui.dp(20);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        c.setBackground(g);
        Dialog d = new Dialog(a, android.R.style.Theme_Material_Dialog);
        LinearLayout top = ui.line();
        top.addView(ui.heading(heading, 22), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(ui.icon(R.drawable.ic_close, "Close", 48, v -> d.dismiss()));
        c.addView(top);
        c.addView(content, new LinearLayout.LayoutParams(-1, tall ? 0 : -2, tall ? 1 : 0));
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(c);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setGravity(Gravity.BOTTOM);
        w.setWindowAnimations(android.R.style.Animation_InputMethod);
        w.setLayout(-1, tall ? a.getResources().getDisplayMetrics().heightPixels * 3 / 4 : -2);
        d.setOnDismissListener(x -> { if (sheet == d) { sheet = null; speakers = false; } });
        sheet = d;
        d.show();
        return d;
    }

    private void showQueue() {
        ListView l = new ListView(a);
        l.setDivider(null);
        List<Song> items = new ArrayList<>();
        BaseAdapter q = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) {
                Song s = items.get(i);
                boolean current = i == p.queue.index();
                LinearLayout words = ui.column();
                words.addView(ui.oneLine(s.title, 16, current ? Ui.ACCENT : Ui.WHITE));
                words.addView(ui.oneLine(s.artist, 13, Ui.DIM));
                LinearLayout row = ui.line();
                row.setMinimumHeight(ui.dp(56));
                row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                if (!current) {
                    ImageButton x = ui.icon(R.drawable.ic_close, "Remove from queue", 48, v -> {
                        synchronized (p) { p.queue.remove(i); items.clear(); items.addAll(p.queue.items()); }
                        notifyDataSetChanged();
                    });
                    x.setFocusable(false);
                    x.setColorFilter(Ui.DIM);
                    row.addView(x);
                }
                return row;
            }
        };
        synchronized (p) { items.addAll(p.queue.items()); }
        l.setAdapter(q);
        l.setOnItemClickListener((x, v, i, id) -> { service.requestFocus(); p.jump(i); refresh(); q.notifyDataSetChanged(); });
        sheet("Play queue", l, true);
        l.setSelection(Math.max(0, p.queue.index() - 1));
    }

    private void showSpeakers() {
        close();
        Dialog d = new Dialog(a, android.R.style.Theme_Material_NoActionBar);
        SpeakerView.Level level = () -> service.out.renderer.level;
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), ui.dp(16));
        ImageButton back = ui.icon(R.drawable.ic_back, "Back", 48, v -> d.dismiss());
        LinearLayout.LayoutParams edge = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        edge.setMarginStart(-ui.dp(10));
        c.addView(back, edge);
        c.addView(ui.heading("Speakers", 32));
        stateDot = ui.dot(Ui.ORANGE);
        stateText = ui.text("", 15, 0xFFC3D3CF);
        stateText.setPadding(0, 0, 0, 0);
        LinearLayout state = ui.line(stateDot);
        state.addView(stateText, new LinearLayout.LayoutParams(0, -2, 1));
        state.setPadding(ui.dp(4), ui.dp(2), 0, 0);
        c.addView(state);

        leftSpeaker = new SpeakerView(a, Ui.ACCENT, level);
        rightSpeaker = new SpeakerView(a, Ui.ORANGE, level);
        leftName = ui.text("", 14, Ui.DIM);
        rightName = ui.text("", 14, Ui.DIM);
        ImageButton swap = ui.icon(R.drawable.ic_swap, "Swap left and right", 48, v -> { p.swapped = !p.swapped; service.saveSettings(); refresh(); });
        swap.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x30FFFFFF), ui.round(0xFF233531, 24), null));
        LinearLayout pair = ui.line();
        pair.setGravity(Gravity.TOP);
        pair.addView(side(leftSpeaker, "Left", leftName), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        mid.topMargin = ui.dp(56);
        pair.addView(swap, mid);
        pair.addView(side(rightSpeaker, "Right", rightName), new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(pair, ui.wide(-2, 22));

        hostVolumeText = ui.bold(ui.text("", 17, Ui.WHITE));
        hostVolumeValue = ui.heading("", 26);
        hostVolume = ui.slider(100, Math.round(p.hostVolume * 100), v -> { service.changeHostVolume(v / 100f); refresh(); }, "Volume");
        peerVolumeText = ui.bold(ui.text("Second phone", 17, Ui.WHITE));
        peerVolumeValue = ui.heading("", 26);
        peerVolume = ui.slider(100, Math.round(p.peerVolume * 100), v -> { service.changePeerVolume(v / 100f); refresh(); }, "Second phone's volume");
        LinearLayout volume = ui.column();
        volume.setBackground(ui.round(Ui.PANEL, 26));
        volume.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(4));
        volume.addView(ends(hostVolumeText, hostVolumeValue)); volume.addView(hostVolume);
        LinearLayout second = ui.column();
        second.addView(ends(peerVolumeText, peerVolumeValue)); second.addView(peerVolume);
        Ui.show(second, !p.sameVolume);
        volume.addView(second);
        c.addView(volume, ui.wide(-2, 24));

        Switch separate = new Switch(a);
        separate.setText("Set each speaker separately");
        separate.setTypeface(ui.regular);
        separate.setTextSize(16);
        separate.setTextColor(Ui.WHITE);
        separate.setPadding(ui.dp(18), 0, ui.dp(14), 0);
        separate.setBackground(ui.round(Ui.PANEL, 20));
        separate.setChecked(!p.sameVolume);
        separate.setOnCheckedChangeListener((v, on) -> { service.setSameVolume(!on); Ui.show(second, on); refresh(); });
        c.addView(separate, ui.wide(56, 10));

        LinearLayout tune = ui.column();
        tune.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(14));
        sides = ui.button("Left/right check", v -> test(HostPlayer.SIDES));
        clicks = ui.button("Sync clicks", v -> test(HostPlayer.CLICKS));
        tune.addView(ui.text("Play the sync clicks, then move the slider until two clicks become one.", 14, Ui.DIM));
        tune.addView(ui.row(sides, clicks), ui.wide(-2, 8));
        delayText = ui.bold(ui.text("", 15, Ui.WHITE));
        delayBar = ui.slider(1000, p.delay + 500, v -> setDelay(v - 500), "Delay");
        tune.addView(delayText, ui.wide(-2, 10)); tune.addView(delayBar);
        tune.addView(ui.row(ui.button("−5 ms", v -> nudge(-5)), ui.button("Reset", v -> nudge(-p.delay)), ui.button("+5 ms", v -> nudge(5))));
        detail = ui.text("", 13, Ui.DIM);
        tune.addView(detail, ui.wide(-2, 8));
        tune.setVisibility(View.GONE);
        ImageView arrow = ui.image(R.drawable.ic_chevron, 20, Ui.DIM);
        LinearLayout words = ui.column();
        TextView t1 = ui.text("Fine-tune the sync", 16, Ui.WHITE), t2 = ui.text("Use this if you hear an echo", 13, Ui.DIM);
        t1.setPadding(0, 0, 0, 0); t2.setPadding(0, 0, 0, 0);
        words.addView(t1); words.addView(t2);
        LinearLayout head = ui.line();
        head.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        head.setMinimumHeight(ui.dp(68));
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(arrow);
        ScrollView scroll = new ScrollView(a);
        head.setOnClickListener(v -> {
            boolean on = tune.getVisibility() != View.VISIBLE;
            Ui.show(tune, on);
            arrow.animate().rotation(on ? 90 : 0).setDuration(160).start();
            if (on) scroll.post(() -> scroll.smoothScrollTo(0, c.getHeight()));
        });
        LinearLayout card = ui.column();
        card.setBackground(ui.round(Ui.PANEL, 20));
        card.addView(head); card.addView(tune);
        c.addView(card, ui.wide(-2, 10));

        TextView leave = ui.bold(ui.text("Disconnect", 16, Ui.RED));
        leave.setGravity(Gravity.CENTER);
        leave.setMinHeight(ui.dp(48));
        leave.setOnClickListener(v -> { close(); a.stopService(new Intent(a, StereoService.class)); });
        TextView quit = ui.bold(ui.text("Exit app", 16, Ui.RED));
        quit.setGravity(Gravity.CENTER);
        quit.setMinHeight(ui.dp(48));
        quit.setOnClickListener(v -> { close(); service.exit(); });
        c.addView(ui.row(leave, quit), ui.wide(-2, 14));

        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        scroll.addView(c);
        d.setContentView(scroll);
        Window w = d.getWindow();
        w.setStatusBarColor(Ui.BG);
        w.setNavigationBarColor(Ui.BG);
        d.setOnDismissListener(x -> { if (sheet == d) { sheet = null; speakers = false; } });
        sheet = d;
        speakers = true;
        refresh();
        d.show();
    }

    private View side(View picture, String name, TextView who) {
        LinearLayout c = ui.column();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(picture, new LinearLayout.LayoutParams(ui.dp(120), ui.dp(166)));
        TextView t = ui.bold(ui.text(name, 18, Ui.WHITE));
        t.setGravity(Gravity.CENTER); who.setGravity(Gravity.CENTER);
        who.setPadding(0, 0, 0, 0);
        c.addView(t, ui.wide(-2, 6)); c.addView(who);
        return c;
    }
    private View ends(TextView left, TextView right) {
        LinearLayout l = ui.line();
        l.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(right);
        return l;
    }

    private void refreshSpeakers(int test, Status now) {
        List<String> ips = HostLink.addresses();
        Ui.paintDot(stateDot, now.good ? Ui.GREEN : Ui.ORANGE);
        Ui.put(stateText, now.title.startsWith("Waiting") ? now.title + ". " + now.detail + ". This phone's address: "
                + (ips.isEmpty() ? "no Wi-Fi or hotspot" : String.join(" or ", ips)) : now.good ? now.title : now.title + ". " + now.detail);
        Ui.put(leftName, p.swapped ? now.there : now.here);
        Ui.put(rightName, p.swapped ? now.here : now.there);
        Ui.put(detail, MainActivity.sync(service));
        Ui.put(clicks, test == HostPlayer.CLICKS ? "Stop clicks" : "Sync clicks");
        Ui.put(sides, test == HostPlayer.SIDES ? "Stop check" : "Left/right check");
        int ms = p.delay, hv = Math.round(p.hostVolume * 100), pv = Math.round(p.peerVolume * 100);
        Ui.put(delayText, ms == 0 ? "No delay" : ms > 0 ? "This phone's speaker delayed " + ms + " ms" : "Other speaker delayed " + -ms + " ms");
        Ui.put(hostVolumeText, p.sameVolume ? "Volume on both" : "This phone");
        Ui.put(hostVolumeValue, hv + "%");
        Ui.put(peerVolumeValue, pv + "%");
        if (!hostVolume.isPressed()) hostVolume.setProgress(hv);
        if (!peerVolume.isPressed()) peerVolume.setProgress(pv);
    }

    private void test(int kind) {
        if (p.testMode() == kind) p.pause();
        else { service.requestFocus(); p.playTest(kind); }
        refresh();
    }
    private void nudge(int by) { delayBar.setProgress(Math.max(0, Math.min(1000, p.delay + by + 500))); setDelay(delayBar.getProgress() - 500); }
    private void setDelay(int ms) { p.delay = ms; service.saveSettings(); refresh(); }
}
