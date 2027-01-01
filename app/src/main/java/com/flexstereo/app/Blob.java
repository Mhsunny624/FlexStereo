package com.flexstereo.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** A turning shape that keeps changing into the next one, shown while something is loading. */
final class Blob extends View {
    private static final int POINTS = 90;
    private static final long STEP = 650;
    private static final float[][] SHAPES = {lobes(10, 0.09f), lobes(4, 0.13f), corners(5), lobes(8, 0.06f), lobes(2, 0.16f), corners(3), lobes(6, 0.1f)};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int color, behind;

    /** @param behind colour of the circle behind the shape, or 0 for none */
    Blob(Context c, int color, int behind) { super(c); this.color = color; this.behind = behind; }

    private static float[] lobes(int n, float deep) {
        float[] r = new float[POINTS];
        for (int i = 0; i < POINTS; i++) r[i] = (float) ((1 + deep * Math.cos(n * 2 * Math.PI * i / POINTS)) / (1 + deep));
        return r;
    }
    private static float[] corners(int n) {
        float[] r = new float[POINTS];
        double part = 2 * Math.PI / n, flat = Math.cos(part / 2);
        for (int i = 0; i < POINTS; i++) {
            double t = 2 * Math.PI * i / POINTS % part - part / 2, edge = flat / Math.cos(t);
            r[i] = (float) (0.9 * Math.pow(Math.pow(edge, -7) + 1.6, -1 / 7.0) * Math.pow(2.6, 1 / 7.0)); // rounds the corners off
        }
        return r;
    }

    @Override protected void onDraw(Canvas c) {
        boolean moving = ValueAnimator.areAnimatorsEnabled();
        long now = moving ? SystemClock.uptimeMillis() : 0;
        int step = (int) (now / STEP % SHAPES.length);
        float t = Math.min(1, now % STEP / (STEP * 0.75f)), u = t - 1;
        float ease = 1 + 2.2f * u * u * u + 1.2f * u * u; // goes a little too far, then settles
        float[] from = SHAPES[step], to = SHAPES[(step + 1) % SHAPES.length];
        float x = getWidth() / 2f, y = getHeight() / 2f, half = Math.min(x, y), size = behind == 0 ? half * 0.94f : half * 0.68f;
        if (behind != 0) { paint.setColor(behind); c.drawCircle(x, y, half, paint); }
        double turn = Math.toRadians(now % (STEP * 1000) / STEP * 90 + 90 * ease + now % 4666 / 4666f * 360);
        path.rewind();
        float px = 0, py = 0;
        for (int i = 0; i <= POINTS + 1; i++) {
            int k = i % POINTS;
            float r = size * (from[k] + (to[k] - from[k]) * ease);
            double at = turn + 2 * Math.PI * i / POINTS;
            float qx = x + r * (float) Math.cos(at), qy = y + r * (float) Math.sin(at);
            if (i == 1) path.moveTo((px + qx) / 2, (py + qy) / 2);
            else if (i > 1) path.quadTo(px, py, (px + qx) / 2, (py + qy) / 2);
            px = qx; py = qy;
        }
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
        if (moving && isShown()) postInvalidateOnAnimation();
    }
}
