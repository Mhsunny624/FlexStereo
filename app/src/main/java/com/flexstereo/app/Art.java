package com.flexstereo.app;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.os.*;
import android.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Loads and caches album art. */
final class Art {
    private static final Bitmap NONE = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(32 << 20) {
        @Override protected int sizeOf(String k, Bitmap b) { return Math.max(64, b.getByteCount()); }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private Art() {}

    /** Calls back on the main thread, with null when the song has no art. */
    static void load(Context context, Song s, int px, Consumer<Bitmap> done) {
        String key = s.id + ":" + px;
        Bitmap hit = CACHE.get(key);
        if (hit != null) { done.accept(hit == NONE ? null : hit); return; }
        Context c = context.getApplicationContext();
        POOL.execute(() -> {
            Bitmap b = CACHE.get(key);
            if (b == null) {
                b = px > 400 ? embedded(c, s, px) : thumbnail(c, s, px);
                if (b == null) b = px > 400 ? thumbnail(c, s, px) : Build.VERSION.SDK_INT < 29 ? embedded(c, s, px) : null;
                CACHE.put(key, b == null ? NONE : b);
            }
            Bitmap r = b == NONE ? null : b;
            MAIN.post(() -> done.accept(r));
        });
    }

    private static Bitmap thumbnail(Context c, Song s, int px) {
        if (Build.VERSION.SDK_INT < 29) return null;
        try { return c.getContentResolver().loadThumbnail(s.uri, new Size(px, px), null); }
        catch (java.io.IOException | RuntimeException e) { return null; }
    }

    private static Bitmap embedded(Context c, Song s, int px) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, s.uri);
            byte[] d = r.getEmbeddedPicture();
            if (d == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            o.inSampleSize = 1;
            while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= px) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o);
        } catch (RuntimeException e) { return null; }
        finally { try { r.release(); } catch (Exception ignored) { } }
    }

    /** A dark background colour that suits the picture. */
    static int tint(Bitmap b) {
        if (b == null) return 0xFF24403D;
        if (b.getConfig() == null || Build.VERSION.SDK_INT >= 26 && b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
        Bitmap t = Bitmap.createScaledBitmap(b, 12, 12, true);
        float[] hsv = new float[3];
        double r = 0, g = 0, bl = 0, w = 0;
        for (int i = 0; i < 144; i++) {
            int c = t.getPixel(i % 12, i / 12);
            Color.colorToHSV(c, hsv);
            double k = 0.05 + hsv[1] * hsv[2];
            r += k * Color.red(c); g += k * Color.green(c); bl += k * Color.blue(c); w += k;
        }
        Color.colorToHSV(Color.rgb((int) (r / w), (int) (g / w), (int) (bl / w)), hsv);
        hsv[1] = Math.min(hsv[1], 0.65f);
        hsv[2] = 0.36f;
        return Color.HSVToColor(hsv);
    }
}
