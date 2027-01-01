package com.flexstereo.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Picture of a speaker whose cone moves with the music. */
final class SpeakerView extends View {
    interface Level { float get(); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Level level;
    private int color;
    private float shown;

    SpeakerView(Context c, int color, Level level) { super(c); this.color = color; this.level = level; }
    void setColor(int c) { if (c != color) { color = c; invalidate(); } }

    @Override protected void onDraw(Canvas c) {
        float k = Math.min(getWidth() / 124f, getHeight() / 172f);
        c.translate((getWidth() - 124 * k) / 2, (getHeight() - 172 * k) / 2);
        c.scale(k, k);
        boolean moves = level != null && ValueAnimator.areAnimatorsEnabled();
        shown += ((moves ? level.get() : 0) - shown) * 0.3f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(0, 0, 124, 172, 30, 30, paint);
        paint.setColor(Ui.INK);
        c.drawCircle(62, 38, 16 + shown * 2, paint);
        c.drawCircle(62, 108, 40 + shown * 6, paint);
        paint.setColor(color);
        c.drawCircle(62, 108, 9 + shown * 7, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setAlpha(180);
        c.drawCircle(62, 108, 24 + shown * 9, paint);
        paint.setAlpha(255);
        if (moves) postInvalidateDelayed(33);
    }
}
