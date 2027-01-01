package com.flexstereo.app;

import java.util.*;
import java.util.regex.Pattern;

/** Tidies the names of downloaded songs for the screen. The files stay as they are. */
final class Names {
    private Names() {}
    private static final String LANGUAGES = "hindi|bangla|bengali|punjabi|urdu|tamil|telugu|english|bollywood|assamese|marathi|nepali";
    /** Words that say something about the music itself, and so are kept. */
    private static final Pattern KIND = Pattern.compile("(?iu)\\b(slowed|reverb|remix|mix|cover|live|acoustic|unplugged|reprise|lo-?fi|mashup|instrumental|karaoke|version|edit)\\b");
    private static final Pattern EXTRA = Pattern.compile("(?iu).*\\bofficial\\b.*|.*\\b(lyrical|lyrics?|visuali[sz]er)\\b.*|(full |hd |4k |8k |new |music )*(video|audio|song|mv|m/v|hd|hq|4k|8k|uhd|1080p|720p|320 ?kbps)( song)?( hd| 4k)?"
            + "|(the )?(latest|new|best|top|popular|trending|hit|superhit|romantic|sad|love|full|" + LANGUAGES + ")\\b.*\\b(songs?|hits?|music|album)\\b.*|(19|20)\\d\\d|.*\\b(million|lakh|crore)\\b.*\\bviews?\\b.*");
    private static final Pattern BRACKETS = Pattern.compile("\\s*[(\\[]([^)\\]]*)[)\\]]");

    private static boolean extra(String s) { return EXTRA.matcher(s).matches() && !KIND.matcher(s).find(); }
    static String key(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").trim(); }

    /** The parts of a name between lines, or the underscores that stand for them in file names, without the extras. */
    private static List<String> parts(String s) {
        s = s.replaceAll("(?i)\\.(mp3|m4a|flac|ogg|opus|wav|aac|webm)$", "");
        if (!s.contains(" ")) s = s.replace('_', ' ');
        StringBuffer b = new StringBuffer();
        java.util.regex.Matcher m = BRACKETS.matcher(s);
        while (m.find()) m.appendReplacement(b, extra(m.group(1).trim()) || m.group(1).trim().isEmpty() ? "" : java.util.regex.Matcher.quoteReplacement(m.group()));
        m.appendTail(b);
        List<String> out = new ArrayList<>();
        for (String part : b.toString().split("\\s*[|\\uFF5C\\u2502\\u2016]+\\s*|\\s+_+\\s+|\\s*_+$")) {
            String t = part.replace('_', ' ').replaceAll("\\s+", " ").replaceAll("^[\\s,;:\\u2013-]+|[\\s,;:\\u2013-]+$", "");
            if (!t.isEmpty() && (!extra(t) || out.isEmpty() && s.indexOf(part) == 0 && !t.toLowerCase(Locale.ROOT).contains("official"))) out.add(t); // the first part can be a song called "Video"
        }
        return out;
    }
    private static String artist(String s) {
        List<String> p = parts(s.replaceAll("(?i)( - topic|vevo)$", ""));
        return p.isEmpty() ? "" : String.join(", ", p);
    }
    private static boolean unknown(String s) { return s.isEmpty() || s.equals("Unknown artist"); }

    static void tidy(List<Song> songs) {
        Map<String, String> known = new HashMap<>();
        for (Song s : songs) if (!unknown(s.artist)) { String a = artist(s.artist); if (a.length() > 1) known.putIfAbsent(key(a), a); }
        for (Song s : songs) tidy(s, known);
    }

    /** @param known artists that other songs name, to recognise them in titles */
    static void tidy(Song s, Map<String, String> known) {
        String artist = unknown(s.artist) ? "" : artist(s.artist);
        List<String> parts = parts(s.title.replaceAll("^(0\\d\\s*[.-]|\\d{1,3}\\.)\\s+", ""));
        if (parts.isEmpty()) { if (!artist.isEmpty()) s.artist = artist; return; }
        String title = parts.remove(0), kinds = "";
        int dash = title.indexOf(" - ");
        if (dash > 0) {
            String a = title.substring(0, dash).trim(), b = title.substring(dash + 3).trim();
            if (extra(b)) title = a;
            else if (b.isEmpty() || KIND.matcher(b).find()) { /* "Song - Live" */ }
            else if (!artist.isEmpty()) { if (key(a).equals(key(artist))) title = b; else if (key(b).equals(key(artist))) title = a; }
            else if (known.containsKey(key(b)) && !known.containsKey(key(a))) { title = a; artist = b; }
            else { title = b; artist = a; }
        }
        for (Iterator<String> i = parts.iterator(); i.hasNext(); ) {
            String p = i.next();
            if (!KIND.matcher(p).find()) continue;
            kinds += " (" + p + ")";
            i.remove();
        }
        if (artist.isEmpty()) {
            List<String> found = new ArrayList<>();
            for (String p : parts) if (known.containsKey(key(p))) found.add(p);
            if (found.isEmpty() && parts.size() == 1 && parts.get(0).length() <= 40) found.add(parts.get(0));
            if (!found.isEmpty()) { artist = String.join(", ", found); parts.clear(); }
        } else {
            String by = key(artist);
            parts.removeIf(p -> by.contains(key(p)));
        }
        for (String p : parts) title += " | " + p; // not clear what these are, so they stay
        s.title = title + kinds;
        s.artist = artist.isEmpty() ? "Unknown artist" : artist;
        if (!s.folder.endsWith("/" + s.album)) { String a = String.join(" | ", parts(s.album)); if (!a.isEmpty()) s.album = a; }
    }

    /** The album as a heading, or an empty text when it says nothing new. */
    static String album(Song s) {
        String a = key(s.album);
        if (a.isEmpty() || s.album.equals("Unknown album") || s.folder.endsWith("/" + s.album)) return "";
        String t = key(s.title), by = key(s.artist);
        return t.contains(a) || by.contains(a) || a.contains(t) && a.contains(by) ? "" : s.album;
    }
}
