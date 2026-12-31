package com.flexstereo.app;

import android.content.Context;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Small helpers for building screens in code. */
final class Ui {
    static final int BG = 0xFF14181B, PANEL = 0xFF20272B, DIM = 0xFFA9B4B9, WHITE = 0xFFFFFFFF, ACCENT = 0xFF5EC8B8;
    interface IntAction { void run(int v); }
    final Context c;
    private final float density;

    Ui(Context c) { this.c = c; density = c.getResources().getDisplayMetrics().density; }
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
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(dp(4), dp(3), dp(4), dp(3));
        return t;
    }
    TextView oneLine(String s, int size, int color) {
        TextView t = text(s, size, color);
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    Button button(String s, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s); b.setAllCaps(false); b.setOnClickListener(l);
        b.setStateListAnimator(null);
        b.setBackground(new InsetDrawable(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), round(0xFF33434A, 12), null), dp(3)));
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
        return b;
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
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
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
