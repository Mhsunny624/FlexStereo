package com.flexstereo.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;

/** Seek bar in the style of Material 3: the played part is a wave that moves with the music, with a handle to drag. */
final class SeekWave extends View {
    interface Listener { void onDrag(float at); void onSeek(float at); String time(float at); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Listener listener;
    private final float d, pad;
    private final Ui ui;
    private float progress;
    boolean dragging;
    private boolean playing;
    private int tint = Ui.GLOW;
    /** Height of the wave and how far the handle has been taken hold of, 0 to 1. Both change gradually. */
    private float high, held, phase;
    private long last;

    SeekWave(Ui ui, Listener l) {
        super(ui.c);
        this.ui = ui;
        listener = l;
        d = getResources().getDisplayMetrics().density;
        pad = 3 * d;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setFocusable(true);
        setContentDescription("Song position");
    }
    void setTint(int c) { tint = c; invalidate(); }
    void setPlaying(boolean on) { if (on != playing) { playing = on; invalidate(); } }
    void setProgress(float p) { if (!dragging && p != progress) { progress = p; invalidate(); } }

    private static float near(float v, float goal, float step) { return v < goal ? Math.min(goal, v + step) : Math.max(goal, v - step); }

    @Override protected void onDraw(Canvas c) {
        boolean moves = ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        float passed = last == 0 || now - last > 200 ? 0.016f : (now - last) / 1000f;
        last = now;
        float flat = playing && !dragging ? 1 : 0, hold = dragging ? 1 : 0;
        high = moves ? near(high, flat, passed * 3.5f) : flat;
        held = moves ? near(held, hold, passed * 8) : hold;
        if (moves) phase = (phase + passed / 1.4f) % 1;

        boolean room = getHeight() >= 64 * d; // for the time above the handle
        float width = getWidth() - 2 * pad, mid = room ? getHeight() - 24 * d : getHeight() / 2f, at = pad + width * progress, gap = 7 * d;
        int rest = (tint & 0xFFFFFF) | 0x4D000000;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(5 * d);
        paint.setColor(rest);
        if (at + gap + 2.5f * d < pad + width) c.drawLine(at + gap + 2.5f * d, mid, pad + width, mid, paint);
        paint.setColor(tint);
        if (at + 2 * gap < pad + width) { paint.setStrokeWidth(4 * d); c.drawPoint(pad + width, mid, paint); paint.setStrokeWidth(5 * d); }
        float end = at - gap - 2.5f * d;
        if (end > pad) {
            float tall = 4.5f * d * high * Math.min(1, (end - pad) / (24 * d));
            path.rewind();
            if (tall < 0.1f) { path.moveTo(pad, mid); path.lineTo(end, mid); }
            else {
                float length = 30 * d;
                for (float x = pad; ; x = Math.min(end, x + 2 * d)) {
                    float y = mid + tall * (float) Math.sin(2 * Math.PI * ((x - pad) / length - phase));
                    if (x == pad) path.moveTo(x, y); else path.lineTo(x, y);
                    if (x >= end) break;
                }
            }
            c.drawPath(path, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        float w = (5 - 2.5f * held) * d, h = 17 * d;
        c.drawRoundRect(at - w / 2, mid - h, at + w / 2, mid + h, w / 2, w / 2, paint);
        if (room && held > 0) {
            String t = listener.time(progress);
            paint.setTypeface(ui.semibold);
            paint.setTextSize(13 * d);
            paint.setTextAlign(Paint.Align.CENTER);
            float half = paint.measureText(t) / 2 + 10 * d, x = Math.max(half, Math.min(getWidth() - half, at)), bottom = mid - h - 4 * d, top = bottom - 25 * d;
            paint.setAlpha(Math.round(255 * held));
            c.drawRoundRect(x - half, top, x + half, bottom, 12.5f * d, 12.5f * d, paint);
            paint.setColor(Ui.INK);
            paint.setAlpha(Math.round(255 * held));
            c.drawText(t, x, (top + bottom) / 2 + 4.6f * d, paint);
        }
        if (moves && isShown() && (playing || high != flat || held != hold)) postInvalidateOnAnimation(); else last = 0;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float p = Math.max(0, Math.min(1, (e.getX() - pad) / Math.max(1, getWidth() - 2 * pad)));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: dragging = true; getParent().requestDisallowInterceptTouchEvent(true); // fall through
            case MotionEvent.ACTION_MOVE: progress = p; listener.onDrag(p); invalidate(); return true;
            case MotionEvent.ACTION_UP: progress = p; dragging = false; invalidate(); listener.onSeek(p); return true;
            case MotionEvent.ACTION_CANCEL: dragging = false; invalidate(); return true;
        }
        return false;
    }

    // For people who use a screen reader
    @Override public CharSequence getAccessibilityClassName() { return "android.widget.SeekBar"; }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0, 100, progress * 100));
        if (progress < 1) i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (progress > 0) i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }
    @Override public boolean performAccessibilityAction(int action, Bundle more) {
        int way = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0;
        if (way == 0) return super.performAccessibilityAction(action, more);
        setProgress(Math.max(0, Math.min(1, progress + way * 0.05f)));
        listener.onSeek(progress);
        return true;
    }
}
