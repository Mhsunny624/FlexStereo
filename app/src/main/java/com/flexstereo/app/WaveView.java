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

    WaveView(Context c, Listener l) { super(c); listener = l; setContentDescription("Song position"); }
    void setBars(float[] b) { bars = b; invalidate(); }
    void setProgress(float p) { if (!dragging && p != progress) { progress = p; invalidate(); } }

    @Override protected void onDraw(Canvas c) {
        int n = Waveform.BARS;
        float w = getWidth() / (float) n, mid = getHeight() / 2f, d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < n; i++) {
            float level = bars == null ? 0 : (float) Math.pow(bars[i], 0.8);
            float h = Math.max(1.5f * d, level * (mid - 2 * d));
            paint.setColor((i + 0.5f) / n <= progress ? 0xFFFFFFFF : 0x55FFFFFF);
            c.drawRoundRect(i * w + w * 0.18f, mid - h, (i + 1) * w - w * 0.18f, mid + h, w * 0.3f, w * 0.3f, paint);
        }
        paint.setColor(0xFF5EC8B8);
        float x = progress * getWidth();
        c.drawRoundRect(x - d, 0, x + d, getHeight(), d, d, paint);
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
