package com.flexstereo.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Album art as a rounded square, or two speakers when the song has none. */
final class ArtView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float radius;
    private Bitmap art;

    ArtView(Context c, float radius) { super(c); this.radius = radius; }
    void setArt(Bitmap b) { if (b != art) { art = b; invalidate(); } }

    @Override protected void onDraw(Canvas c) {
        float size = Math.min(getWidth() - getPaddingLeft() - getPaddingRight(), getHeight() - getPaddingTop() - getPaddingBottom());
        if (size <= 0) return;
        float x = (getWidth() - size) / 2f, y = (getHeight() - size) / 2f;
        paint.setShader(null);
        if (art != null) {
            BitmapShader s = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float k = size / Math.min(art.getWidth(), art.getHeight());
            Matrix m = new Matrix();
            m.setScale(k, k);
            m.postTranslate(x + (size - art.getWidth() * k) / 2, y + (size - art.getHeight() * k) / 2);
            s.setLocalMatrix(m);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(s);
            c.drawRoundRect(x, y, x + size, y + size, radius, radius, paint);
            return;
        }
        paint.setColor(0xFF2A3B3A);
        c.drawRoundRect(x, y, x + size, y + size, radius, radius, paint);
        for (int i = 0; i < 2; i++) {
            float l = x + size * (i == 0 ? 0.24f : 0.54f), t = y + size * 0.32f, w = size * 0.22f, h = size * 0.36f;
            paint.setColor(0xFF5EC8B8);
            c.drawRoundRect(l, t, l + w, t + h, size * 0.03f, size * 0.03f, paint);
            paint.setColor(0xFF2A3B3A);
            c.drawCircle(l + w / 2, t + h * 0.64f, w * 0.32f, paint);
            c.drawCircle(l + w / 2, t + h * 0.24f, w * 0.15f, paint);
        }
    }
}
