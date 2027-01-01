package com.flexstereo.app;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Shows an update while it downloads and installs. */
final class UpdateBox {
    final AlertDialog dialog;
    private final MainActivity a;
    private final Wavy bar;
    private final Blob blob;
    private final TextView size, percent, note;
    private final Button again;
    private final Runnable loop = new Runnable() {
        @Override public void run() { if (!dialog.isShowing()) return; refresh(); bar.postDelayed(this, 60); }
    };

    UpdateBox(MainActivity a, Ui ui) {
        this.a = a;
        LinearLayout c = ui.column();
        c.setPadding(ui.dp(24), ui.dp(26), ui.dp(24), ui.dp(12));
        blob = new Blob(a, Ui.ACCENT, Ui.RAISED);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ui.dp(84), ui.dp(84));
        l.gravity = Gravity.CENTER_HORIZONTAL;
        c.addView(blob, l);
        TextView name = ui.heading("Updating FlexStereo", 24);
        name.setGravity(Gravity.CENTER);
        c.addView(name, ui.wide(-2, 14));
        LinearLayout versions = ui.line();
        versions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24));
        side.setMargins(ui.dp(10), 0, ui.dp(10), 0);
        versions.addView(version(ui, "Now", Updater.installed(a), Ui.BUTTON, Ui.WHITE));
        versions.addView(ui.image(R.drawable.ic_arrow, 24, Ui.DIM), side);
        versions.addView(version(ui, "New", Updater.available, Ui.ACCENT, Ui.ON_ACCENT));
        c.addView(versions, ui.wide(-2, 12));
        bar = new Wavy(a, Ui.ACCENT, Ui.BUTTON, 0.75f);
        c.addView(bar, ui.wide(26, 18));
        size = ui.text("", 14, Ui.DIM);
        percent = ui.bold(ui.text("", 15, Ui.WHITE));
        LinearLayout row = ui.line();
        row.addView(size, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(percent);
        c.addView(row, ui.wide(-2, 2));
        note = ui.text("", 15, Ui.WHITE);
        c.addView(note, ui.wide(-2, 8));
        again = ui.button("", v -> { if (Updater.stage == Updater.ALLOW) Updater.askToAllow(a); else Updater.install(a); refresh(); });
        c.addView(again, ui.wide(-2, 10));
        TextView hide = ui.bold(ui.text("Hide", 16, Ui.ACCENT));
        hide.setGravity(Gravity.CENTER);
        hide.setMinHeight(ui.dp(48));
        c.addView(hide, ui.wide(-2, 4));
        ScrollView s = new ScrollView(a);
        s.addView(c);
        dialog = new AlertDialog.Builder(a).setView(s).create();
        hide.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        ui.style(dialog);
        refresh();
        bar.post(loop);
    }

    private static TextView version(Ui ui, String what, int number, int color, int words) {
        TextView t = ui.bold(ui.text(what + "  1.0." + number, 15, words));
        t.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
        t.setBackground(ui.round(color, 16));
        return t;
    }
    private static String mb(long bytes) { return String.format(Locale.US, "%.2f", bytes / 1e6); }

    void refresh() {
        int stage = Updater.stage;
        if (stage == Updater.ALLOW && a.getPackageManager().canRequestPackageInstalls()) { Updater.install(a); return; } // back from Android's settings
        boolean stopped = stage == Updater.STOPPED || stage == Updater.ALLOW;
        long total = Updater.total;
        bar.set(stage == Updater.INSTALLING ? 1 : total > 0 ? Updater.done / (float) total : 0);
        float p = bar.shown();
        Ui.put(size, total > 0 ? mb(Math.round(total * (double) p)) + " of " + mb(total) + " MB" : "");
        Ui.put(percent, stopped ? "" : Math.round(p * 100) + "%");
        Ui.show(blob, !stopped);
        Ui.show(bar, !stopped);
        Ui.show((View) size.getParent(), !stopped);
        Ui.put(note, Updater.message);
        Ui.show(again, stopped);
        Ui.put(again, stage == Updater.ALLOW ? "Open settings" : "Try again");
    }
}
