package com.flexstereo.app;

import android.graphics.*;

/** Picks a colour from a song's cover that can be read on the dark player. */
final class Tint {
    private Tint() {}

    /** @return 0 when the cover has no clear colour */
    static int of(Bitmap b) {
        if (b == null) return 0;
        if (b.getConfig() != Bitmap.Config.ARGB_8888) b = b.copy(Bitmap.Config.ARGB_8888, false);
        final int n = 48, parts = 24;
        int[] px = new int[n * n];
        Bitmap.createScaledBitmap(b, n, n, true).getPixels(px, 0, n, 0, 0, n, n);
        float[] hsv = new float[3];
        double[] weight = new double[parts], x = new double[parts], y = new double[parts], full = new double[parts];
        double all = 0;
        for (int p : px) {
            Color.colorToHSV(p, hsv);
            double w = hsv[1] * hsv[1] * hsv[2]; // strong, bright colours count most
            if (hsv[1] < 0.2f || hsv[2] < 0.2f) continue;
            int k = (int) (hsv[0] / 360 * parts) % parts;
            double a = Math.toRadians(hsv[0]);
            weight[k] += w; x[k] += w * Math.cos(a); y[k] += w * Math.sin(a); full[k] += w * hsv[1];
            all += w;
        }
        if (all < px.length * 0.015) return 0;
        int best = 0;
        double most = -1;
        for (int k = 0; k < parts; k++) {
            double w = weight[k] + 0.6 * (weight[(k + 1) % parts] + weight[(k + parts - 1) % parts]);
            if (w > most) { most = w; best = k; }
        }
        hsv[0] = (float) ((Math.toDegrees(Math.atan2(y[best], x[best])) + 360) % 360);
        hsv[1] = (float) Math.max(0.35, Math.min(0.62, full[best] / Math.max(1e-9, weight[best])));
        hsv[2] = 0.96f;
        int c = Color.HSVToColor(hsv);
        while (Color.luminance(c) < 0.4f && hsv[1] > 0.1f) { hsv[1] -= 0.04f; c = Color.HSVToColor(hsv); } // blue and purple need to be paler
        return c;
    }
}
