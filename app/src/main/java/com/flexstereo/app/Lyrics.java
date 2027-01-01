package com.flexstereo.app;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;

/** Lyrics stored inside a song file (MP3, M4A or FLAC), with times when the file has them. */
final class Lyrics {
    static final class Line { final long ms; final String text; Line(long ms, String text) { this.ms = ms; this.text = text; } }
    private static final int MAX = 1 << 20;
    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    final List<Line> lines;
    final boolean timed;

    private Lyrics(List<Line> lines, boolean timed) { this.lines = lines; this.timed = timed; }

    /** @return null when the file has no lyrics */
    static Lyrics read(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(new BufferedInputStream(in, 65536));
        byte[] h = new byte[12];
        d.mark(16);
        try { d.readFully(h); } catch (EOFException e) { return null; }
        d.reset();
        String start = new String(h, StandardCharsets.ISO_8859_1);
        try {
            if (start.startsWith("ID3")) return id3(d);
            if (start.startsWith("fLaC")) return flac(d);
            if (start.startsWith("ftyp", 4)) return mp4(d, Long.MAX_VALUE, 0);
        } catch (EOFException ignored) { }
        return null;
    }

    static Lyrics parse(String text) {
        List<Line> timed = new ArrayList<>(), plain = new ArrayList<>();
        for (String raw : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            Matcher m = TIME.matcher(raw);
            List<Long> at = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                String f = m.group(3) == null ? "0" : m.group(3);
                long part = Long.parseLong(f) * (f.length() == 1 ? 100 : f.length() == 2 ? 10 : 1);
                at.add(Long.parseLong(m.group(1)) * 60000 + Long.parseLong(m.group(2)) * 1000 + part);
                end = m.end();
            }
            String words = raw.substring(end).trim();
            for (long t : at) timed.add(new Line(t, words));
            if (at.isEmpty() && !words.matches("\\[[a-zA-Z]+:.*]")) plain.add(new Line(-1, words));
        }
        if (!timed.isEmpty()) { timed.sort(Comparator.comparingLong(l -> l.ms)); return new Lyrics(timed, true); }
        while (!plain.isEmpty() && plain.get(plain.size() - 1).text.isEmpty()) plain.remove(plain.size() - 1);
        return plain.isEmpty() ? null : new Lyrics(plain, false);
    }

    /** The line being sung, or -1. */
    int at(long ms) {
        int i = -1;
        if (timed) while (i + 1 < lines.size() && lines.get(i + 1).ms <= ms) i++;
        return i;
    }

    private static void skip(DataInputStream d, long n) throws IOException {
        while (n > 0) { long k = d.skip(n); if (k <= 0) { d.readByte(); k = 1; } n -= k; }
    }
    private static byte[] bytes(DataInputStream d, long n) throws IOException {
        if (n < 0 || n > MAX) throw new EOFException();
        byte[] b = new byte[(int) n];
        d.readFully(b);
        return b;
    }
    private static int safe(int v) { return (v & 0x7f) | (v >> 8 & 0x7f) << 7 | (v >> 16 & 0x7f) << 14 | (v >> 24 & 0x7f) << 21; }

    private static Lyrics id3(DataInputStream d) throws IOException {
        d.skipBytes(3);
        int version = d.readUnsignedByte();
        d.readByte();
        int flags = d.readUnsignedByte();
        long left = safe(d.readInt());
        boolean old = version == 2;
        if ((flags & 0x40) != 0 && !old) {
            int size = d.readInt();
            int rest = version == 4 ? safe(size) - 4 : size;
            skip(d, rest);
            left -= rest + 4;
        }
        Lyrics plain = null;
        int head = old ? 6 : 10;
        while (left > head) {
            byte[] id = bytes(d, old ? 3 : 4);
            if (id[0] == 0) break;
            long size;
            int format = 0;
            if (old) size = d.readUnsignedByte() << 16 | d.readUnsignedShort();
            else { int s = d.readInt(); size = version == 4 ? safe(s) : s; format = d.readUnsignedShort(); }
            left -= head + size;
            String name = new String(id, StandardCharsets.ISO_8859_1);
            boolean words = name.equals("USLT") || name.equals("ULT"), synced = name.equals("SYLT") || name.equals("SLT");
            if (!(words || synced) || size > MAX || size < 5 || (format & 0x0c) != 0) { skip(d, size); continue; }
            byte[] b = bytes(d, size);
            if (version == 4 && (format & 1) != 0) b = Arrays.copyOfRange(b, 4, b.length);
            int enc = b[0];
            if (words) {
                int p = after(b, 4, enc);
                Lyrics l = parse(text(b, p, b.length, enc));
                if (l != null && l.timed) return l;
                if (plain == null) plain = l;
            } else if (b.length > 6 && b[4] == 2) { // times in milliseconds
                StringBuilder all = new StringBuilder();
                for (int p = after(b, 6, enc); p < b.length; ) {
                    int q = after(b, p, enc);
                    if (q + 4 > b.length) break;
                    long ms = (b[q] & 255L) << 24 | (b[q + 1] & 255) << 16 | (b[q + 2] & 255) << 8 | b[q + 3] & 255;
                    String t = text(b, p, q, enc);
                    all.append(String.format(Locale.US, "%s[%02d:%02d.%03d]%s", all.length() == 0 ? "" : "\n", ms / 60000, ms / 1000 % 60, ms % 1000, t.replace("\n", "")));
                    p = q + 4;
                }
                Lyrics l = parse(all.toString());
                if (l != null) return l;
            }
        }
        return plain;
    }

    /** Position just past the zero that ends the text at p. */
    private static int after(byte[] b, int p, int enc) {
        boolean wide = enc == 1 || enc == 2;
        for (; p < b.length; p += wide ? 2 : 1) if (b[p] == 0 && (!wide || p + 1 < b.length && b[p + 1] == 0)) return p + (wide ? 2 : 1);
        return b.length;
    }
    private static String text(byte[] b, int from, int to, int enc) {
        Charset c = enc == 0 ? StandardCharsets.ISO_8859_1 : enc == 3 ? StandardCharsets.UTF_8 : enc == 2 ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_16LE;
        if (enc == 1 && to - from >= 2) {
            if (b[from] == (byte) 0xFE && b[from + 1] == (byte) 0xFF) { c = StandardCharsets.UTF_16BE; from += 2; }
            else if (b[from] == (byte) 0xFF && b[from + 1] == (byte) 0xFE) from += 2;
        }
        return new String(b, from, Math.max(0, to - from), c).replace("\0", "");
    }

    private static Lyrics flac(DataInputStream d) throws IOException {
        d.skipBytes(4);
        while (true) {
            int head = d.readInt(), type = head >> 24 & 0x7f, size = head & 0xffffff;
            if (type == 4 && size <= MAX) {
                byte[] b = bytes(d, size);
                int p = 4 + le(b, 0), n = le(b, p);
                p += 4;
                Lyrics best = null;
                for (int i = 0; i < n && p + 4 <= b.length; i++) {
                    int len = le(b, p);
                    if (len < 0 || p + 4 + len > b.length) break;
                    String s = new String(b, p + 4, len, StandardCharsets.UTF_8);
                    p += 4 + len;
                    int eq = s.indexOf('=');
                    String key = eq < 0 ? "" : s.substring(0, eq).toUpperCase(Locale.ROOT);
                    if (key.equals("LYRICS") || key.equals("UNSYNCEDLYRICS") || key.equals("SYNCEDLYRICS")) {
                        Lyrics l = parse(s.substring(eq + 1));
                        if (l != null && (best == null || l.timed)) best = l;
                    }
                }
                return best;
            }
            skip(d, size);
            if (head < 0) return null;
        }
    }
    private static int le(byte[] b, int p) throws IOException {
        if (p < 0 || p + 4 > b.length) throw new EOFException();
        return b[p] & 255 | (b[p + 1] & 255) << 8 | (b[p + 2] & 255) << 16 | b[p + 3] << 24;
    }

    private static Lyrics mp4(DataInputStream d, long left, int depth) throws IOException {
        while (left >= 8) {
            long size = d.readInt() & 0xffffffffL;
            String name = new String(bytes(d, 4), StandardCharsets.ISO_8859_1);
            long head = 8;
            if (size == 1) { size = d.readLong(); head = 16; }
            if (size == 0) size = left;
            if (size < head) return null;
            long body = size - head;
            left -= size;
            if (name.equals("moov") || name.equals("udta") || name.equals("ilst") || name.equals("meta") || name.equals("\u00a9lyr")) {
                if (name.equals("meta")) { d.readInt(); body -= 4; }
                if (depth > 6) return null;
                Lyrics l = mp4(d, body, depth + 1);
                if (l != null) return l;
            } else if (name.equals("data") && depth == 5 && body > 8) {
                if (body > MAX) return null;
                byte[] b = bytes(d, body);
                return parse(new String(b, 8, b.length - 8, StandardCharsets.UTF_8));
            } else skip(d, body);
        }
        return null;
    }
}
