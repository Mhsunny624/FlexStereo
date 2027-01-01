package com.flexstereo.app;

import android.animation.*;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Small helpers for building screens in code. */
final class Ui {
    /** The same in every theme. INK and LIGHT are for the player, which is always dark. */
    static final int INK = 0xFF0C1513, LIGHT = 0xFFF3F8F6, ORANGE = 0xFFF2B071, GREEN = 0xFF4FC46A, SOFT_RED = 0xFFFFB4A8;
    static final int LILAC = 0xFFC3B4F5;
    static int side(int channel) { return channel == Phone.LEFT ? GLOW : channel == Phone.RIGHT ? ORANGE : LILAC; }
    static final int DARK = 0, BLACK = 1, DAY = 2, SYSTEM = 3;
    static final int[] ACCENTS = {0xFF5EC8B8, 0xFF8FB8FF, 0xFFF28FA6, 0xFFD6E46A}, DAY_ACCENTS = {0xFF0B7468, 0xFF2C5BC0, 0xFFB03358, 0xFF5A6800};
    static final String[] ACCENT_NAMES = {"Teal", "Blue", "Pink", "Lime"};
    /** Set by useTheme. WHITE is the main text colour and GLOW the accent on dark surfaces. */
    static int BG, PANEL, RAISED, BUTTON, DIM, WHITE, ACCENT, ON_ACCENT, GLOW, RED, RIPPLE;
    static boolean day;
    /** Accent number for colours taken from the wallpaper (Android 12 and later). */
    static final int WALLPAPER = 4;
    static boolean canMatchWallpaper() { return android.os.Build.VERSION.SDK_INT >= 31; }
    static { colours(DARK, 0); }

    private static void colours(int theme, int accent) {
        day = theme == DAY;
        boolean black = theme == BLACK;
        BG = day ? 0xFFF1F6F4 : black ? 0xFF000000 : INK;
        PANEL = day ? 0xFFFFFFFF : black ? 0xFF121A18 : 0xFF172522;
        RAISED = day ? 0xFFCFE6E0 : black ? 0xFF1D332E : 0xFF234039;
        BUTTON = day ? 0xFFDAE6E2 : black ? 0xFF22332F : 0xFF2A3F3A;
        DIM = day ? 0xFF4A5F5A : 0xFFB4C6C1;
        WHITE = day ? 0xFF10201C : LIGHT;
        GLOW = ACCENTS[accent];
        ACCENT = day ? DAY_ACCENTS[accent] : GLOW;
        ON_ACCENT = day ? 0xFFFFFFFF : INK;
        RED = day ? 0xFFB3261E : SOFT_RED;
        RIPPLE = day ? 0x22000000 : 0x30FFFFFF;
    }

