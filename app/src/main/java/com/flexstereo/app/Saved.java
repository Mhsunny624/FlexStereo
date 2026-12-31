package com.flexstereo.app;

import android.content.*;
import java.util.*;

/** Favourites and recently played songs, kept on this phone. */
final class Saved {
    private static final int RECENT = 20;
    private final SharedPreferences prefs;
    Saved(Context c) { prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    private List<Long> read(String key) {
        List<Long> out = new ArrayList<>();
        for (String s : prefs.getString(key, "").split(",")) if (!s.isEmpty()) out.add(Long.parseLong(s));
        return out;
    }
    private void write(String key, List<Long> ids) {
        StringJoiner j = new StringJoiner(",");
        for (long i : ids) j.add(Long.toString(i));
        prefs.edit().putString(key, j.toString()).apply();
    }
    List<Long> favourites() { return read("favourites"); }
    List<Long> recent() { return read("recent"); }
    boolean isFavourite(long id) { return favourites().contains(id); }
    void toggleFavourite(long id) {
        List<Long> l = favourites();
        if (!l.remove((Long) id)) l.add(0, id);
        write("favourites", l);
    }
    void played(long id) {
        List<Long> l = recent();
        l.remove((Long) id);
        l.add(0, id);
        write("recent", l.subList(0, Math.min(RECENT, l.size())));
    }
}
