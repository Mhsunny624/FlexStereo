package com.flexstereo.app;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.RemoteViews;

/** Home screen widget: the song, its cover and the main buttons. */
public final class Widget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        StereoService s = StereoService.instance;
        if (s != null && s.player != null) s.refreshWidget();
        else m.updateAppWidget(ids, views(c, null, null, false, false));
    }

    static void update(Context c, Song s, Bitmap art, boolean playing) { update(c, s, art, playing, true); }
    static void update(Context c, Song s, Bitmap art, boolean playing, boolean running) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        ComponentName me = new ComponentName(c, Widget.class);
        int[] ids = m.getAppWidgetIds(me);
        if (ids != null && ids.length > 0) m.updateAppWidget(me, views(c, s, art, playing, running));
    }

    private static RemoteViews views(Context c, Song s, Bitmap art, boolean playing, boolean running) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setTextViewText(R.id.title, s == null ? "FlexStereo" : s.title);
        v.setTextViewText(R.id.artist, s == null ? "Tap to open" : running ? s.artist : "Tap to continue");
        if (art != null) v.setImageViewBitmap(R.id.art, Bitmap.createScaledBitmap(art, 240, 240 * art.getHeight() / art.getWidth(), true));
        else v.setImageViewResource(R.id.art, R.drawable.ic_app);
        v.setImageViewResource(R.id.play, playing ? R.drawable.ic_pause : R.drawable.ic_play);
        v.setContentDescription(R.id.play, playing ? "Pause" : "Play");
        PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.root, open);
        v.setOnClickPendingIntent(R.id.play, running ? action(c, "toggle") : open);
        v.setOnClickPendingIntent(R.id.next, running ? action(c, "next") : open);
        v.setOnClickPendingIntent(R.id.previous, running ? action(c, "previous") : open);
        int buttons = running && s != null ? View.VISIBLE : View.GONE;
        v.setViewVisibility(R.id.next, buttons);
        v.setViewVisibility(R.id.previous, buttons);
        return v;
    }
    private static PendingIntent action(Context c, String name) {
        return PendingIntent.getService(c, 0, new Intent(c, StereoService.class).setAction(name), PendingIntent.FLAG_IMMUTABLE);
    }
}
