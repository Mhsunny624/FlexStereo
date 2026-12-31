package com.flexstereo.app;

import android.animation.*;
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
    private boolean searching;
    private String query = "";
    private final List<Object> rows = new ArrayList<>();
    private final Rows adapter = new Rows();
    // Views
    private FrameLayout root;
    private View player, behind;
    private boolean playerOpen;
    private LinearLayout tabBar, groupBar, header, searchBar, mini;
    private TextView groupTitle, empty, connection, miniTitle, miniArtist, title, artist, album, elapsed, total, leftChip, rightChip;
    private ListView list;
    private EditText searchBox;
    private ArtView miniArt, art;
    private ImageButton miniPlay, playButton, shuffle, repeat;
    private WaveView wave;
    private GradientDrawable backdrop;
    private int tint = 0xFF24403D;
    private Song shown;
    // Speaker sheet
    private Dialog sheet;
    private Button swap, clicks, sides;
    private TextView hostVolumeText, peerVolumeText, delayText, detail;
    private SeekBar hostVolume, peerVolume, delayBar;
    private boolean speakers;

    HostScreen(Activity a, StereoService s) {
        this.a = a; service = s; p = s.player;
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
        root = new FrameLayout(a);
        root.setBackgroundColor(Ui.BG);
        behind = buildLibrary();
        root.addView(behind);
        behind.setVisibility(playerOpen ? View.INVISIBLE : View.VISIBLE);
        player = buildPlayer();
        root.addView(player);
        player.setVisibility(playerOpen ? View.VISIBLE : View.GONE);
        a.setContentView(root);
        shown = null;
        showRows();
        refresh();
    }

    private View buildLibrary() {
        LinearLayout c = ui.column();
        TextView name = ui.oneLine("FlexStereo", 22, Ui.WHITE);
        header = ui.line();
        header.setPadding(ui.dp(16), ui.dp(4), ui.dp(4), 0);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(ui.icon(R.drawable.ic_search, "Search", 48, v -> setSearching(true)));
        header.addView(ui.icon(R.drawable.ic_sort, "Sort", 48, this::chooseSort));
        header.addView(ui.icon(R.drawable.ic_note, "Speakers", 48, v -> showSpeakers()));
        c.addView(header);

        searchBox = new EditText(a);
        searchBox.setHint("Songs, artists, albums");
        searchBox.setSingleLine();
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT);
        searchBox.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchBox.setText(query);
        searchBox.setOnEditorActionListener((v, id, e) -> { remember(); keyboard(false); return true; });
        searchBox.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int i, int n, int m) { }
            public void onTextChanged(CharSequence s, int i, int n, int m) { }
            public void afterTextChanged(Editable s) { query = s.toString().trim(); if (searching) showRows(); }
        });
        searchBar = ui.line(ui.icon(R.drawable.ic_back, "Close search", 48, v -> setSearching(false)));
        searchBar.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1));
        searchBar.addView(ui.icon(R.drawable.ic_close, "Clear search", 48, v -> searchBox.setText("")));
        c.addView(searchBar);

        connection = ui.text("", 13, Ui.ACCENT);
        connection.setPadding(ui.dp(20), ui.dp(2), ui.dp(16), ui.dp(6));
        connection.setOnClickListener(v -> showSpeakers());
        c.addView(connection);

        tabBar = ui.line();
        for (int i = 0; i < TABS.length; i++) {
            int n = i;
            TextView t = ui.text(TABS[i], 15, Ui.DIM);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(ui.dp(48));
            t.setOnClickListener(v -> { tab = n; prefs.edit().putInt("tab", n).apply(); showRows(); list.setSelection(0); });
            tabBar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        c.addView(tabBar);

        groupTitle = ui.oneLine("", 18, Ui.WHITE);
        groupBar = ui.line(ui.icon(R.drawable.ic_back, "Back", 48, v -> back()));
        groupBar.addView(groupTitle, new LinearLayout.LayoutParams(0, -2, 1));
        groupBar.addView(ui.icon(R.drawable.ic_shuffle, "Shuffle these songs", 48, v -> {
            if (open == null) return;
            setShuffle(true);
            play(open.songs, new Random().nextInt(open.songs.size()));
        }));
        groupBar.addView(ui.icon(R.drawable.ic_play, "Play these songs", 48, v -> { if (open != null) play(open.songs, 0); }));
        c.addView(groupBar);

        list = new ListView(a);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((l, v, i, id) -> tapRow(i));
        empty = ui.text("", 15, Ui.DIM);
        empty.setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24));
        FrameLayout body = new FrameLayout(a);
        body.addView(empty);
        body.addView(list);
        c.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        miniArt = new ArtView(a, ui.dp(8));
        miniTitle = ui.oneLine("", 15, Ui.WHITE);
        miniArtist = ui.oneLine("", 13, Ui.DIM);
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(8), 0, 0, 0);
        words.addView(miniTitle); words.addView(miniArtist);
        miniPlay = ui.icon(R.drawable.ic_play, "Play", 56, v -> toggle());
        mini = ui.line();
        mini.setBackgroundColor(Ui.PANEL);
        mini.setPadding(ui.dp(8), ui.dp(6), ui.dp(4), ui.dp(6));
        mini.addView(miniArt, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        mini.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        mini.addView(miniPlay);
        mini.addView(ui.icon(R.drawable.ic_next, "Next", 48, v -> { service.requestFocus(); p.next(); }));
        mini.setContentDescription("Open player");
        mini.setOnClickListener(v -> openPlayer(true));
        c.addView(mini);
        return c;
    }

    private View buildPlayer() {
        boolean wide = a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        backdrop = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{tint, Ui.BG});

        LinearLayout top = ui.line(ui.icon(R.drawable.ic_down, "Close player", 48, v -> openPlayer(false)));
        album = ui.oneLine("", 14, Ui.DIM);
        album.setGravity(Gravity.CENTER);
        top.addView(album, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(ui.icon(R.drawable.ic_queue, "Play queue", 48, v -> showQueue()));

        art = new ArtView(a, ui.dp(18));
        art.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(8));
        art.setContentDescription("Album art. Swipe sideways to change song, or down to close.");
        art.setOnTouchListener(new ArtTouch());

        title = ui.oneLine("", 24, Ui.WHITE);
        artist = ui.oneLine("", 16, Ui.DIM);
        wave = new WaveView(a, new WaveView.Listener() {
            @Override public void onDrag(float at) { Ui.put(elapsed, Ui.time((long) (at * duration()))); }
            @Override public void onSeek(float at) { p.seek((long) (at * duration())); }
        });
        elapsed = ui.text("0:00", 13, Ui.DIM);
        total = ui.text("0:00", 13, Ui.DIM);
        total.setGravity(Gravity.END);

        shuffle = ui.icon(R.drawable.ic_shuffle, "Shuffle", 52, v -> setShuffle(!p.queue.shuffle()));
        repeat = ui.icon(R.drawable.ic_repeat, "Repeat", 52, v -> {
            synchronized (p) { p.queue.repeat = (p.queue.repeat + 1) % 3; }
            service.saveSettings();
            refresh();
        });
        playButton = ui.icon(R.drawable.ic_play, "Play", 76, v -> toggle());
        playButton.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000), ui.round(Ui.WHITE, 38), null));
        playButton.setColorFilter(Ui.BG);
        LinearLayout controls = ui.line(shuffle, stretch(), ui.icon(R.drawable.ic_prev, "Previous", 64, v -> { service.requestFocus(); p.previous(); }), stretch(),
                playButton, stretch(), ui.icon(R.drawable.ic_next, "Next", 64, v -> { service.requestFocus(); p.next(); }), stretch(), repeat);

        leftChip = chip(); rightChip = chip();
        LinearLayout chips = ui.line();
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1), r = new LinearLayout.LayoutParams(0, -2, 1);
        r.setMarginStart(ui.dp(8));
        chips.addView(leftChip, l); chips.addView(rightChip, r);

        LinearLayout lower = ui.column();
        lower.setGravity(Gravity.CENTER_VERTICAL);
        lower.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(12));
        lower.addView(title); lower.addView(artist);
        lower.addView(ui.space(8));
        lower.addView(wave, new LinearLayout.LayoutParams(-1, ui.dp(wide ? 48 : 64)));
        lower.addView(ui.row(elapsed, total));
        lower.addView(ui.space(wide ? 0 : 8));
        lower.addView(controls);
        lower.addView(ui.space(wide ? 4 : 16));
        lower.addView(chips);

        LinearLayout page = ui.column();
        page.setBackground(backdrop);
        page.setClickable(true); // keeps taps from reaching the library underneath
        page.addView(top);
        if (wide) {
            LinearLayout both = ui.line();
            both.addView(art, new LinearLayout.LayoutParams(0, -1, 2));
            both.addView(lower, new LinearLayout.LayoutParams(0, -1, 3));
            page.addView(both, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            page.addView(art, new LinearLayout.LayoutParams(-1, 0, 1));
            page.addView(lower);
        }
        return page;
    }

    private View stretch() { View v = new View(a); v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1)); return v; }
    private TextView chip() {
        TextView t = ui.oneLine("", 13, Ui.WHITE);
        t.setBackground(ui.round(0x33FFFFFF, 14));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(ui.dp(48));
        t.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        t.setOnClickListener(v -> showSpeakers());
        return t;
    }

    // ---- Player ----

    private long duration() { Song s = p.song(); return s == null ? 0 : s.durationMs; }
    private void toggle() { service.requestFocus(); p.toggle(); refresh(); }
    private void play(List<Song> songs, int i) { service.requestFocus(); p.play(new ArrayList<>(songs), i); refresh(); }
    private void setShuffle(boolean on) { synchronized (p) { p.queue.setShuffle(on); } service.saveSettings(); refresh(); }

    private void openPlayer(boolean on) {
        if (on && p.song() == null) return;
        playerOpen = on;
        player.animate().cancel();
        if (on) {
            keyboard(false);
            player.setVisibility(View.VISIBLE);
            player.setTranslationY(root.getHeight());
        }
        behind.setVisibility(View.VISIBLE);
        View v = player;
        player.animate().translationY(on ? 0 : root.getHeight()).setDuration(240)
                .withEndAction(() -> { if (v == player) settle(); }).start();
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
        if (s == null) { if (playerOpen) openPlayer(false); return; }
        Ui.put(title, s.title); Ui.put(artist, s.artist); Ui.put(album, s.album);
        Ui.put(miniTitle, s.title); Ui.put(miniArtist, s.artist);
        WaveView w = wave;
        Waveform.load(a, s, b -> { if (shown == s) w.setBars(b); });
        ArtView small = miniArt, big = art;
        Art.load(a, s, 160, b -> { if (shown == s) small.setArt(b); });
        Art.load(a, s, 900, b -> { if (shown == s) { big.setArt(b); recolor(Art.tint(b)); } });
    }

    private void recolor(int to) {
        GradientDrawable g = backdrop;
        ValueAnimator v = ValueAnimator.ofObject(new ArgbEvaluator(), tint, to);
        v.setDuration(400);
        v.addUpdateListener(x -> { tint = (int) x.getAnimatedValue(); g.setColors(new int[]{tint, Ui.BG}); });
        v.start();
    }

    void refresh() {
        if (ui == null) return;
        Song s = p.song();
        if (s != shown || (s == null && mini.getVisibility() == View.VISIBLE)) showSong(s);
        int test = p.testMode();
        boolean playing = p.playing && test == 0;
        for (ImageButton b : new ImageButton[]{miniPlay, playButton}) {
            String want = playing ? "Pause" : "Play";
            if (!want.contentEquals(b.getContentDescription()) || b.getTag() == null) {
                b.setTag("set");
                b.setContentDescription(want);
                b.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            }
        }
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
        boolean on = service.hostLink.connected();
        String here = "This phone " + Math.round(p.hostVolume * 100) + "%";
        String there = on ? service.hostLink.peerName() + " " + Math.round(p.peerVolume * 100) + "%" : "Not connected";
        Ui.put(leftChip, "L   " + (p.swapped ? there : here));
        Ui.put(rightChip, "R   " + (p.swapped ? here : there));
        String line = status(on);
        Ui.put(connection, !p.error.isEmpty() ? p.error : line);
        if (speakers) refreshSpeakers(test, line);
    }

    private static void paint(ImageButton b, boolean on, String label) {
        if (label.contentEquals(b.getContentDescription())) return;
        b.setContentDescription(label);
        b.setColorFilter(on ? Ui.ACCENT : 0x99FFFFFF);
    }

    private String status(boolean on) {
        if (on) return "Connected to " + service.hostLink.peerName();
        List<String> ips = HostLink.addresses();
        return "Waiting for the second phone. Address: " + (ips.isEmpty() ? "no Wi-Fi or hotspot" : String.join(" or ", ips));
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
        boolean history = searching && query.isEmpty();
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
        Ui.show(header, !searching);
        Ui.show(searchBar, searching);
        Ui.show(tabBar, !searching && open == null);
        Ui.show(groupBar, !searching && open != null);
        if (open != null) Ui.put(groupTitle, open.name);
        for (int i = 0; i < TABS.length; i++) {
            TextView t = (TextView) tabBar.getChildAt(i);
            t.setTextColor(i == tab ? Ui.ACCENT : Ui.DIM);
            t.setSelected(i == tab);
        }
        Ui.put(empty, history ? "Type to search. Your recent searches will show here." : searching ? "Nothing found for \"" + query + "\"."
                : !loaded ? "No access to your music yet. Allow \"Music and audio\" for FlexStereo in Android settings."
                : "No songs found. Copy some music to this phone, then open the app again.");
        Ui.show(empty, rows.isEmpty());
        adapter.notifyDataSetChanged();
    }

    private void tapRow(int i) {
        Object o = rows.get(i);
        if (o instanceof String) { searchBox.setText((String) o); searchBox.setSelection(searchBox.length()); return; }
        if (o instanceof Group) { open = (Group) o; showRows(); list.setSelection(0); return; }
        if (searching) { remember(); keyboard(false); }
        List<Song> songs = new ArrayList<>();
        for (Object r : rows) songs.add((Song) r);
        play(songs, i);
    }

    boolean back() {
        if (playerOpen) { openPlayer(false); return true; }
        if (searching) { setSearching(false); return true; }
        if (open != null) { open = null; showRows(); return true; }
        return false;
    }

    private void setSearching(boolean on) {
        searching = on;
        if (!on) { remember(); searchBox.setText(""); }
        showRows();
        keyboard(on);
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
        String[] items = {"Play next", "Add to queue", "Go to album", "Go to artist"};
        for (int i = 0; i < items.length; i++) m.getMenu().add(0, i, i, items[i]);
        m.setOnMenuItemClickListener(x -> {
            int id = x.getItemId();
            if (id < 2) {
                p.add(s, id == 0);
                Toast.makeText(a, id == 0 ? "Plays next" : "Added to queue", Toast.LENGTH_SHORT).show();
                refresh();
                return true;
            }
            for (Group g : groups(id - 1)) if (g.songs.contains(s)) open = g;
            if (searching) setSearching(false); else showRows();
            list.setSelection(0);
            return true;
        });
        m.show();
    }

    private static final class Holder { ArtView art; TextView a, b, time; ImageButton more; Object row; }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null || ((Holder) v.getTag()).art.getContext() != a) {
                h = new Holder();
                h.art = new ArtView(a, ui.dp(6));
                h.a = ui.oneLine("", 16, Ui.WHITE);
                h.b = ui.oneLine("", 13, Ui.DIM);
                h.time = ui.text("", 13, Ui.DIM);
                Holder k = h;
                h.more = ui.icon(R.drawable.ic_more, "Song options", 48, x -> songMenu(x, (Song) k.row));
                h.more.setFocusable(false);
                h.more.setColorFilter(Ui.DIM);
                LinearLayout words = ui.column();
                words.setPadding(ui.dp(8), 0, 0, 0);
                words.addView(h.a); words.addView(h.b);
                LinearLayout l = ui.line();
                l.setPadding(ui.dp(16), ui.dp(6), ui.dp(4), ui.dp(6));
                l.setMinimumHeight(ui.dp(60));
                l.addView(h.art, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
                l.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                l.addView(h.time);
                l.addView(h.more);
                l.setTag(h);
                v = l;
            } else h = (Holder) v.getTag();
            Object row = rows.get(i);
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
                h.b.setText(g.songs.size() + (g.songs.size() == 1 ? " song" : " songs") + (g.detail.isEmpty() ? "" : "  •  " + g.detail));
                h.a.setTextColor(Ui.WHITE);
            } else { h.a.setText((String) row); h.a.setTextColor(Ui.WHITE); }
            h.art.setArt(null);
            if (pic != null) Art.load(a, pic, 160, b -> { if (h.row == row) h.art.setArt(b); });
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
        top.addView(ui.oneLine(heading, 20, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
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
        LinearLayout c = ui.column();
        detail = ui.text("", 13, Ui.ACCENT);
        c.addView(detail);
        CheckBox same = new CheckBox(a);
        same.setText("Same volume on both phones");
        same.setChecked(p.sameVolume);
        same.setOnCheckedChangeListener((v, on) -> service.setSameVolume(on));
        c.addView(same);
        hostVolumeText = ui.text("", 14, Ui.WHITE);
        hostVolume = ui.slider(100, Math.round(p.hostVolume * 100), v -> service.changeHostVolume(v / 100f), "Volume");
        peerVolumeText = ui.text("", 14, Ui.WHITE);
        peerVolume = ui.slider(100, Math.round(p.peerVolume * 100), v -> service.changePeerVolume(v / 100f), "Other phone's volume");
        c.addView(hostVolumeText); c.addView(hostVolume); c.addView(peerVolumeText); c.addView(peerVolume);
        swap = ui.button("", v -> { p.swapped = !p.swapped; service.saveSettings(); refresh(); });
        c.addView(swap);
        sides = ui.button("Left/right check", v -> test(HostPlayer.SIDES));
        clicks = ui.button("Sync clicks", v -> test(HostPlayer.CLICKS));
        c.addView(ui.row(sides, clicks));
        c.addView(ui.text("Play the sync clicks and move the slider until two clicks become one.", 13, Ui.DIM));
        delayText = ui.text("", 15, Ui.WHITE);
        delayBar = ui.slider(1000, p.delay + 500, v -> setDelay(v - 500), "Delay");
        c.addView(delayText); c.addView(delayBar);
        c.addView(ui.row(ui.button("−5 ms", v -> nudge(-5)), ui.button("Reset", v -> nudge(-p.delay)), ui.button("+5 ms", v -> nudge(5))));
        c.addView(ui.button("Disconnect", v -> { close(); a.stopService(new Intent(a, StereoService.class)); }));
        ScrollView s = new ScrollView(a);
        s.addView(c);
        sheet("Speakers", s, a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        speakers = true;
        refresh();
    }

    private void refreshSpeakers(int test, String line) {
        Ui.put(detail, line + "\n" + MainActivity.sync(service));
        Ui.put(clicks, test == HostPlayer.CLICKS ? "Stop clicks" : "Sync clicks");
        Ui.put(sides, test == HostPlayer.SIDES ? "Stop check" : "Left/right check");
        Ui.put(swap, p.swapped ? "This phone: RIGHT (tap to swap)" : "This phone: LEFT (tap to swap)");
        int ms = p.delay, hv = Math.round(p.hostVolume * 100), pv = Math.round(p.peerVolume * 100);
        Ui.put(delayText, ms == 0 ? "No delay" : ms > 0 ? "This phone's speaker delayed " + ms + " ms" : "Other speaker delayed " + -ms + " ms");
        Ui.put(hostVolumeText, (p.sameVolume ? "Volume on both phones: " : "This phone: ") + hv + "%");
        Ui.put(peerVolumeText, "Other phone: " + pv + "%");
        Ui.show(peerVolumeText, !p.sameVolume);
        Ui.show(peerVolume, !p.sameVolume);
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
