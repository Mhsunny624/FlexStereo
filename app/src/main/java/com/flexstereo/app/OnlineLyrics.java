package com.flexstereo.app;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Looks up lyrics on lrclib.net, a free and open lyrics collection, and keeps what it finds on this phone. */
final class OnlineLyrics {
    private static final String SITE = "https://lrclib.net/api/", AGENT = "FlexStereo/1.0 (https://github.com/Mhsunny624/FlexStereo)";
    private static final String EXTRAS = "(?i)\\s*[(\\[][^)\\]]*\\b(official|video|audio|lyrics?|lyrical|visuali[sz]er|hd|hq|4k|remaster(ed)?|full song|mv|m/v)\\b[^)\\]]*[)\\]]";
    /** Songs that weren't found since the app was opened. */
    private static final Set<String> missing = Collections.synchronizedSet(new HashSet<>());

    /** Title and artist as they are likely to be listed, tidied up for downloaded files. */
    static String[] names(String title, String artist) {
        int bar = title.indexOf(" | ");
        String t = (bar > 0 ? title.substring(0, bar) : title).replace('_', ' ').replaceAll("(?i)\\.(mp3|m4a|flac|ogg|opus|wav|aac)$", "").replaceAll(EXTRAS, "").replaceAll("^\\d{1,3}\\s*[.-]\\s+", "").trim();
        String a = artist.equals("Unknown artist") ? "" : artist.replaceAll("(?i)( - topic|vevo)$", "").trim();
        int dash = t.indexOf(" - ");
        if (dash > 0) {
            String first = t.substring(0, dash).trim(), rest = t.substring(dash + 3).trim();
            if (!rest.isEmpty() && (a.isEmpty() || plain(first).equals(plain(a)))) { a = first; t = rest; }
        }
        return new String[]{t.isEmpty() ? title : t, a};
    }
    private static String plain(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").trim(); }
    private static boolean alike(String a, String b) {
        a = " " + plain(a) + " "; b = " " + plain(b) + " ";
        return a.length() > 2 && b.length() > 2 && (a.contains(b) || b.contains(a));
    }

    /** The best entry for this song, or null. Times only fit a recording of the same length. */
    static JSONObject best(JSONArray all, String title, String artist, double seconds) {
        JSONObject best = null;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            double apart = Math.abs(o.optDouble("duration", 0) - seconds);
            boolean timed = !text(o, "syncedLyrics").isEmpty();
            if (!timed && text(o, "plainLyrics").isEmpty()) continue;
            if (!alike(o.optString("trackName"), title) || !artist.isEmpty() && !alike(o.optString("artistName"), artist)) continue;
            if (apart > (artist.isEmpty() ? 2 : timed ? 3 : 10)) continue;
            double score = apart + (timed ? 0 : 100);
            if (score < least) { least = score; best = o; }
        }
        return best;
    }
    private static String text(JSONObject o, String key) { return o.isNull(key) ? "" : o.optString(key, ""); }

    /** Takes a moment, so call it away from the screen's thread. @return null when nobody has added lyrics for the song */
    static Lyrics find(Context c, Song s) throws IOException {
        String[] n = names(s.title, s.artist);
        String key = n[0] + "\n" + n[1] + "\n" + s.durationMs / 1000;
        File kept = new File(new File(c.getFilesDir(), "lyrics"), UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + ".lrc");
        if (kept.exists()) return Lyrics.parse(new String(java.nio.file.Files.readAllBytes(kept.toPath()), StandardCharsets.UTF_8));
        if (missing.contains(key)) return null;
        try {
            String found = get("search?track_name=" + code(n[0]) + (n[1].isEmpty() ? "" : "&artist_name=" + code(n[1])));
            JSONObject o = best(new JSONArray(found), n[0], n[1], s.durationMs / 1000.0);
            String words = o == null ? "" : text(o, "syncedLyrics");
            if (o != null && words.isEmpty()) words = text(o, "plainLyrics");
            Lyrics l = words.isEmpty() ? null : Lyrics.parse(words);
            if (l == null) { missing.add(key); return null; }
            kept.getParentFile().mkdirs();
            File part = new File(kept.getPath() + ".part");
            try (OutputStream out = new FileOutputStream(part)) { out.write(words.getBytes(StandardCharsets.UTF_8)); }
            part.renameTo(kept);
            return l;
        } catch (JSONException e) { throw new IOException(e); }
    }

    private static String code(String s) throws IOException { return URLEncoder.encode(s, "UTF-8"); }
    private static String get(String path) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(SITE + path).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", AGENT);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int k; (k = in.read(b)) > 0; ) { out.write(b, 0, k); if (out.size() > 4 << 20) throw new IOException("too long"); }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally { h.disconnect(); }
    }
}
