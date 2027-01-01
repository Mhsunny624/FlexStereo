package com.flexstereo.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** A progress bar whose finished part is a moving wave. */
final class Wavy extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int color, track;
    private final float d;
    private final float speed;
    private float goal, shown;
    private long last;

    /** @param speed the most the bar may grow in a second, so quick work can still be followed by eye */
    Wavy(Context c, int color, int track, float speed) {
        super(c);
        this.color = color; this.track = track; this.speed = speed;
        d = getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(5 * d);
        setContentDescription("Progress");
    }
    void set(float p) {
        p = Math.max(0, Math.min(1, p));
        if (p < goal) { shown = p; last = 0; }
        goal = p;
        invalidate();
    }
    /** How far the bar has been drawn, 0 to 1. */
    float shown() { return shown; }

    @Override protected void onDraw(Canvas c) {
        boolean moving = ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        float passed = last == 0 ? 0 : Math.min(100, now - last) / 1000f;
        last = now;
        shown = moving ? Math.min(goal, shown + speed * passed) : goal;
        float pad = 3 * d, width = getWidth() - 2 * pad, mid = getHeight() / 2f, end = pad + width * shown, gap = 9 * d;
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(track);
        float from = shown == 0 ? pad : end + gap;
        if (from < pad + width) c.drawLine(from, mid, pad + width, mid, paint);
        paint.setColor(color);
        if (shown < 1) c.drawPoint(pad + width, mid, paint);
        if (shown > 0) {
            float flat = Math.min(1, Math.min(shown, 1 - shown) / 0.06f); // straight when empty or full
            float high = Math.min(4 * d, mid - 3 * d) * Math.max(0, flat), length = 30 * d;
            double phase = moving ? now % 1000 / 1000.0 * 2 * Math.PI : 0;
            path.rewind();
            path.moveTo(pad, mid + high * (float) Math.sin(-phase));
            for (float x = pad + 2 * d; x < end; x += 2 * d) path.lineTo(x, mid + high * (float) Math.sin((x - pad) / length * 2 * Math.PI - phase));
            path.lineTo(end, mid + high * (float) Math.sin((end - pad) / length * 2 * Math.PI - phase));
            c.drawPath(path, paint);
        }
        if (moving && isShown()) postInvalidateOnAnimation();
    }
}
