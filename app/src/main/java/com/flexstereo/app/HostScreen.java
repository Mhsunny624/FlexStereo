package com.flexstereo.app;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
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
    private static final String[] TABS = {"Songs", "Albums", "Artists", "Folders", "Playlists"};
    private static final String[] SORTS = {"Title", "Artist", "Recently added", "Longest first"};
    private static final int MAX_HISTORY = 8;

    private static final int PLAYLIST = 4, LOVED = 5, SMART = 6;
    private static final Object NEW_PLAYLIST = new Object();

    /** An album, artist, folder or playlist: kind is its place in TABS, or LOVED. */
    private static final class Group {
        final int kind; final String key, name, detail; final List<Song> songs = new ArrayList<>();
        Group(int kind, String key, String n, String d) { this.kind = kind; this.key = key; name = n; detail = d; }
    }

    final StereoService service;
    final MainActivity a;
    final HostPlayer p;
    final SharedPreferences prefs;
    Ui ui;
    final AutoSync autoSync;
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
    private SeekWave wave;
    private Backdrop backdrop;
    private Song shown;
    final Saved saved;
    private FrameLayout artBox;
    private ArtView sideArt;
    private Bitmap bigCover;
    private boolean sliding;
    private int sideWay;
    private HorizontalScrollView tabs;
    private PullView pull;
    private View listHead;
    private LinearLayout headInside;
    private ArtView headArt;
    private TextView headTitle, headDetail;
    private ImageButton groupMore, lyricsButton;
    private ScrollView lyricsView;
    private LinearLayout lyricsLines;
    private Lyrics lyrics;
    private Song lyricsOf;
    private int lyricsAt = -2;
    private boolean lyricsOpen, updateShown;
    private HostPages.Stand stand;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.database.ContentObserver watcher;
    private final Runnable reload = this::loadSongs;
    private int before = -1;
    TextView updateRow;
    Button updateButton;
    // Speakers page and other sheets
    private Dialog sheet;
    private Button clicks, sides, autoButton, touchButton;
    private Blob autoBlob;
    /** Colour of the player's controls. */
    private int tint = Ui.GLOW;
    private Wavy autoBar;
    private LinearLayout autoLevels;
    private List<Phone> levelsOf;
    private View stateDot;
    private ImageView code;
    private LinearLayout codeCard;
    private String codeFor = "";
    private TextView autoText, stateText, detail, addPhone;
    private LinearLayout picturesBox, volumeBox, delayBox;
    private String shownPhones = "";
    private boolean showCode;
    /** Keep the sliders in step with changes made elsewhere. */
    private final List<Runnable> sliders = new ArrayList<>();
    private boolean speakers;

    HostScreen(MainActivity a, StereoService s) {
        this.a = a; service = s; p = s.player;
        saved = new Saved(a);
        prefs = a.getSharedPreferences("settings", Context.MODE_PRIVATE);
        tab = prefs.getInt("tab", 0);
        sort = prefs.getInt("sort", 0);
        autoSync = s.autoSync;
        watcher = new android.database.ContentObserver(main) {
            @Override public void onChange(boolean self) { main.removeCallbacks(reload); main.postDelayed(reload, 1500); } // a download has finished, say
        };
        a.getContentResolver().registerContentObserver(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, watcher);
        loadSongs();
    }

    void close() { if (sheet != null) sheet.dismiss(); if (stand != null) stand.dialog.dismiss(); }
    void destroy() { close(); main.removeCallbacksAndMessages(null); a.getContentResolver().unregisterContentObserver(watcher); }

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
        sliding = false;
        Ui.edge(a, root, playerOpen, top -> { pages.setPadding(0, top, 0, 0); controls.setPadding(0, top, 0, 0); });
        shown = null;
        lyricsOf = null;
        showLyrics(lyricsOpen);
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
        tabs = new HorizontalScrollView(a);
        tabs.setHorizontalScrollBarEnabled(false);
        tabs.addView(tabBar);
        for (int i = 0; i < TABS.length; i++) {
            int n = i;
            TextView t = ui.chip(TABS[i], false);
            t.setOnClickListener(v -> { tab = n; prefs.edit().putInt("tab", n).apply(); showRows(); list.setSelection(0); });
            tabBar.addView(t);
        }
        pages.addView(tabs);

        groupTitle = ui.heading("", 22);
        groupTitle.setSingleLine();
        groupTitle.setEllipsize(TextUtils.TruncateAt.END);
        groupBar = ui.line(ui.icon(R.drawable.ic_back, "Back", 48, v -> back()));
        groupBar.setPadding(ui.dp(4), ui.dp(4), ui.dp(8), 0);
        groupBar.addView(groupTitle, new LinearLayout.LayoutParams(0, -2, 1));
        groupMore = ui.icon(R.drawable.ic_more, "Playlist options", 48, this::playlistMenu);
        groupBar.addView(groupMore);
        pages.addView(groupBar);

        list = new ListView(a);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.addHeaderView(buildHead(), null, false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((l, v, i, id) -> { if (i >= 1) tapRow(i - 1); });
        list.setOnTouchListener(new SwipeRows(ui, list, i -> i >= 1 && i <= rows.size() && rows.get(i - 1) instanceof Song ? (Song) rows.get(i - 1) : null, this::queue));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) { }
            @Override public void onScroll(AbsListView v, int first, int count, int all) { shrinkHead(first); }
        });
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
        pull = new PullView(ui, () -> page == HOME ? home : grid.getVisibility() == View.VISIBLE ? grid : list, this::rescan);
        FrameLayout body = pull;
        body.addView(empty); body.addView(list); body.addView(grid); body.addView(home);
        pull.ready();
        pages.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        miniArt = new ArtView(a, ui.dp(14));
        miniTitle = ui.bold(ui.oneLine("", 15, Ui.WHITE));
        miniArtist = ui.oneLine("", 13, Ui.DIM);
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
        ui.fg = Ui.LIGHT;
        LinearLayout top = ui.line(ui.icon(R.drawable.ic_down, "Close player", 48, v -> openPlayer(false)));
        top.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        album = ui.bold(ui.oneLine("", 14, 0xFFD5E3DF));
        album.setGravity(Gravity.CENTER);
        top.addView(album, new LinearLayout.LayoutParams(0, -2, 1));
        lyricsButton = ui.icon(R.drawable.ic_lyrics, "Show lyrics", 48, v -> showLyrics(!lyricsOpen));
        top.addView(lyricsButton);
        top.addView(ui.icon(R.drawable.ic_queue, "Play queue", 48, v -> showQueue()));
        top.addView(ui.icon(R.drawable.ic_more, "More", 48, this::playerMenu));

        art = new ArtView(a, ui.dp(28));
        art.setPadding(ui.dp(26), ui.dp(8), ui.dp(26), ui.dp(8));
        sideArt = new ArtView(a, ui.dp(28));
        sideArt.setPadding(ui.dp(26), ui.dp(8), ui.dp(26), ui.dp(8));
        sideArt.setVisibility(View.GONE);
        lyricsLines = ui.column();
        lyricsView = new ScrollView(a);
        lyricsView.setVerticalScrollBarEnabled(false);
        lyricsView.setVerticalFadingEdgeEnabled(true);
        lyricsView.setFadingEdgeLength(ui.dp(60));
        lyricsView.addView(lyricsLines);
        artBox = new FrameLayout(a);
        artBox.addView(sideArt); artBox.addView(art); artBox.addView(lyricsView);
        artBox.setContentDescription("Album art. Swipe sideways to change song, down to close, or tap for lyrics.");
        artBox.setOnTouchListener(new ArtTouch());

        title = ui.heading("", wide ? 24 : 30);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, 0, 0, 0);
        artist = ui.oneLine("", 16, 0xFFC3D3CF);
        artist.setPadding(0, 0, 0, 0);
        heart = ui.icon(R.drawable.ic_heart, "Add to favourites", 48, v -> {
            Song s = p.song();
            if (s == null) return;
            Ui.tick(v);
            heart.animate().cancel();
            heart.setAlpha(0.3f);
            heart.animate().alpha(1).setDuration(260).start();
            saved.toggleFavourite(s.id);
            paintHeart();
            if (page == HOME) showHome();
        });
        LinearLayout names = ui.column();
        names.addView(title); names.addView(artist);
        LinearLayout head = ui.line();
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(heart);
        wave = new SeekWave(ui, new SeekWave.Listener() {
            @Override public String time(float at) { return Ui.time((long) (at * duration())); }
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
        playButton = ui.playButton(Ui.GLOW, v -> toggle());
        LinearLayout controls = ui.line(shuffle, stretch(), ui.icon(R.drawable.ic_prev, "Previous", 60, v -> { Ui.tick(v); if (p.positionMs() < 4000) slide(-1); else { service.requestFocus(); p.previous(); refresh(); } }), stretch(),
                playButton, stretch(), ui.icon(R.drawable.ic_next, "Next", 60, v -> { Ui.tick(v); slide(1); }), stretch(), repeat);

        SpeakerView.Level level = () -> playerOpen && !speakers ? service.out.renderer.level : 0;
        LinearLayout pair = ui.line();
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ui.dp(26), ui.dp(36));
        gap.setMarginStart(ui.dp(8));
        pair.addView(new SpeakerView(a, Ui.GLOW, level), new LinearLayout.LayoutParams(ui.dp(26), ui.dp(36)));
        pair.addView(new SpeakerView(a, Ui.ORANGE, level), gap);
        strip = ui.bold(ui.oneLine("", 15, Ui.LIGHT));
        stripDetail = ui.oneLine("", 13, 0xFFC3D3CF);
        strip.setPadding(0, 0, 0, 0); stripDetail.setPadding(0, 0, 0, 0);
        stripVolume = ui.bold(ui.text("", 16, Ui.LIGHT));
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
        low.addView(wave, ui.wide(wide ? 44 : 72, wide ? 4 : 0));
        low.addView(ui.row(elapsed, total));
        low.addView(controls, ui.wide(-2, wide ? 0 : 8));
        low.addView(speakersCard, ui.wide(wide ? 54 : 64, wide ? 8 : 22));
        lower = low;
        ui.fg = Ui.WHITE;

        LinearLayout c = ui.column();
        c.addView(top);
        if (wide) {
            LinearLayout both = ui.line();
            both.addView(artBox, new LinearLayout.LayoutParams(0, -1, 2));
            both.addView(low, new LinearLayout.LayoutParams(0, -1, 3));
            c.addView(both, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            c.addView(artBox, new LinearLayout.LayoutParams(-1, 0, 1));
            c.addView(low);
        }
        return c;
    }

    private View stretch() { View v = new View(a); v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1)); return v; }
    // ---- Player ----

    private long duration() { Song s = p.song(); return s == null ? 0 : s.durationMs; }
    private void toggle() { Ui.tick(root); service.requestFocus(); p.toggle(); refresh(); }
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
        Ui.bars(a.getWindow(), root, Ui.EDGE, playerOpen);
        Ui.show(player, playerOpen);
        behind.setVisibility(playerOpen ? View.INVISIBLE : View.VISIBLE);
    }

    /** Sideways swipe changes song, downward swipe closes the player, a tap shows the lyrics. */
    private final class ArtTouch implements View.OnTouchListener {
        private float x, y;
        private int axis;
        @Override public boolean onTouch(View v, MotionEvent e) {
            float dx = e.getRawX() - x, dy = e.getRawY() - y;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x = e.getRawX(); y = e.getRawY(); axis = 0; return !sliding;
                case MotionEvent.ACTION_MOVE:
                    if (axis == 0 && Math.max(Math.abs(dx), Math.abs(dy)) > ui.dp(12)) axis = Math.abs(dx) > Math.abs(dy) ? 1 : 2;
                    if (axis == 1) drag(dx);
                    if (axis == 2) { behind.setVisibility(View.VISIBLE); player.setTranslationY(Math.max(0, dy)); }
                    return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                    if (axis == 0 && up) showLyrics(true);
                    if (axis == 1) {
                        if (up && Math.abs(dx) > v.getWidth() / 4f) { Ui.tick(v); slide(dx < 0 ? 1 : -1); }
                        else {
                            art.animate().translationX(0).setDuration(200).start();
                            sideArt.animate().translationX(dx < 0 ? v.getWidth() : -v.getWidth()).setDuration(200).withEndAction(() -> { if (!sliding) sideArt.setVisibility(View.GONE); }).start();
                        }
                    }
                    if (axis == 2) {
                        if (up && dy > ui.dp(110)) openPlayer(false);
                        else player.animate().translationY(0).setDuration(180).withEndAction(HostScreen.this::settle).start();
                    }
                    return true;
            }
            return false;
        }
    }

    /** Shows the neighbouring cover beside the current one. */
    private void prepareSide(int way) {
        if (sideWay == way && sideArt.getVisibility() == View.VISIBLE) return;
        sideWay = way;
        sideArt.animate().cancel();
        sideArt.setVisibility(View.VISIBLE);
        Song s;
        synchronized (p) { s = p.queue.peek(way); }
        sideArt.setArt(null);
        ArtView side = sideArt;
        if (s != null) Art.load(a, s, 900, b -> { if (sideWay == way) side.setArt(b); });
    }
    private void drag(float dx) {
        int way = dx < 0 ? 1 : -1;
        prepareSide(way);
        art.setTranslationX(dx);
        sideArt.setTranslationX(dx + way * artBox.getWidth());
    }
    /** Moves to the next (1) or previous (-1) song while its cover slides in. */
    private void slide(int way) {
        service.requestFocus();
        int w = artBox.getWidth();
        if (!sliding && !lyricsOpen && w > 0 && p.song() != null) {
            boolean dragged = art.getTranslationX() != 0;
            prepareSide(way);
            if (!dragged) sideArt.setTranslationX(way * w);
            sliding = true;
            bigCover = null;
            ArtView from = art, to = sideArt;
            from.animate().translationX(-way * w).setDuration(260).start();
            to.animate().translationX(0).setDuration(260).withEndAction(() -> {
                if (from != art) return;
                sliding = false;
                from.setArt(bigCover);
                from.setTranslationX(0);
                to.setVisibility(View.GONE);
                sideWay = 0;
            }).start();
        }
        if (way > 0) p.next(); else { synchronized (p) { p.queue.previous(); p.jump(p.queue.index()); } }
        refresh();
    }

    // ---- Lyrics ----

    private void showLyrics(boolean on) {
        lyricsOpen = on;
        lyricsView.setVisibility(on ? View.VISIBLE : View.GONE);
        art.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        lyricsButton.setContentDescription(on ? "Hide lyrics" : "Show lyrics");
        lyricsButton.setColorFilter(on ? tint : Ui.LIGHT);
        if (on) loadLyrics();
    }
    private void loadLyrics() {
        Song s = p.song();
        if (s == null || s == lyricsOf) return;
        lyricsOf = s;
        lyrics = null;
        lyricsLines.removeAllViews();
        new Thread(() -> {
            Lyrics found = null;
            try (java.io.InputStream in = a.getContentResolver().openInputStream(s.uri)) { if (in != null) found = Lyrics.read(in); }
            catch (java.io.IOException | RuntimeException ignored) { }
            String note = "This song's file has no lyrics in it.";
            boolean online = false, again = false;
            if (found == null && prefs.getBoolean("onlineLyrics", true)) {
                a.runOnUiThread(() -> { if (lyricsOf == s) searchingLyrics(); });
                try {
                    found = OnlineLyrics.find(a, s);
                    online = found != null;
                    note = "No lyrics in this song's file, and none found online.";
                } catch (java.io.IOException | RuntimeException e) { note = "Couldn't look for lyrics online. Check the internet connection."; again = true; }
            }
            Lyrics l = found;
            String why = note;
            boolean from = online, retry = again;
            a.runOnUiThread(() -> { if (lyricsOf == s) fillLyrics(l, from, why, retry); });
        }).start();
    }
    /** Looks again, after a failure or a change in the settings. */
    void lyricsAgain() { lyricsOf = null; if (lyricsOpen) loadLyrics(); }
    private void searchingLyrics() {
        lyricsLines.removeAllViews();
        lyricsLines.setPadding(ui.dp(26), Math.max(ui.dp(24), artBox.getHeight() / 2 - ui.dp(60)), ui.dp(26), ui.dp(24));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ui.dp(64), ui.dp(64));
        l.gravity = Gravity.CENTER_HORIZONTAL;
        lyricsLines.addView(new Blob(a, Ui.GLOW, 0x24FFFFFF), l);
        TextView t = ui.text("Looking for lyrics…", 16, Ui.LIGHT);
        t.setGravity(Gravity.CENTER);
        lyricsLines.addView(t, ui.wide(-2, 10));
    }
    private void fillLyrics(Lyrics l, boolean online, String why, boolean retry) {
        lyrics = l;
        lyricsAt = -2;
        lyricsLines.removeAllViews();
        lyricsView.scrollTo(0, 0);
        int room = Math.max(ui.dp(40), artBox.getHeight() / 2 - ui.dp(30));
        boolean timed = l != null && l.timed;
        lyricsLines.setPadding(ui.dp(26), timed ? room : ui.dp(24), ui.dp(26), timed ? room : ui.dp(40));
        if (l == null) {
            lyricsLines.addView(ui.text(why + "\n\nTap the lyrics button to go back to the cover.", 17, Ui.LIGHT));
            if (retry) {
                TextView t = ui.bold(ui.text("Try again", 17, Ui.GLOW));
                t.setMinHeight(ui.dp(48));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setOnClickListener(v -> lyricsAgain());
                lyricsLines.addView(t, ui.wide(-2, 8));
            }
            return;
        }
        for (Lyrics.Line line : l.lines) {
            TextView t = ui.bold(ui.text(line.text.isEmpty() ? " " : line.text, timed ? 22 : 18, Ui.LIGHT));
            t.setPadding(0, ui.dp(timed ? 8 : 3), 0, ui.dp(timed ? 8 : 3));
            if (timed) { t.setAlpha(0.55f); t.setOnClickListener(v -> { p.seek(line.ms); refresh(); }); }
            lyricsLines.addView(t);
        }
        if (online) lyricsLines.addView(ui.text("Lyrics from lrclib.net", 13, 0xFFC3D3CF), ui.wide(-2, 20));
    }
    private void followLyrics() {
        if (lyrics == null || !lyrics.timed || lyricsOf != shown) return;
        int i = lyrics.at(p.positionMs() + 150);
        if (i == lyricsAt) return;
        TextView old = (TextView) lyricsLines.getChildAt(lyricsAt), now = (TextView) lyricsLines.getChildAt(i);
        if (old != null) old.setTextColor(Ui.LIGHT);
        if (now != null) now.setTextColor(tint);
        if (old != null) old.animate().alpha(0.55f).setDuration(200).start();
        if (now != null) {
            now.animate().alpha(1).setDuration(200).start();
            lyricsView.smoothScrollTo(0, now.getTop() + now.getHeight() / 2 - lyricsView.getHeight() / 2);
        }
        lyricsAt = i;
    }

    private void playerMenu(View anchor) {
        Song s = p.song();
        if (s == null) return;
        PopupMenu m = new PopupMenu(a, anchor);
        add(m, "Equalizer", () -> HostPages.equalizer(this));
        add(m, "Sleep timer", () -> HostPages.sleep(this));
        add(m, "Now playing view", this::showStand);
        add(m, "Add to playlist", () -> choosePlaylist(s));
        add(m, "Go to album", () -> { openPlayer(false); openGroup(1, s); });
        add(m, "Go to artist", () -> { openPlayer(false); openGroup(2, s); });
        m.show();
    }
    void showStand() {
        close();
        HostPages.Stand made = stand = new HostPages.Stand(this);
        made.dialog.setOnDismissListener(x -> { if (stand == made) stand = null; });
        made.dialog.show();
    }
    private static void add(PopupMenu m, String name, Runnable r) { m.getMenu().add(name).setOnMenuItemClickListener(x -> { r.run(); return true; }); }

    // ---- Automatic sync ----

    private boolean touchingUp;
    private void startAutoSync(boolean music) {
        touchingUp = music;
        if (music && (!p.playing || p.testMode() != 0)) { Toast.makeText(a, "Play a song first", Toast.LENGTH_SHORT).show(); return; }
        if (!service.hostLink.connected()) { Toast.makeText(a, "Connect another phone first", Toast.LENGTH_SHORT).show(); return; }
        if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) microphone(true);
        else a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 2);
    }
    void microphone(boolean allowed) {
        if (allowed) { if (touchingUp) autoSync.touchUp(); else { service.requestFocus(); autoSync.start(); } }
        else Toast.makeText(a, "FlexStereo needs the microphone to hear the speakers", Toast.LENGTH_LONG).show();
        refresh();
    }

    private void showSong(Song s) {
        shown = s;
        adapter.notifyDataSetChanged();
        Ui.show(mini, s != null);
        covers.notifyDataSetChanged();
        if (s == null) { if (playerOpen) openPlayer(false); return; }
        Ui.put(title, s.title); Ui.put(artist, s.artist);
        Ui.put(miniTitle, s.title); Ui.put(miniArtist, s.artist);
        paintHeart();
        ArtView small = miniArt, big = art;
        Backdrop back = backdrop;
        Art.load(a, s, 160, b -> { if (shown == s) { small.setArt(b); setTint(b); } });
        Art.load(a, s, 900, b -> { if (shown == s) { bigCover = b; if (!sliding) big.setArt(b); back.setArt(b); } });
        if (lyricsOpen) loadLyrics();
        if (page == HOME) root.postDelayed(this::showHome, 400); // after it has joined the recently played songs
    }

    private void paintHeart() {
        boolean on = shown != null && saved.isFavourite(shown.id);
        heart.setImageResource(on ? R.drawable.ic_heart_on : R.drawable.ic_heart);
        heart.setColorFilter(on ? tint : Ui.LIGHT);
        heart.setContentDescription(on ? "Remove from favourites" : "Add to favourites");
    }

    void refresh() {
        if (ui == null) return;
        Song s = p.song();
        if (s != shown || (s == null && mini.getVisibility() == View.VISIBLE)) showSong(s);
        int test = p.testMode();
        boolean playing = p.playing && test == 0;
        Ui.playing(miniPlay, playing, 0);
        Ui.playing(playButton, playing, tint);
        wave.setPlaying(playing);
        if (s != null && !wave.dragging) {
            long dur = Math.max(1, s.durationMs), pos = Math.min(p.positionMs(), dur);
            if (test == 0) { wave.setProgress(pos / (float) dur); Ui.put(elapsed, Ui.time(pos)); }
            Ui.put(total, Ui.time(s.durationMs));
        }
        long left = p.sleepAt == 0 ? 0 : (p.sleepAt - System.nanoTime()) / 60_000_000_000L + 1;
        if (s != null) Ui.put(album, p.sleepAfterSong ? "Stops after this song" : left > 0 ? "Stops in " + left + (left == 1 ? " minute" : " minutes") : Names.album(s).isEmpty() ? "Now playing" : s.album);
        if (lyricsOpen) followLyrics();
        if (stand != null) stand.refresh();
        if (updateRow != null) {
            Ui.put(updateRow, "Version 1.0." + Updater.installed(a) + (Updater.message.isEmpty() ? "" : ". " + Updater.message));
            Ui.put(updateButton, Updater.available > 0 ? "Update to 1.0." + Updater.available : "Check for updates");
            updateButton.setEnabled(!Updater.busy);
        }
        if (page == HOME && Updater.available > 0 && !updateShown) showHome();
        boolean mixed = p.queue.shuffle();
        int rep = p.queue.repeat;
        paint(shuffle, mixed, "Shuffle " + (mixed ? "on" : "off"));
        String label = rep == PlayQueue.OFF ? "Repeat off" : rep == PlayQueue.ALL ? "Repeat all" : "Repeat one";
        if (!label.contentEquals(repeat.getContentDescription())) {
            repeat.setImageResource(rep == PlayQueue.ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        }
        paint(repeat, rep != PlayQueue.OFF, label);
        Status now = status();
        Ui.put(strip, now.title);
        Ui.put(stripDetail, now.detail);
        Ui.put(stripVolume, p.sameVolume ? Math.round(p.me.volume * 100) + "%" : "");
        if (homeState != null) {
            Ui.put(homeState, p.error.isEmpty() ? now.title : p.error);
            Ui.put(homeDetail, now.detail);
            Ui.paintDot(homeDot, now.good ? Ui.GREEN : Ui.ORANGE);
        }
        if (speakers) refreshSpeakers(test, now);
    }

    private static final class Status { boolean good, alone; String title, detail; }

    /** A name for the phone's speaker that tells it from the others. */
    private String label(Phone x) {
        if (x.speaker.isEmpty()) return x == p.me ? "This phone" : x.name;
        for (Phone o : p.phones()) if (o != x && o.speaker.equals(x.speaker)) return x.speaker + (x == p.me ? " (this phone)" : " (" + x.name + ")");
        return x.speaker;
    }
    private static String sideName(int channel) { return channel == Phone.LEFT ? "left" : channel == Phone.RIGHT ? "right" : "both sides"; }

    private Status status() {
        Status s = new Status();
        List<Phone> all = p.phones();
        s.alone = all.size() == 1;
        boolean speaker = !p.me.speaker.isEmpty();
        s.good = !s.alone && speaker;
        s.title = s.alone ? "Waiting for the second phone" : !speaker ? "No Bluetooth speaker yet" : all.size() == 2 ? "Both phones connected" : all.size() + " phones connected";
        for (Phone x : all) {
            if (!x.lost && !x.low()) continue;
            s.good = false;
            s.title = x.lost ? x.had + " disconnected" : x.name + "'s battery is low";
            s.detail = x.lost ? "Connect it to " + x.name + " again" : "About " + x.battery + "% left. Plug it in";
            return s;
        }
        StringJoiner j = new StringJoiner(", ");
        for (Phone x : all) j.add(label(x) + " " + sideName(x.channel));
        s.detail = s.alone ? "Open FlexStereo on it and tap Join" : !speaker ? "Connect one to this phone" : j.toString();
        return s;
    }

    private void paint(ImageButton b, boolean on, String label) {
        Integer color = on ? tint : Ui.LIGHT;
        if (label.contentEquals(b.getContentDescription()) && color.equals(b.getTag())) return;
        b.setContentDescription(label);
        b.setTag(color);
        b.setColorFilter(color);
    }
    /** Takes the player's colour from the cover, when it has one. */
    private void setTint(Bitmap cover) {
        int c = prefs.getBoolean("coverColours", true) ? Tint.of(cover) : 0;
        tint = c == 0 ? Ui.GLOW : c;
        wave.setTint(tint);
        lyricsButton.setColorFilter(lyricsOpen ? tint : Ui.LIGHT);
        TextView line = (TextView) (lyrics != null && lyrics.timed ? lyricsLines.getChildAt(lyricsAt) : null);
        if (line != null) line.setTextColor(tint);
        paintHeart();
        refresh();
    }
    void tintAgain() { Song s = shown; if (s != null) Art.load(a, s, 160, b -> { if (shown == s) setTint(b); }); }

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
        top.addView(ui.icon(R.drawable.ic_settings, "Settings", 48, v -> HostPages.settings(this)));
        top.addView(ui.icon(R.drawable.ic_power, "Exit", 48, v -> service.exit()));
        homeBody.addView(top);
        updateShown = Updater.available > 0;
        if (updateShown) homeBody.addView(ui.button("Update to 1.0." + Updater.available, v -> a.update()), ui.wide(-2, 10));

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
                    : "No songs found. Copy some music to this phone, then pull down to refresh.", 15, Ui.DIM), ui.wide(-2, 24));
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
            all.setOnClickListener(v -> { Group g = new Group(LOVED, "", "Your favourites", ""); g.songs.addAll(loved); page = LIBRARY; open = g; showRows(); list.setSelection(0); });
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
            a.runOnUiThread(() -> use(found));
        }).start();
    }

    void use(List<Song> found) {
        boolean first = !loaded, same = loaded && found.equals(library);
        if (before >= 0 && pull != null) {
            int more = found.size() - before;
            Toast.makeText(a, more > 0 ? more + (more == 1 ? " new song" : " new songs") : "Song list is up to date", Toast.LENGTH_SHORT).show();
            pull.done();
        }
        before = -1;
        library = found;
        loaded = true;
        if (first) { // carry on from last time
            List<Song> queue = byId(saved.queue());
            int at = 0;
            long id = saved.queueSong(), ms = 0;
            for (int i = 0; i < queue.size(); i++) if (queue.get(i).id == id) { at = i; ms = saved.queueMs(); break; }
            p.restore(queue, at, ms);
        }
        if (ui == null || same) return;
        reopen();
        showRows();
        refresh();
    }
    /** Gives the open album or playlist its new contents. */
    private void reopen() {
        if (open == null) return;
        Group was = open;
        open = null;
        if (was.kind == LOVED) { open = new Group(LOVED, "", was.name, ""); open.songs.addAll(byId(saved.favourites())); }
        else for (Group g : groups(was.kind)) if (g.key.equalsIgnoreCase(was.key)) open = g;
    }

    /** Looks for songs Android hasn't noticed yet, then reads the list again. */
    private void rescan() {
        if (a.checkSelfPermission(MainActivity.musicPermission()) != PackageManager.PERMISSION_GRANTED) {
            pull.done();
            a.requestPermissions(new String[]{MainActivity.musicPermission()}, 1);
            return;
        }
        before = library.size();
        String[] places = {path(android.os.Environment.DIRECTORY_DOWNLOADS), path(android.os.Environment.DIRECTORY_MUSIC)};
        android.media.MediaScannerConnection.scanFile(a, places, null, (f, u) -> { main.removeCallbacks(reload); main.postDelayed(reload, 700); });
        main.removeCallbacks(reload);
        main.postDelayed(reload, 3500); // in case the scan says nothing
    }
    private static String path(String kind) { return android.os.Environment.getExternalStoragePublicDirectory(kind).getPath(); }

    private void sortSongs(List<Song> l) {
        Comparator<Song> byTitle = (x, y) -> x.title.compareToIgnoreCase(y.title);
        Comparator<Song> by = sort == 1 ? (x, y) -> x.artist.compareToIgnoreCase(y.artist)
                : sort == 2 ? (x, y) -> Long.compare(y.added, x.added)
                : sort == 3 ? (x, y) -> Long.compare(y.durationMs, x.durationMs) : byTitle;
        l.sort(by.thenComparing(byTitle));
    }

    private static boolean has(String s, String q) { return s.toLowerCase(Locale.ROOT).contains(q); }

    private List<Group> groups(int kind) {
        if (kind == SMART) return smart();
        if (kind == PLAYLIST) {
            List<Group> out = new ArrayList<>();
            for (Map.Entry<String, List<Long>> e : saved.playlists().entrySet()) {
                Group g = new Group(PLAYLIST, e.getKey(), e.getKey(), "");
                g.songs.addAll(byId(e.getValue()));
                out.add(g);
            }
            return out;
        }
        Map<String, Group> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Song s : library) {
            String key = kind == 1 ? s.album : kind == 2 ? s.artist : s.folder;
            String name = kind == 3 ? key.substring(key.lastIndexOf('/') + 1) : key;
            m.computeIfAbsent(key, k -> new Group(kind, k, name, kind == 1 ? s.artist : kind == 3 ? k : "")).songs.add(s);
        }
        List<Group> out = new ArrayList<>(m.values());
        for (Group g : out) sortSongs(g.songs);
        return out;
    }

    /** Playlists that fill themselves. */
    private List<Group> smart() {
        Map<Long, Integer> count = new HashMap<>();
        Map<Long, Long> last = new HashMap<>();
        for (Song s : library) { count.put(s.id, saved.plays(s.id)); last.put(s.id, saved.lastHeard(s.id)); }
        Group most = new Group(SMART, "most", "Most played", ""), newest = new Group(SMART, "new", "Recently added", ""), old = new Group(SMART, "old", "Not played lately", "");
        List<Song> l = new ArrayList<>(library);
        l.sort((x, y) -> Integer.compare(count.get(y.id), count.get(x.id)));
        for (Song s : l) if (count.get(s.id) > 0 && most.songs.size() < 50) most.songs.add(s);
        l = new ArrayList<>(library);
        l.sort((x, y) -> Long.compare(y.added, x.added));
        newest.songs.addAll(l.subList(0, Math.min(50, l.size())));
        long month = System.currentTimeMillis() - 30 * 86_400_000L;
        l.sort((x, y) -> { int c = Long.compare(last.get(x.id), last.get(y.id)); return c != 0 ? c : Long.compare(x.added, y.added); });
        for (Song s : l) if (last.get(s.id) < month && s.added * 1000 < month && old.songs.size() < 100) old.songs.add(s);
        return Arrays.asList(most, newest, old);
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
        else { rows.addAll(groups(tab)); if (tab == PLAYLIST) { rows.addAll(0, smart()); rows.add(0, NEW_PLAYLIST); } }
        showHead();
        boolean albums = page == LIBRARY && open == null && tab == 1;
        Ui.show(home, page == HOME);
        Ui.show(libraryTop, page == LIBRARY && open == null);
        Ui.show(searchBar, searching);
        Ui.show(tabs, page == LIBRARY && open == null);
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
            ui.paintChip(t, i == tab);
        }
        Ui.put(empty, history ? "Type to search. Your recent searches will show here." : searching ? "Nothing found for \"" + query + "\"."
                : !loaded ? "No access to your music yet. Allow \"Music and audio\" for FlexStereo in Android settings."
                : open != null && open.kind == SMART ? "Nothing here yet. This list fills itself as you listen."
                : open != null ? "This playlist is empty. Tap the three dots beside a song to add it." : "No songs found. Copy some music to this phone, then pull down to refresh.");
        Ui.show(empty, page != HOME && rows.isEmpty());
        tabs.post(() -> { View t = tabBar.getChildAt(tab); if (t != null) tabs.smoothScrollTo(t.getLeft() - ui.dp(60), 0); });
        adapter.notifyDataSetChanged();
        covers.notifyDataSetChanged();
        showHome();
    }

    private void tapRow(int i) {
        Object o = rows.get(i);
        if (o == NEW_PLAYLIST) { newPlaylist(null); return; }
        if (o instanceof String) { searchBox.setText((String) o); searchBox.setSelection(searchBox.length()); return; }
        if (o instanceof Group) { open = (Group) o; showRows(); list.setSelection(0); return; }
        if (page == SEARCH) { remember(); keyboard(false); }
        List<Song> songs = new ArrayList<>();
        for (Object r : rows) songs.add((Song) r);
        play(songs, i);
    }

    boolean back() {
        if (playerOpen && lyricsOpen) { showLyrics(false); return true; }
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
        add(m, "Play next", () -> queue(s, true));
        add(m, "Add to queue", () -> queue(s, false));
        add(m, "Add to playlist", () -> choosePlaylist(s));
        if (open != null && open.kind == PLAYLIST) {
            String name = open.key;
            add(m, "Remove from this playlist", () -> {
                Map<String, List<Long>> all = saved.playlists();
                if (all.containsKey(name)) all.get(name).remove((Long) s.id);
                saved.savePlaylists(all);
                reopen();
                showRows();
            });
        }
        add(m, "Go to album", () -> openGroup(1, s));
        add(m, "Go to artist", () -> openGroup(2, s));
        add(m, saved.isFavourite(s.id) ? "Remove from favourites" : "Add to favourites", () -> { saved.toggleFavourite(s.id); paintHeart(); showHome(); });
        m.show();
    }
    private void queue(Song s, boolean next) {
        p.add(s, next);
        service.saveQueue();
        Toast.makeText(a, next ? "Plays next" : "Added to queue", Toast.LENGTH_SHORT).show();
        refresh();
    }

    // ---- Playlists ----

    /** Asks for a short text. */
    void ask(String question, String now, java.util.function.Consumer<String> answer) {
        EditText t = new EditText(a);
        t.setSingleLine();
        t.setText(now);
        t.setSelection(now.length());
        t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        FrameLayout f = new FrameLayout(a);
        f.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0);
        f.addView(t);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(question).setView(f).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (x, w) -> { String s = t.getText().toString().trim(); if (!s.isEmpty()) answer.accept(s); }).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        ui.style(d);
        t.requestFocus();
    }
    /** @param first a song to put in it, or null */
    private void newPlaylist(Song first) {
        ask("Name the playlist", "", name -> {
            Map<String, List<Long>> all = saved.playlists();
            if (all.containsKey(name)) { Toast.makeText(a, "You already have a playlist with that name", Toast.LENGTH_SHORT).show(); return; }
            List<Long> ids = new ArrayList<>();
            if (first != null) ids.add(first.id);
            all.put(name, ids);
            saved.savePlaylists(all);
            if (first != null) Toast.makeText(a, "Added to " + name, Toast.LENGTH_SHORT).show();
            showRows();
        });
    }
    private void choosePlaylist(Song s) {
        LinearLayout c = ui.column();
        TextView make = ui.item("New playlist", v -> { close(); newPlaylist(s); });
        make.setTextColor(Ui.ACCENT);
        c.addView(make);
        Map<String, List<Long>> all = saved.playlists();
        for (String name : all.keySet()) c.addView(ui.item(name, v -> {
            List<Long> ids = all.get(name);
            boolean had = ids.contains(s.id);
            if (!had) { ids.add(s.id); saved.savePlaylists(all); }
            close();
            Toast.makeText(a, had ? "Already in " + name : "Added to " + name, Toast.LENGTH_SHORT).show();
            reopen();
            showRows();
        }));
        ScrollView v = new ScrollView(a);
        v.addView(c);
        sheet("Add to playlist", v, false);
    }
    private void playlistMenu(View anchor) {
        if (open == null || open.kind != PLAYLIST) return;
        String name = open.key;
        PopupMenu m = new PopupMenu(a, anchor);
        add(m, "Rename", () -> ask("Rename the playlist", name, to -> {
            Map<String, List<Long>> all = saved.playlists(), renamed = new LinkedHashMap<>();
            if (to.equals(name)) return;
            if (all.containsKey(to)) { Toast.makeText(a, "You already have a playlist with that name", Toast.LENGTH_SHORT).show(); return; }
            for (Map.Entry<String, List<Long>> e : all.entrySet()) renamed.put(e.getKey().equals(name) ? to : e.getKey(), e.getValue());
            saved.savePlaylists(renamed);
            for (Group g : groups(PLAYLIST)) if (g.key.equals(to)) open = g;
            showRows();
        }));
        add(m, "Delete playlist", () -> ui.style(new AlertDialog.Builder(a).setTitle("Delete \"" + name + "\"?").setMessage("The songs stay on your phone.")
                .setNegativeButton("Keep", null).setPositiveButton("Delete", (d, w) -> {
                    Map<String, List<Long>> all = saved.playlists();
                    all.remove(name);
                    saved.savePlaylists(all);
                    open = null;
                    showRows();
                }).show()));
        m.show();
    }

    // ---- Top of an open album, artist, folder or playlist ----

    private View buildHead() {
        headArt = new ArtView(a, ui.dp(26));
        headTitle = ui.heading("", 28);
        headTitle.setGravity(Gravity.CENTER);
        headDetail = ui.text("", 15, Ui.DIM);
        headDetail.setGravity(Gravity.CENTER);
        Button play = ui.button("Play", v -> { if (open != null) play(open.songs, 0); });
        play.setTextColor(Ui.ON_ACCENT);
        play.setBackground(new InsetDrawable(ui.round(Ui.ACCENT, 18), ui.dp(3)));
        Button mix = ui.button("Shuffle", v -> { if (open != null) playMixed(open.songs); });
        headInside = ui.column();
        headInside.setGravity(Gravity.CENTER_HORIZONTAL);
        headInside.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(10));
        headInside.addView(headArt, new LinearLayout.LayoutParams(ui.dp(210), ui.dp(210)));
        headInside.addView(headTitle, ui.wide(-2, 12));
        headInside.addView(headDetail, ui.wide(-2, 0));
        headInside.addView(ui.row(play, mix), ui.wide(-2, 10));
        FrameLayout f = new FrameLayout(a);
        f.addView(headInside);
        listHead = f;
        return f;
    }
    private void showHead() {
        boolean on = page == LIBRARY && open != null;
        Ui.show(headInside, on);
        groupMore.setVisibility(on && open.kind == PLAYLIST ? View.VISIBLE : View.INVISIBLE);
        if (!on) return;
        Group g = open;
        int n = g.songs.size();
        long ms = 0;
        for (Song s : g.songs) ms += s.durationMs;
        Ui.put(headTitle, g.name);
        Ui.put(headDetail, (g.kind == 1 ? g.detail + "\n" : "") + n + (n == 1 ? " song, " : " songs, ") + Math.max(n == 0 ? 0 : 1, ms / 60000) + " min");
        headArt.setArt(null);
        if (n > 0) Art.load(a, g.songs.get(0), 900, b -> { if (open == g) headArt.setArt(b); });
        shrinkHead(list.getFirstVisiblePosition());
    }
    private void shrinkHead(int first) {
        if (open == null || listHead == null) return;
        float gone = first > 0 ? 1 : Math.max(0, Math.min(1, -listHead.getTop() / (float) ui.dp(210)));
        headArt.setScaleX(1 - gone * 0.45f); headArt.setScaleY(1 - gone * 0.45f);
        headArt.setTranslationY(gone * ui.dp(70));
        headArt.setAlpha(1 - gone);
        groupTitle.setAlpha(Math.max(0, gone * 3 - 2));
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
        boolean song = row instanceof Song, current = false;
        Ui.show(h.more, song); Ui.show(h.time, song);
        Ui.show(h.art, !(row instanceof String)); Ui.show(h.b, !(row instanceof String));
        Song pic = null;
        if (song) {
            Song s = pic = (Song) row;
            h.a.setText(s.title); h.b.setText(s.artist); h.time.setText(Ui.time(s.durationMs));
            current = shown != null && s.id == shown.id;
            h.a.setTextColor(current ? Ui.ACCENT : Ui.WHITE);
        } else if (row instanceof Group) {
            Group g = (Group) row;
            pic = g.songs.isEmpty() ? null : g.songs.get(0);
            h.a.setText(g.name);
            h.b.setText(g.songs.size() + (g.songs.size() == 1 ? " song" : " songs") + (g.detail.isEmpty() ? "" : ", " + g.detail));
            h.a.setTextColor(Ui.WHITE);
        } else if (row == NEW_PLAYLIST) { h.a.setText("New playlist"); h.b.setText("Make a list of your own"); h.a.setTextColor(Ui.ACCENT); }
        else { h.a.setText((String) row); h.a.setTextColor(Ui.WHITE); }
        standOut(h.a, current);
        h.art.setArt(null);
        if (pic != null) Art.load(a, pic, 160, b -> { if (h.row == row) h.art.setArt(b); });
        return v;
    }

    /** The song being played has a larger, bolder title. */
    private void standOut(TextView t, boolean current) {
        t.setTextSize(current ? 20 : 16);
        t.setTypeface(current ? ui.semibold : ui.regular);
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

    Dialog sheet(String heading, View content, boolean tall) {
        close();
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(16), ui.dp(8), ui.dp(8), ui.dp(16));
        GradientDrawable g = ui.round(Ui.PANEL, 0);
        float r = ui.dp(20);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        c.setBackground(g);
        Dialog d = new Dialog(a, Ui.day ? android.R.style.Theme_Material_Light_Dialog : android.R.style.Theme_Material_Dialog);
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
        int[] dragging = {-1};
        BaseAdapter q = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) {
                Song s = items.get(i);
                boolean current = i == p.queue.index();
                LinearLayout words = ui.column();
                TextView name = ui.oneLine(s.title, 16, current ? Ui.ACCENT : Ui.WHITE);
                standOut(name, current);
                words.addView(name);
                words.addView(ui.oneLine(s.artist, 13, Ui.DIM));
                LinearLayout row = ui.line();
                row.setMinimumHeight(ui.dp(56));
                if (i == dragging[0]) row.setBackground(ui.round(Ui.BUTTON, 14));
                ImageView grip = ui.image(R.drawable.ic_drag, 24, Ui.DIM);
                ((LinearLayout.LayoutParams) grip.getLayoutParams()).setMargins(ui.dp(8), 0, ui.dp(12), 0);
                grip.setContentDescription("Drag to move");
                row.addView(grip);
                row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                if (!current) {
                    ImageButton x = ui.icon(R.drawable.ic_close, "Remove from queue", 48, v -> {
                        synchronized (p) { p.queue.remove(i); items.clear(); items.addAll(p.queue.items()); }
                        service.saveQueue();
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
        l.setOnTouchListener((v, e) -> {
            int at = l.pointToPosition(l.getWidth() / 2, (int) e.getY());
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (e.getX() > ui.dp(48) || at < 0) return false;
                    dragging[0] = at;
                    Ui.tick(l);
                    q.notifyDataSetChanged();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging[0] < 0) return false;
                    if (e.getY() < ui.dp(50)) l.scrollListBy(-ui.dp(10));
                    else if (e.getY() > l.getHeight() - ui.dp(50)) l.scrollListBy(ui.dp(10));
                    if (at < 0 || at == dragging[0]) return true;
                    synchronized (p) { p.queue.move(dragging[0], at); items.clear(); items.addAll(p.queue.items()); }
                    dragging[0] = at;
                    q.notifyDataSetChanged();
                    return true;
                default:
                    if (dragging[0] < 0) return false;
                    dragging[0] = -1;
                    q.notifyDataSetChanged();
                    service.saveQueue();
                    return true;
            }
        });
        sheet("Play queue", l, true);
        l.setSelection(Math.max(0, p.queue.index() - 1));
    }

    void showSpeakers() {
        Page made = page("Speakers");
        LinearLayout c = made.body;
        ScrollView scroll = made.scroll;
        SpeakerView.Level level = () -> service.out.renderer.level;
        stateDot = ui.dot(Ui.ORANGE);
        stateText = ui.text("", 15, Ui.DIM);
        stateText.setPadding(0, 0, 0, 0);
        LinearLayout state = ui.line(stateDot);
        state.addView(stateText, new LinearLayout.LayoutParams(0, -2, 1));
        state.setPadding(ui.dp(4), ui.dp(2), 0, 0);
        c.addView(state);
        codeFor = "";
        code = new ImageView(a);
        code.setContentDescription("Code for the other phone to scan");
        code.setBackground(ui.round(0xFFFFFFFF, 14));
        code.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        codeCard = ui.line();
        codeCard.setBackground(ui.round(Ui.PANEL, 24));
        codeCard.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        codeCard.addView(code, new LinearLayout.LayoutParams(ui.dp(132), ui.dp(132)));
        TextView how = ui.text("On the other phone, tap Join, then \"Scan the host's code instead\", and point it here.", 15, Ui.WHITE);
        how.setPadding(ui.dp(14), 0, 0, 0);
        codeCard.addView(how, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(codeCard, ui.wide(-2, 14));

        addPhone = ui.bold(ui.text("", 15, Ui.ACCENT));
        addPhone.setMinHeight(ui.dp(48));
        addPhone.setGravity(Gravity.CENTER_VERTICAL);
        addPhone.setOnClickListener(v -> { showCode = !showCode; refresh(); });
        c.addView(addPhone);
        picturesBox = ui.column();
        c.addView(picturesBox, ui.wide(-2, 12));
        volumeBox = ui.column();
        volumeBox.setBackground(ui.round(Ui.PANEL, 26));
        volumeBox.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(4));
        c.addView(volumeBox, ui.wide(-2, 20));

        Switch separate = ui.toggle("Set each speaker separately", !p.sameVolume);
        separate.setOnCheckedChangeListener((v, on) -> { service.setSameVolume(!on); shownPhones = ""; refresh(); });
        c.addView(separate, ui.wide(56, 10));

        autoText = ui.text("", 15, Ui.DIM);
        autoButton = ui.button("Sync automatically", v -> startAutoSync(false));
        touchButton = ui.button("Touch up while music plays", v -> startAutoSync(true));
        autoButton.setTextColor(Ui.ON_ACCENT);
        autoButton.setBackground(ui.round(Ui.ACCENT, 18));
        LinearLayout auto = ui.column();
        auto.setBackground(ui.round(Ui.PANEL, 20));
        auto.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(14));
        autoBlob = new Blob(a, Ui.ACCENT, Ui.RAISED);
        LinearLayout.LayoutParams round = new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46));
        round.setMarginEnd(ui.dp(10));
        LinearLayout says = ui.line();
        says.addView(autoBlob, round);
        says.addView(autoText, new LinearLayout.LayoutParams(0, -2, 1));
        autoBar = new Wavy(a, Ui.ACCENT, Ui.BUTTON, 0.07f);
        autoLevels = ui.column();
        levelsOf = null;
        auto.addView(says); auto.addView(autoBar, ui.wide(24, 8)); auto.addView(autoLevels, ui.wide(-2, 4)); auto.addView(autoButton, ui.wide(54, 10)); auto.addView(touchButton, ui.wide(54, 8));
        c.addView(auto, ui.wide(-2, 10));
        Switch match = ui.toggle("Match the speakers' loudness", p.matchLoudness);
        match.setOnCheckedChangeListener((v, on) -> { p.matchLoudness = on; service.saveSettings(); });
        c.addView(match, ui.wide(56, 10));

        LinearLayout tune = ui.column();
        tune.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(14));
        sides = ui.button("Left/right check", v -> test(HostPlayer.SIDES));
        clicks = ui.button("Sync clicks", v -> test(HostPlayer.CLICKS));
        tune.addView(ui.text("Play the sync clicks, then move a slider until the clicks become one.", 14, Ui.DIM));
        tune.addView(ui.row(sides, clicks), ui.wide(-2, 8));
        delayBox = ui.column();
        tune.addView(delayBox, ui.wide(-2, 8));
        detail = ui.text("", 13, Ui.DIM);
        tune.addView(detail, ui.wide(-2, 8));
        tune.setVisibility(View.GONE);
        ImageView arrow = ui.image(R.drawable.ic_chevron, 20, Ui.DIM);
        LinearLayout words = ui.column();
        TextView t1 = ui.text("Fine-tune the sync", 16, Ui.WHITE), t2 = ui.text("Set it by ear instead", 13, Ui.DIM);
        t1.setPadding(0, 0, 0, 0); t2.setPadding(0, 0, 0, 0);
        words.addView(t1); words.addView(t2);
        LinearLayout head = ui.line();
        head.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        head.setMinimumHeight(ui.dp(68));
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(arrow);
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
        leave.setOnClickListener(v -> { close(); a.disconnect(); });
        TextView quit = ui.bold(ui.text("Exit app", 16, Ui.RED));
        quit.setGravity(Gravity.CENTER);
        quit.setMinHeight(ui.dp(48));
        quit.setOnClickListener(v -> { close(); service.exit(); });
        c.addView(ui.row(leave, quit), ui.wide(-2, 14));

        speakers = true;
        shownPhones = "";
        showCode = false;
        refresh();
        made.dialog.show();
    }

    /** A full-screen page with a back button. */
    static final class Page { Dialog dialog; LinearLayout body; ScrollView scroll; }
    Page page(String name) {
        close();
        Page made = new Page();
        Dialog d = made.dialog = new Dialog(a, Ui.base());
        LinearLayout c = made.body = ui.column();
        c.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), ui.dp(24));
        ImageButton back = ui.icon(R.drawable.ic_back, "Back", 48, v -> d.dismiss());
        LinearLayout.LayoutParams edge = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        edge.setMarginStart(-ui.dp(10));
        c.addView(back, edge);
        c.addView(ui.heading(name, 32));
        ScrollView scroll = made.scroll = new ScrollView(a);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        scroll.addView(c);
        d.setContentView(scroll);
        Window w = d.getWindow();
        w.setStatusBarColor(Ui.BG);
        Ui.bars(w, scroll, 0, false);
        d.setOnDismissListener(x -> { if (sheet == d) { sheet = null; speakers = false; updateRow = null; } });
        sheet = d;
        return made;
    }

    /** Draws the pictures, volumes and delays again after a phone joins, leaves or changes side. */
    private void buildPhones() {
        picturesBox.removeAllViews();
        volumeBox.removeAllViews();
        delayBox.removeAllViews();
        sliders.clear();
        List<Phone> all = p.phones(), shownAs = new ArrayList<>(all);
        int[] order = {0, 2, 1}; // left, right, and both sides in between
        shownAs.sort(Comparator.comparingInt(x -> order[x.channel]));
        int n = shownAs.size(), w = n <= 2 ? 120 : n == 3 ? 92 : 72;
        boolean pair = n == 2 && all.get(0).channel != all.get(1).channel;
        LinearLayout row = ui.line();
        row.setGravity(Gravity.TOP);
        SpeakerView.Level level = () -> service.out.renderer.level;
        for (int i = 0; i < n; i++) {
            Phone x = shownAs.get(i);
            if (i == 1 && pair) {
                LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
                mid.topMargin = ui.dp(56);
                ImageButton b = ui.icon(R.drawable.ic_swap, "Swap left and right", 48, v -> swap());
                b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(Ui.RIPPLE), ui.round(Ui.BUTTON, 24), null));
                row.addView(b, mid);
            }
            String side = x.channel == Phone.LEFT ? "Left" : x.channel == Phone.RIGHT ? "Right" : "Both sides";
            View t = tile(new SpeakerView(a, Ui.side(x.channel), level), w, side, label(x));
            t.setContentDescription(label(x) + ", " + side + ". Tap to change its side.");
            t.setOnClickListener(v -> chooseSide(v, x));
            ui.press(t);
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (n == 1) {
            boolean right = p.me.channel != Phone.RIGHT;
            View t = tile(new SpeakerView(a, Ui.side(right ? Phone.RIGHT : Phone.LEFT), null), w, right ? "Right" : "Left", "Not connected");
            t.setAlpha(0.45f);
            row.addView(t, right ? 1 : 0, new LinearLayout.LayoutParams(0, -2, 1));
        }
        picturesBox.addView(row);
        TextView tip = ui.text(n == 1 ? "" : "Tap a speaker to change its side.", 13, Ui.DIM);
        tip.setGravity(Gravity.CENTER);
        if (n > 1) picturesBox.addView(tip, ui.wide(-2, 8));
        if (n > 2) picturesBox.addView(ui.button("Swap left and right", v -> swap()), ui.wide(-2, 4));

        for (Phone x : p.sameVolume ? Collections.singletonList(p.me) : all) {
            TextView name = ui.bold(ui.oneLine(p.sameVolume ? n > 2 ? "Volume on all" : "Volume on both" : label(x), 17, Ui.WHITE)), value = ui.heading("", 26);
            SeekBar bar = ui.slider(100, 0, v -> { service.changeVolume(x, v / 100f); refresh(); }, name.getText() + " volume");
            volumeBox.addView(ends(name, value));
            volumeBox.addView(bar);
            sliders.add(() -> { int v = Math.round(x.volume * 100); Ui.put(value, v + "%"); if (!bar.isPressed()) bar.setProgress(v); });
        }
        for (Phone x : all) {
            if (x == p.me) continue;
            TextView text = ui.bold(ui.text("", 15, Ui.WHITE));
            SeekBar bar = ui.slider(1000, 500, v -> setOffset(x, v - 500), label(x) + " delay");
            delayBox.addView(text, ui.wide(-2, 6));
            delayBox.addView(bar);
            delayBox.addView(ui.row(ui.button("−0.5 ms", v -> setOffset(x, x.offset - 0.5)), ui.button("Reset", v -> setOffset(x, 0)), ui.button("+0.5 ms", v -> setOffset(x, x.offset + 0.5))));
            sliders.add(() -> {
                double ms = x.offset;
                Ui.put(text, label(x) + (Math.abs(ms) < 0.05 ? ": same time as this phone" : String.format(Locale.US, ": %.1f ms %s than this phone", Math.abs(ms), ms > 0 ? "later" : "earlier")));
                if (!bar.isPressed()) bar.setProgress((int) Math.round(ms) + 500);
            });
        }
        if (n == 1) delayBox.addView(ui.text("Connect another phone to set its delay.", 14, Ui.DIM));
    }
    private View tile(View picture, int width, String name, String who) {
        LinearLayout c = ui.column();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(picture, new LinearLayout.LayoutParams(ui.dp(width), ui.dp(width * 1.387f)));
        TextView t = ui.bold(ui.text(name, width < 90 ? 15 : 18, Ui.WHITE)), w = ui.text(who, width < 90 ? 13 : 14, Ui.DIM);
        t.setGravity(Gravity.CENTER); w.setGravity(Gravity.CENTER);
        w.setPadding(ui.dp(2), 0, ui.dp(2), 0);
        c.addView(t, ui.wide(-2, 6)); c.addView(w);
        return c;
    }
    private void swap() {
        Ui.tick(root);
        for (Phone x : p.phones()) if (x.channel != Phone.BOTH) service.setSide(x, 1 - x.channel);
        refresh();
    }
    private void chooseSide(View anchor, Phone x) {
        PopupMenu m = new PopupMenu(a, anchor);
        String[] names = {"Left", "Right", "Both sides"};
        for (int i = 0; i < 3; i++) { int side = i; add(m, names[i], () -> { service.setSide(x, side); refresh(); }); }
        m.show();
    }
    private void setOffset(Phone x, double ms) { x.offset = Math.max(-500, Math.min(500, ms)); service.saveTuning(); refresh(); }
    private View ends(TextView left, TextView right) {
        LinearLayout l = ui.line();
        l.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(right);
        return l;
    }

    private void refreshSpeakers(int test, Status now) {
        List<String> ips = HostLink.addresses();
        List<Phone> all = p.phones();
        StringBuilder is = new StringBuilder().append(p.sameVolume);
        for (Phone x : all) is.append('|').append(x.id).append(x.channel).append(x.speaker);
        if (!is.toString().equals(shownPhones)) { shownPhones = is.toString(); buildPhones(); }
        for (Runnable r : sliders) r.run();
        Ui.paintDot(stateDot, now.good ? Ui.GREEN : Ui.ORANGE);
        Ui.put(stateText, now.alone ? now.title + ". " + now.detail + ". This phone's address: " + (ips.isEmpty() ? "no Wi-Fi or hotspot" : String.join(" or ", ips))
                : now.good ? now.title : now.title + ". " + now.detail);
        Ui.show(addPhone, !now.alone && all.size() < Phone.MAX);
        Ui.put(addPhone, showCode ? "Hide the code" : "Add another phone (" + all.size() + " of " + Phone.MAX + ")");
        boolean code = (now.alone || showCode && all.size() < Phone.MAX) && !ips.isEmpty();
        Ui.show(codeCard, code);
        if (code && !codeFor.equals(ips.toString())) { codeFor = ips.toString(); this.code.setImageBitmap(HostPages.code(ips)); }
        boolean fresh = false, saved = true;
        for (Phone x : all) if (x != p.me) { fresh |= !x.synced; saved &= x.remembered || x.synced; }
        Ui.put(autoText, !autoSync.status.isEmpty() && (autoSync.busy || !fresh || autoSync.failed) ? autoSync.status
                : (now.alone ? "" : saved ? "Using the sync saved for these speakers. " : "These speakers aren't synced yet. ") + "Put this phone where you sit and listen, then tap the button.");
        Ui.show(autoBlob, autoSync.busy);
        Ui.show(autoBar, autoSync.busy);
        showLevels();
        if (autoSync.busy) autoBar.set(autoSync.progress);
        Ui.put(autoButton, autoSync.busy ? "Listening…" : "Sync automatically");
        autoButton.setEnabled(!autoSync.busy);
        Ui.show(touchButton, !autoSync.busy && saved && autoSync.canTouchUp());
        autoButton.setAlpha(autoSync.busy ? 0.5f : 1);
        Ui.put(detail, MainActivity.sync(service));
        Ui.put(clicks, test == HostPlayer.CLICKS ? "Stop clicks" : "Sync clicks");
        Ui.put(sides, test == HostPlayer.SIDES ? "Stop check" : "Left/right check");
    }

    /** A bar for each speaker, showing how clearly the microphone hears it. */
    private void showLevels() {
        List<Phone> of = autoSync.speakers;
        boolean on = (autoSync.busy || autoSync.failed) && of.size() > 1;
        Ui.show(autoLevels, on);
        if (!on) return;
        if (of != levelsOf) {
            levelsOf = of;
            autoLevels.removeAllViews();
            for (Phone x : of) {
                ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.day ? Ui.ACCENT : Ui.side(x.channel)));
                bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.DIM));
                bar.setContentDescription("How clearly " + label(x) + " is heard");
                LinearLayout row = ui.line();
                row.addView(ui.oneLine(label(x), 14, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(bar, new LinearLayout.LayoutParams(0, ui.dp(24), 1));
                autoLevels.addView(row, ui.wide(-2, 2));
            }
        }
        double[] clear = autoSync.clear;
        for (int i = 0; i < of.size() && i < clear.length; i++)
            ((ProgressBar) ((LinearLayout) autoLevels.getChildAt(i)).getChildAt(1)).setProgress((int) Math.max(0, Math.min(100, (clear[i] - 8) * 3)), true); // full at about 40 dB
    }

    private void test(int kind) {
        if (p.testMode() == kind) p.pause();
        else { service.requestFocus(); p.playTest(kind); }
        refresh();
    }
}
