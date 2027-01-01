package com.flexstereo.app;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore.Audio.Media;
import java.util.*;

final class Song {
    long id, durationMs, added;
    Uri uri;
    String title, artist, album, folder;

    @Override public boolean equals(Object o) { return o instanceof Song && ((Song) o).id == id; }
    @Override public int hashCode() { return Long.hashCode(id); }

    private static String or(String s, String other) { return s == null || s.isEmpty() || s.equals("<unknown>") ? other : s; }

    static List<Song> loadAll(Context c) {
        List<Song> out = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(Media.EXTERNAL_CONTENT_URI,
                new String[]{Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.DURATION, Media.DATE_ADDED, Media.DATA},
                Media.IS_MUSIC + "!=0 OR " + Media.DATA + " LIKE '%/Download/%'", null, null)) {
            while (q != null && q.moveToNext()) {
                Song s = new Song();
                s.id = q.getLong(0);
                s.uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, s.id);
                s.title = or(q.getString(1), "Unknown title");
                s.artist = or(q.getString(2), "Unknown artist");
                s.album = or(q.getString(3), "Unknown album");
                s.durationMs = q.getLong(4);
                s.added = q.getLong(5);
                String path = or(q.getString(6), "");
                int end = path.lastIndexOf('/');
                s.folder = end > 0 ? path.substring(0, end) : "Music";
                out.add(s);
            }
        } catch (RuntimeException ignored) { }
        Names.tidy(out);
        return out;
    }
}
