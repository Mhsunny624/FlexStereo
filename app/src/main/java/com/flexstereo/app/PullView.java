package com.flexstereo.app;

import android.content.Context;
import android.view.*;
import android.widget.*;

/** Pull down at the top of a list to refresh it. */
final class PullView extends FrameLayout {
    interface Scrolling { View get(); }
    private final ProgressBar wheel;
    private final Runnable refresh;
    private final Scrolling child;
    private final int slop, full;
    private float x, y;
    private boolean pulling, busy;

    PullView(Ui ui, Scrolling child, Runnable refresh) {
        super(ui.c);
        this.child = child;
        this.refresh = refresh;
        slop = ViewConfiguration.get(ui.c).getScaledTouchSlop();
        full = ui.dp(72);
        wheel = new ProgressBar(ui.c);
        wheel.setIndeterminate(true);
        wheel.setPadding(ui.dp(9), ui.dp(9), ui.dp(9), ui.dp(9));
        wheel.setBackground(ui.round(Ui.RAISED, 22));
        wheel.setContentDescription("Refreshing songs");
        wheel.setVisibility(GONE);
        addView(wheel, new LayoutParams(ui.dp(44), ui.dp(44), Gravity.CENTER_HORIZONTAL));
    }
    /** Call once the other views have been added. */
    void ready() { wheel.bringToFront(); }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getX(); y = e.getY(); pulling = false; }
        else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !busy && !pulling) {
            float dy = e.getY() - y;
            View v = child.get();
            if (dy > slop && dy > 1.5f * Math.abs(e.getX() - x) && v != null && !v.canScrollVertically(-1)) { pulling = true; y = e.getY(); wheel.setVisibility(VISIBLE); }
        }
        return pulling;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!pulling) return e.getActionMasked() == MotionEvent.ACTION_DOWN;
        float pull = Math.max(0, Math.min(full * 1.5f, (e.getY() - y) * 0.5f));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: place(pull); return true;
            case MotionEvent.ACTION_UP:
                pulling = false;
                if (pull >= full) { busy = true; Ui.tick(this); wheel.animate().translationY(full * 0.5f).setDuration(150).start(); refresh.run(); }
                else done();
                return true;
            case MotionEvent.ACTION_CANCEL: pulling = false; done(); return true;
        }
        return true;
    }
    private void place(float pull) { wheel.setTranslationY(pull - wheel.getHeight()); wheel.setAlpha(Math.min(1, pull / full)); }

    void done() {
        busy = false;
        wheel.animate().alpha(0).translationY(-wheel.getHeight()).setDuration(180).withEndAction(() -> { if (!busy && !pulling) wheel.setVisibility(GONE); }).start();
    }
}
