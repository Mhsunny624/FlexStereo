package com.flexstereo.app;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Finds newer builds on the GitHub releases page and installs them when asked. */
public final class Updater extends BroadcastReceiver {
    private static final String REPO = "Mhsunny624/FlexStereo";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/tags/latest";
    private static final String APK = "https://github.com/" + REPO + "/releases/download/latest/FlexStereo.apk";
    static volatile String message = "";
    static volatile int available;
    static volatile boolean busy;
    /** What an update is doing, for UpdateBox. */
    static final int IDLE = 0, DOWNLOADING = 1, INSTALLING = 2, STOPPED = 3, ALLOW = 4;
    static volatile int stage;
    static volatile long done, total;
    /** The download takes a moment or less; leave time to see what is happening. */
    private static final long LEAST_MS = 1800;

    static int installed(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return 0; }
    }

    private static long lastCheck;
    /** Checks now and then, when the app is opened. */
    static void checkSometimes(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (available > 0 || lastCheck != 0 && now - lastCheck < 20 * 60_000) return;
        lastCheck = now;
        check(c);
    }

    static synchronized void check(Context context) {
        if (busy) return;
        busy = true;
        message = "Checking for updates…";
        Context c = context.getApplicationContext();
        new Thread(() -> {
            try {
                // The release is named "FlexStereo 1.0.<build number>".
                String name = new JSONObject(new String(get(API, false), StandardCharsets.UTF_8)).getString("name");
                int latest = Integer.parseInt(name.substring(name.lastIndexOf('.') + 1).trim());
                boolean newer = latest > installed(c);
                available = newer ? latest : 0;
                message = newer ? "Version 1.0." + latest + " is ready. Update both phones." : "Up to date";
            } catch (Exception e) { message = "Couldn't check for updates"; }
            busy = false;
        }, "update-check").start();
    }

    static synchronized void install(Context context) {
        if (busy) return;
        Context c = context.getApplicationContext();
        if (!c.getPackageManager().canRequestPackageInstalls()) {
            message = "Allow FlexStereo to install apps, then come back here.";
            stage = ALLOW;
            return;
        }
        busy = true;
        message = "Downloading…";
        done = total = 0;
        stage = DOWNLOADING;
        new Thread(() -> {
            try {
                long began = SystemClock.elapsedRealtime();
                byte[] apk = get(APK, true);
                SystemClock.sleep(Math.max(0, LEAST_MS - (SystemClock.elapsedRealtime() - began)));
                message = "Installing…";
                stage = INSTALLING;
                PackageInstaller pi = c.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(c.getPackageName());
                if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                int id = pi.createSession(p);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    try (OutputStream o = s.openWrite("app", 0, apk.length)) { o.write(apk); s.fsync(o); }
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Updater.class), flags).getIntentSender());
                }
            } catch (Exception e) { message = "Update failed. Check the internet connection and try again."; stage = STOPPED; }
            busy = false;
        }, "update").start();
    }

    static void askToAllow(Context c) {
        c.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName())));
    }

    /** Android reports the install result here. After a success the app has already been replaced. */
    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            message = "Confirm the update on screen";
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) { message = "Update cancelled"; stage = STOPPED; }
        else if (status != PackageInstaller.STATUS_SUCCESS) { message = "Update failed: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE); stage = STOPPED; }
    }

    private static byte[] get(String url, boolean count) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(20000);
        h.setUseCaches(false);
        if (count) h.setRequestProperty("Accept-Encoding", "identity"); // so the size is known
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            if (count) total = Math.max(0, h.getContentLengthLong());
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) { out.write(b, 0, n); if (count) done = out.size(); }
                return out.toByteArray();
            }
        } finally { h.disconnect(); }
    }
}