    @android.annotation.TargetApi(31)
    private static void wallpaper(Context c, boolean black) {
        GLOW = c.getColor(android.R.color.system_accent1_200);
        ACCENT = day ? c.getColor(android.R.color.system_accent1_600) : GLOW;
        ON_ACCENT = day ? 0xFFFFFFFF : c.getColor(android.R.color.system_accent1_900);
        BG = black ? 0xFF000000 : c.getColor(day ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900);
        PANEL = day ? 0xFFFFFFFF : mix(c.getColor(android.R.color.system_neutral1_900), c.getColor(android.R.color.system_neutral1_800), black ? 0.2f : 0.6f);
        RAISED = c.getColor(day ? android.R.color.system_accent2_100 : black ? android.R.color.system_accent2_800 : android.R.color.system_accent2_700);
        BUTTON = c.getColor(day ? android.R.color.system_neutral2_100 : black ? android.R.color.system_neutral2_800 : android.R.color.system_neutral2_700);
        DIM = c.getColor(day ? android.R.color.system_neutral2_700 : android.R.color.system_neutral2_200);
        WHITE = c.getColor(day ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
    }
    private static int mix(int a, int b, float t) { return (int) new ArgbEvaluator().evaluate(t, a, b); }

    /** Call before the screen is created. */
    static void useTheme(android.app.Activity a) {
        android.content.SharedPreferences p = a.getSharedPreferences("settings", Context.MODE_PRIVATE);
        int theme = p.getInt("theme", DARK), chosen = p.getInt("accent", 0);
        boolean match = chosen == WALLPAPER && canMatchWallpaper();
        int accent = chosen < 0 || chosen >= ACCENTS.length ? 0 : chosen;
        boolean night = (a.getResources().getConfiguration().uiMode & 0x30) == 0x20;
        colours(theme == SYSTEM ? night ? DARK : DAY : theme, accent);
        if (match) wallpaper(a, theme == BLACK);
        a.setTheme(base());
        int[] styles = day ? new int[]{R.style.DayTeal, R.style.DayBlue, R.style.DayPink, R.style.DayLime} : new int[]{R.style.Teal, R.style.Blue, R.style.Pink, R.style.Lime};
        a.getTheme().applyStyle(match ? day ? R.style.DayWallpaper : R.style.Wallpaper : styles[accent], true);
        a.getWindow().setBackgroundDrawable(new ColorDrawable(BG));
    }
    static int base() { return day ? R.style.AppTheme_Day : R.style.AppTheme; }

    /** Status and navigation bar icons that can be read on this background. */
    static void bars(Window w, View root, int flags, boolean darkScreen) {
        boolean darkIcons = day && !darkScreen;
        w.setNavigationBarColor(darkScreen ? INK : BG);
        root.setSystemUiVisibility(flags | (darkIcons ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
    }
    static final int EDGE = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
    static void tick(View v) { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }
    void style(android.app.AlertDialog box) {
        box.getWindow().setBackgroundDrawable(new InsetDrawable(round(PANEL, 26), dp(20)));
        for (int which = -3; which < 0; which++) {
            Button b = box.getButton(which);
            if (b != null) { b.setAllCaps(false); b.setTypeface(semibold); b.setTextColor(ACCENT); }
        }
    }
    /** Colour for headings and icons made from now on. */
    int fg = WHITE;

    interface IntAction { void run(int v); }
    final Context c;
    private final float density;
    final Typeface regular, semibold, display;

    Ui(Context c) { this.c = c; density = c.getResources().getDisplayMetrics().density;
        regular = c.getResources().getFont(R.font.figtree_regular);
        semibold = c.getResources().getFont(R.font.figtree_semibold);
        display = c.getResources().getFont(R.font.bricolage_bold);
    }
    int dp(float v) { return Math.round(v * density); }

    /** Changes text only when needed, so the screen isn't redrawn for nothing. */
    static void put(TextView t, String s) { if (!TextUtils.equals(t.getText(), s)) t.setText(s); }
    static void show(View v, boolean on) { int w = on ? View.VISIBLE : View.GONE; if (v.getVisibility() != w) v.setVisibility(w); }

    LinearLayout column() { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout line(View... views) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : views) l.addView(v);
        return l;
    }
    LinearLayout row(View... views) {
        LinearLayout l = line();
        for (View v : views) l.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        return l;
    }
    TextView text(String s, int size, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setTypeface(regular);
        t.setPadding(dp(4), dp(3), dp(4), dp(3));
        return t;
    }
    TextView bold(TextView t) { t.setTypeface(semibold); return t; }
    TextView heading(String s, int size) { TextView t = text(s, size, fg); t.setTypeface(display); return t; }
    TextView oneLine(String s, int size, int color) {
        TextView t = text(s, size, color);
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    Button button(String s, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s); b.setAllCaps(false); b.setTypeface(semibold); b.setTextSize(15); b.setTextColor(WHITE); b.setMinHeight(dp(54)); b.setOnClickListener(l);
        press(b);
        b.setBackground(new InsetDrawable(new RippleDrawable(android.content.res.ColorStateList.valueOf(RIPPLE), round(BUTTON, 18), null), dp(3)));
        return b;
    }
    ImageButton icon(int res, String label, int size, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setColorFilter(fg);
        b.setContentDescription(label);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(Math.max(12, size * 0.24f));
        b.setPadding(pad, pad, pad, pad);
        TypedValue v = new TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true);
        b.setBackgroundResource(v.resourceId);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        b.setOnClickListener(l);
        press(b);
        return b;
    }
    ImageButton playButton(int color, View.OnClickListener l) {
        ImageButton b = icon(R.drawable.ic_play, "Play", 78, l);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33000000), round(color, 28), null));
        b.setColorFilter(INK);
        b.setTag(color);
        return b;
    }
    /** Shows play or pause; a coloured button also takes the given colour. */
    static void playing(ImageButton b, boolean on, int color) {
        String want = on ? "Pause" : "Play";
        if (!want.contentEquals(b.getContentDescription())) {
            b.setContentDescription(want);
            b.setImageResource(on ? R.drawable.ic_pause : R.drawable.ic_play);
        }
        if (b.getTag() instanceof Integer && (int) b.getTag() != color) {
            b.setTag(color);
            ((GradientDrawable) ((RippleDrawable) b.getBackground()).getDrawable(0)).setColor(color);
        }
    }
    /** Shrinks slightly while held. */
    void press(View v) {
        StateListAnimator a = new StateListAnimator();
        a.addState(new int[]{android.R.attr.state_pressed}, scale(0.93f));
        a.addState(new int[0], scale(1));
        v.setStateListAnimator(a);
    }
    private static Animator scale(float to) {
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder((Object) null, PropertyValuesHolder.ofFloat("scaleX", to), PropertyValuesHolder.ofFloat("scaleY", to));
        return a.setDuration(110);
    }
    /** Turns a layout into a rounded, tappable card. */
    <T extends View> T card(T v, int color, float radius, View.OnClickListener l) {
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(RIPPLE), round(color, radius), null));
        if (l != null) { v.setOnClickListener(l); press(v); }
        return v;
    }
    ImageView image(int res, int size, int color) {
        ImageView i = new ImageView(c);
        i.setImageResource(res); i.setColorFilter(color);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return i;
    }
    View dot(int color) {
        View v = new View(c);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(11), dp(11));
        p.setMarginEnd(dp(10));
        v.setLayoutParams(p); v.setBackground(round(color, 6));
        return v;
    }
    static void paintDot(View v, int color) { ((GradientDrawable) v.getBackground()).setColor(color); }
    LinearLayout.LayoutParams wide(int height, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height > 0 ? dp(height) : height);
        p.topMargin = dp(top);
        return p;
    }
    /** Draws behind the status bar, and tells the screen how much room to leave. */
    static void edge(android.app.Activity a, View root, boolean darkScreen, IntAction top) {
        a.getWindow().setStatusBarColor(0);
        bars(a.getWindow(), root, EDGE, darkScreen);
        root.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(i.getSystemWindowInsetLeft(), 0, i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            top.run(i.getSystemWindowInsetTop());
            return i.consumeSystemWindowInsets();
        });
        a.setContentView(root);
        root.requestApplyInsets();
    }
    View space(int h) { View v = new View(c); v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h))); return v; }
    GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radius));
        return g;
    }
    SeekBar slider(int max, int value, IntAction a, String label) {
        SeekBar b = new SeekBar(c);
        b.setMax(max); b.setProgress(value); b.setContentDescription(label);
        b.setPadding(dp(14), dp(14), dp(14), dp(14));
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) a.run(v); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        return b;
    }
    /** Rounded choice; the chosen one is filled. */
    TextView chip(String s, boolean on) {
        TextView t = bold(text(s, 15, on ? ON_ACCENT : WHITE));
        t.setSingleLine();
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setSelected(on);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, dp(48));
        l.setMarginEnd(dp(8));
        t.setLayoutParams(l);
        return card(t, on ? ACCENT : PANEL, 18, null);
    }
    void paintChip(TextView t, boolean on) {
        t.setTextColor(on ? ON_ACCENT : WHITE);
        t.setSelected(on);
        ((GradientDrawable) ((RippleDrawable) t.getBackground()).getDrawable(0)).setColor(on ? ACCENT : PANEL);
    }
    Switch toggle(String s, boolean on) {
        Switch w = new Switch(c);
        w.setText(s); w.setTypeface(regular); w.setTextSize(16); w.setTextColor(WHITE);
        w.setPadding(dp(18), 0, dp(14), 0);
        w.setBackground(round(PANEL, 20));
        w.setChecked(on);
        return w;
    }
    /** A card that leads to another page. */
    LinearLayout link(String name, String detail, View.OnClickListener l) {
        LinearLayout words = column(), r = line();
        words.addView(text(name, 16, WHITE)); words.addView(text(detail, 13, DIM));
        r.setPadding(dp(14), dp(8), dp(14), dp(8));
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(image(R.drawable.ic_chevron, 20, DIM));
        return card(r, PANEL, 20, l);
    }
    /** One line of a list of choices. */
    TextView item(String s, View.OnClickListener l) {
        TextView t = text(s, 17, WHITE);
        t.setMinHeight(dp(52));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setOnClickListener(l);
        return t;
    }
    static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
