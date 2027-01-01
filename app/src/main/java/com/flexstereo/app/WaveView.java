package com.flexstereo.app;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Seek bar drawn as the song's waveform. */
final class WaveView extends View {
    interface Listener { void onDrag(float at); void onSeek(float at); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Listener listener;
    private float[] bars;
    private float progress;
    boolean dragging;
    private int tint = Ui.GLOW;
    void setTint(int c) { tint = c; invalidate(); }

    WaveView(Context c, Listener l) { super(c); listener = l; setContentDescription("Song position"); }
    void setBars(float[] b) { bars = b; invalidate(); }
    void setProgress(float p) { if (!dragging && p != progress) { progress = p; invalidate(); } }

    @Override protected void onDraw(Canvas c) {
        int n = Waveform.BARS / 2;
        float gap = getWidth() / (float) n, w = gap * 0.62f, mid = getHeight() / 2f, d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < n; i++) {
            float level = bars == null ? 0 : (float) Math.pow(Math.max(bars[i * 2], bars[i * 2 + 1]), 0.9);
            float h = Math.max(2.5f * d, level * (mid - d)), x = i * gap + (gap - w) / 2;
            paint.setColor((i + 0.5f) / n <= progress ? tint : 0x5CFFFFFF);
            c.drawRoundRect(x, mid - h, x + w, mid + h, w / 2, w / 2, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float p = Math.max(0, Math.min(1, e.getX() / Math.max(1, getWidth())));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: dragging = true; getParent().requestDisallowInterceptTouchEvent(true); // fall through
            case MotionEvent.ACTION_MOVE: progress = p; listener.onDrag(p); invalidate(); return true;
            case MotionEvent.ACTION_UP: progress = p; dragging = false; listener.onSeek(p); return true;
            case MotionEvent.ACTION_CANCEL: dragging = false; return true;
        }
        return false;
    }
}
