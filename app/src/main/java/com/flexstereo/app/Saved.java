package com.flexstereo.app;

import android.content.*;
import java.util.*;

/** Favourites and recently played songs, kept on this phone. */
final class Saved {
    private static final int RECENT = 20;
    private final SharedPreferences prefs;
    Saved(Context c) { prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE); plays = c.getSharedPreferences("plays", Context.MODE_PRIVATE); }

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
    // The queue from last time
    List<Long> queue() { return read("queue"); }
    long queueSong() { return prefs.getLong("queueSong", -1); }
    long queueMs() { return prefs.getLong("queueMs", 0); }
    void saveQueue(List<Song> songs) {
        List<Long> ids = new ArrayList<>();
        for (Song s : songs) ids.add(s.id);
        write("queue", ids);
    }
    void savePlace(long song, long ms) { prefs.edit().putLong("queueSong", song).putLong("queueMs", ms).apply(); }

    // Playlists, in the order they were made
    Map<String, List<Long>> playlists() {
        Map<String, List<Long>> out = new LinkedHashMap<>();
        try {
            org.json.JSONArray all = new org.json.JSONArray(prefs.getString("playlists", "[]"));
            for (int i = 0; i < all.length(); i++) {
                org.json.JSONObject o = all.getJSONObject(i);
                org.json.JSONArray ids = o.getJSONArray("songs");
                List<Long> l = new ArrayList<>();
                for (int k = 0; k < ids.length(); k++) l.add(ids.getLong(k));
                out.put(o.getString("name"), l);
            }
        } catch (org.json.JSONException ignored) { }
        return out;
    }
    void savePlaylists(Map<String, List<Long>> lists) {
        org.json.JSONArray all = new org.json.JSONArray();
        try {
            for (Map.Entry<String, List<Long>> e : lists.entrySet())
                all.put(new org.json.JSONObject().put("name", e.getKey()).put("songs", new org.json.JSONArray(e.getValue())));
        } catch (org.json.JSONException ignored) { return; }
        prefs.edit().putString("playlists", all.toString()).apply();
    }

    // Equalizer: the current gains, and the person's own presets
    boolean eqOn() { return prefs.getBoolean("eqOn", false); }
    float[] eq() { return gains(prefs.getString("eq", "")); }
    void saveEq(boolean on, float[] g) { prefs.edit().putBoolean("eqOn", on).putString("eq", text(g)).apply(); }
    Map<String, float[]> presets() {
        Map<String, float[]> out = new LinkedHashMap<>();
        for (String l : prefs.getString("presets", "").split("\n")) {
            int t = l.indexOf('\t');
            if (t > 0) out.put(l.substring(0, t), gains(l.substring(t + 1)));
        }
        return out;
    }
    void savePresets(Map<String, float[]> all) {
        StringJoiner j = new StringJoiner("\n");
        for (Map.Entry<String, float[]> e : all.entrySet()) j.add(e.getKey().replaceAll("[\t\n]", " ") + "\t" + text(e.getValue()));
        prefs.edit().putString("presets", j.toString()).apply();
    }
    private static String text(float[] g) { StringJoiner j = new StringJoiner(","); for (float v : g) j.add(Float.toString(v)); return j.toString(); }
    private static float[] gains(String s) {
        float[] g = new float[Equalizer.SIZE];
        String[] p = s.split(",");
        for (int i = 0; i < Math.min(p.length, g.length); i++) if (!p[i].isEmpty()) g[i] = Float.parseFloat(p[i]);
        return g;
    }

    // How often songs were listened to, and when last
    private final SharedPreferences plays;
    /** Counts a song that has really been listened to. */
    void heard(long id) { plays.edit().putString(Long.toString(id), plays(id) + 1 + "," + System.currentTimeMillis()).apply(); }
    private String[] play(long id) { return plays.getString(Long.toString(id), "0,0").split(","); }
    int plays(long id) { return Integer.parseInt(play(id)[0]); }
    /** In ms since 1970, or 0 for never. */
    long lastHeard(long id) { return Long.parseLong(play(id)[1]); }

    void played(long id) {
        List<Long> l = recent();
        l.remove((Long) id);
        l.add(0, id);
        write("recent", l.subList(0, Math.min(RECENT, l.size())));
    }
}
