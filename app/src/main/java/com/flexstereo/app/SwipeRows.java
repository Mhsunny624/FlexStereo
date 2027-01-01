package com.flexstereo.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.util.function.*;

/** Lets songs in a list be swiped sideways: right to play next, left to add to the queue. */
final class SwipeRows implements View.OnTouchListener {
    private final Ui ui;
    private final ListView list;
    private final IntFunction<Song> songAt;
    private final BiConsumer<Song, Boolean> done;
    private final int slop, far;
    private final Hint hint = new Hint();
    private float x, y;
    private View row;
    private Song song;
    private boolean swiping, enough;

    /** @param songAt the song in that place of the list, or null if it can't be swiped
     *  @param done   called with true for "play next" */
    SwipeRows(Ui ui, ListView list, IntFunction<Song> songAt, BiConsumer<Song, Boolean> done) {
        this.ui = ui; this.list = list; this.songAt = songAt; this.done = done;
        slop = ViewConfiguration.get(ui.c).getScaledTouchSlop();
        far = ui.dp(84);
    }

    @Override public boolean onTouch(View v, MotionEvent e) {
        float dx = e.getX() - x;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (row != null) rest();
                x = e.getX(); y = e.getY();
                int at = x > list.getWidth() - ui.dp(36) ? -1 : list.pointToPosition((int) x, (int) y); // the edge is for fast scrolling
                song = at < 0 ? null : songAt.apply(at);
                row = song == null ? null : list.getChildAt(at - list.getFirstVisiblePosition());
                return false;
            case MotionEvent.ACTION_MOVE:
                if (row == null) return false;
                if (!swiping) {
                    if (Math.abs(e.getY() - y) > slop) { row = null; return false; } // scrolling
                    if (Math.abs(dx) < slop * 1.5f) return false;
                    swiping = true; enough = false;
                    list.getParent().requestDisallowInterceptTouchEvent(true);
                    MotionEvent stop = MotionEvent.obtain(e);
                    stop.setAction(MotionEvent.ACTION_CANCEL);
                    list.onTouchEvent(stop); // neither a tap nor a scroll any more
                    stop.recycle();
                    list.getOverlay().add(hint);
                }
                move(Math.abs(dx) < far ? dx : Math.signum(dx) * (far + (Math.abs(dx) - far) * 0.35f));
                if (Math.abs(dx) >= far != enough) { enough = !enough; if (enough) Ui.tick(list); }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!swiping) { row = null; return false; }
                boolean take = enough && e.getActionMasked() == MotionEvent.ACTION_UP;
                Song s = song;
                View r = row;
                swiping = false;
                r.animate().translationX(0).setDuration(200).setUpdateListener(a -> { if (row == r) move(r.getTranslationX()); }).withEndAction(() -> { if (row == r) rest(); }).start();
                if (take) done.accept(s, dx > 0);
                return true;
        }
        return swiping;
    }
    private void move(float dx) {
        row.setTranslationX(dx);
        hint.next = dx > 0;
        hint.ready = Math.abs(dx) >= far;
        int gap = ui.dp(3), edge = ui.dp(8);
        if (dx > 0) hint.setBounds(edge, row.getTop() + gap, Math.max(edge, (int) dx), row.getBottom() - gap);
        else hint.setBounds(Math.min(list.getWidth() - edge, list.getWidth() + (int) dx), row.getTop() + gap, list.getWidth() - edge, row.getBottom() - gap);
        list.invalidate();
    }
    private void rest() {
        row.animate().setUpdateListener(null).cancel();
        row.setTranslationX(0);
        row = null;
        swiping = false;
        list.getOverlay().remove(hint);
    }

    /** The coloured space beside a row that is being moved. */
    private final class Hint extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean next, ready;
        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.width() <= 0) return;
            float round = Math.min(ui.dp(16), b.width() / 2f);
            paint.setColor(ready ? Ui.ACCENT : Ui.RAISED);
            c.drawRoundRect(b.left, b.top, b.right, b.bottom, round, round, paint);
            paint.setColor(ready ? Ui.ON_ACCENT : Ui.WHITE);
            paint.setTypeface(ui.semibold);
            paint.setTextSize(ui.dp(13));
            paint.setTextAlign(Paint.Align.CENTER);
            c.save();
            c.clipRect(b);
            float mid = next ? Math.max(b.exactCenterX(), b.left + ui.dp(36)) : Math.min(b.exactCenterX(), b.right - ui.dp(36));
            c.drawText(next ? "Play" : "Add to", mid, b.exactCenterY() - ui.dp(3), paint);
            c.drawText(next ? "next" : "queue", mid, b.exactCenterY() + ui.dp(13), paint);
            c.restore();
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
