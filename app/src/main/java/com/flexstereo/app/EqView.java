package com.flexstereo.app;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Ten bars to drag up and down. */
final class EqView extends View {
    interface Listener { void onChange(int band, float db); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Listener listener;
    private final float d;
    private float[] gains = new float[Equalizer.SIZE];
    private int band = -1;
    boolean on = true;

    EqView(Context c, Typeface font, Listener l) {
        super(c);
        listener = l;
        d = getResources().getDisplayMetrics().density;
        paint.setTypeface(font);
        paint.setTextAlign(Paint.Align.CENTER);
        setContentDescription("Equalizer bands. Drag a bar up or down.");
    }
    void set(float[] g, boolean on) { gains = g; this.on = on; invalidate(); }

    private float top() { return 30 * d; }
    private float bottom() { return getHeight() - 30 * d; }
    private float y(float db) { return top() + (bottom() - top()) * (Equalizer.MAX_DB - db) / (2f * Equalizer.MAX_DB); }

    @Override protected void onDraw(Canvas c) {
        int n = Equalizer.BANDS.length;
        float w = getWidth() / (float) n;
        paint.setColor(Ui.BUTTON);
        c.drawRect(0, y(0) - d / 2, getWidth(), y(0) + d / 2, paint);
        for (int i = 0; i < n; i++) {
            float x = (i + 0.5f) * w, g = gains[i], half = 3 * d;
            paint.setColor(Ui.BUTTON);
            c.drawRoundRect(x - half, top(), x + half, bottom(), half, half, paint);
            paint.setColor(on ? Ui.ACCENT : Ui.DIM);
            c.drawRoundRect(x - half, Math.min(y(0), y(g)), x + half, Math.max(y(0), y(g)), half, half, paint);
            c.drawCircle(x, y(g), (i == band ? 11 : 9) * d, paint);
            paint.setTextSize(11 * d);
            paint.setColor(Ui.DIM);
            int f = Equalizer.BANDS[i];
            c.drawText(f >= 1000 ? f / 1000 + "k" : "" + f, x, getHeight() - 8 * d, paint);
            paint.setColor(Ui.WHITE);
            c.drawText((g > 0 ? "+" : "") + Math.round(g), x, 14 * d, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                band = Math.max(0, Math.min(Equalizer.BANDS.length - 1, (int) (e.getX() * Equalizer.BANDS.length / Math.max(1, getWidth())))); // fall through
            case MotionEvent.ACTION_MOVE:
                float db = Equalizer.MAX_DB - (e.getY() - top()) * 2 * Equalizer.MAX_DB / (bottom() - top());
                db = Math.max(-Equalizer.MAX_DB, Math.min(Equalizer.MAX_DB, Math.round(db * 2) / 2f));
                listener.onChange(band, db);
                invalidate();
                return true;
            default: band = -1; invalidate(); return true;
        }
    }
}
