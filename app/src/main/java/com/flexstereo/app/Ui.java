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
    static final int BG = 0xFF0C1513, PANEL = 0xFF172522, RAISED = 0xFF234039, DIM = 0xFFB4C6C1, WHITE = 0xFFF3F8F6,
            ACCENT = 0xFF5EC8B8, ORANGE = 0xFFF2B071, GREEN = 0xFF7BE08A, RED = 0xFFFFB4A8;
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
    TextView heading(String s, int size) { TextView t = text(s, size, WHITE); t.setTypeface(display); return t; }
    TextView oneLine(String s, int size, int color) {
        TextView t = text(s, size, color);
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    Button button(String s, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s); b.setAllCaps(false); b.setTypeface(semibold); b.setTextSize(15); b.setTextColor(WHITE); b.setMinHeight(dp(54)); b.setOnClickListener(l);
        press(b);
        b.setBackground(new InsetDrawable(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), round(0xFF2A3F3A, 18), null), dp(3)));
        return b;
    }
    ImageButton icon(int res, String label, int size, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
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
        b.setColorFilter(BG);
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
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x30FFFFFF), round(color, radius), null));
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
    static void edge(android.app.Activity a, View root, IntAction top) {
        a.getWindow().setStatusBarColor(0);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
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
    static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
