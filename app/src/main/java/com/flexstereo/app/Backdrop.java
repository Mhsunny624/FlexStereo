package com.flexstereo.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** The song's artwork, blurred and darkened, behind the player. */
final class Backdrop extends View {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG), shade = new Paint();
    private final Rect target = new Rect();
    private Bitmap now, before;
    private long changed;

    Backdrop(Context c) { super(c); }

    void setArt(Bitmap art) {
        before = now;
        now = art == null ? null : blur(art);
        changed = android.os.SystemClock.uptimeMillis();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        shade.setShader(new LinearGradient(0, 0, 0, h, new int[]{0x59081211, 0x9E081211, Ui.INK}, new float[]{0, 0.55f, 0.92f}, Shader.TileMode.CLAMP));
        int side = Math.max(w, h) * 11 / 10; // a square, cropped to fill
        target.set((w - side) / 2, (h - side) / 2 - h / 14, (w + side) / 2, (h + side) / 2 - h / 14);
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(0xFF15302C);
        float in = android.animation.ValueAnimator.areAnimatorsEnabled() ? Math.min(1, (android.os.SystemClock.uptimeMillis() - changed) / 450f) : 1;
        if (before != null && in < 1) { paint.setAlpha(now == null ? Math.round(255 * (1 - in)) : 255); c.drawBitmap(before, null, target, paint); }
        if (now != null) { paint.setAlpha(Math.round(255 * in)); c.drawBitmap(now, null, target, paint); }
        c.drawRect(0, 0, getWidth(), getHeight(), shade);
        if (in < 1) postInvalidateOnAnimation(); else before = null;
    }

    private static Bitmap blur(Bitmap b) {
        final int n = 40, r = 5;
        if (b.getConfig() != Bitmap.Config.ARGB_8888) b = b.copy(Bitmap.Config.ARGB_8888, false);
        int side = Math.min(b.getWidth(), b.getHeight());
        Bitmap small = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.getWidth() - side) / 2, (b.getHeight() - side) / 2, side, side), n, n, true);
        int[] p = new int[n * n], q = new int[n * n];
        small.getPixels(p, 0, n, 0, 0, n, n);
        float[] hsv = new float[3];
        for (int i = 0; i < p.length; i++) { // keep bright covers dark enough for white text
            Color.colorToHSV(p[i], hsv);
            hsv[2] = Math.min(hsv[2], 0.62f);
            p[i] = Color.HSVToColor(hsv);
        }
        for (int pass = 0; pass < 6; pass++) {
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                int red = 0, green = 0, blue = 0;
                for (int d = -r; d <= r; d++) {
                    int v = p[y * n + Math.max(0, Math.min(n - 1, x + d))];
                    red += v >> 16 & 255; green += v >> 8 & 255; blue += v & 255;
                }
                int m = 2 * r + 1;
                q[x * n + y] = 0xFF000000 | red / m << 16 | green / m << 8 | blue / m; // turned, so passes alternate direction
            }
            int[] t = p; p = q; q = t;
        }
        return Bitmap.createBitmap(p, n, n, Bitmap.Config.ARGB_8888);
    }
}
