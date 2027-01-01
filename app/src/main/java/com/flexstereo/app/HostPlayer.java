package com.flexstereo.app;

import android.content.Context;
import android.media.*;
import java.nio.*;
import java.util.*;

/** Decodes songs on the host and feeds the same audio to both phones. */
final class HostPlayer implements AudioOut.Source {
    static final int CLICKS = 1, SIDES = 2, LISTEN = 3;
    static final double QUIETEST = 12;
    private static final long FADE_NS = 20_000_000_000L;
    private final Context context;
    private final HostLink link;
    private volatile Stream stream;
    private volatile int epoch;
    private volatile long endFrame = -1;
    private long resumeMs;
    /** The song being heard, and the one that already follows it in the stream, if any. */
    private Part heard = new Part(null, 0, 0);
    private volatile Part upcoming;
    /** Seconds that songs overlap, and whether all songs are made equally loud. */
    volatile int crossfade;
    volatile boolean evenVolume = true;
    private int lastRate = 44100, test;
    volatile boolean playing;
    volatile String error = "";
    /** Use only while holding this player's lock. */
    final PlayQueue<Song> queue = new PlayQueue<>();
    /** This phone; the others belong to their links. */
    final Phone me = new Phone("host", android.os.Build.MODEL);
    volatile boolean sameVolume = true, matchLoudness = true;
    /** When to stop for the night, in System.nanoTime, or 0. */
    volatile long sleepAt;
    volatile boolean sleepAfterSong, asleep;

    HostPlayer(Context c, HostLink l) { context = c; link = l; }

    @Override public Stream stream() { return stream; }
    @Override public long clockOffsetNs() { return 0; }
    @Override public int channel() { return me.channel; }
    @Override public double delayMs() { return delayOf(me); }
    @Override public float gain() { return gainOf(me); }

    /** This phone first, then the others in the order they joined. */
    List<Phone> phones() {
        List<Phone> out = new ArrayList<>();
        out.add(me);
        for (HostLink.Peer p : link.peers()) if (p.phone != null) out.add(p.phone);
        return out;
    }
    /** Nobody can play early, so everyone waits for the slowest speaker. */
    private double delayOf(Phone x) {
        double first = x.offset;
        for (Phone o : phones()) first = Math.min(first, o.offset);
        return x.offset - first;
    }
    /** Louder speakers come down to the quietest one. */
    private float gainOf(Phone x) {
        if (!matchLoudness || test == LISTEN) return 1;
        double least = x.loud;
        for (Phone o : phones()) least = Math.min(least, o.loud);
        return (float) Math.pow(10, Math.max(-QUIETEST, least - x.loud) / 20);
    }

    void sendSettings() { sendSettings(null); }
    /** @param except a phone that already has the right settings, or null */
    void sendSettings(Phone except) {
        for (HostLink.Peer p : link.peers()) if (p.phone != null && p.phone != except) link.sendSettings(p, p.phone.channel, p.phone.volume, delayOf(p.phone), gainOf(p.phone));
    }

    synchronized Song song() { return queue.current(); }
    synchronized int testMode() { return playing ? test : 0; }

    synchronized long positionMs() {
        Stream s = stream;
        if (!playing || s == null) return resumeMs;
        return heard.baseMs + (long) Math.max(0, (System.nanoTime() - s.startNs) / 1e6 - heard.start * 1000.0 / s.rate);
    }

    synchronized void play(List<Song> list, int start) {
        if (list.isEmpty()) return;
        queue.set(list, start);
        begin(0);
    }
    /** Puts back the last session's queue, without playing. */
    synchronized void restore(List<Song> list, int at, long ms) {
        if (song() != null || list.isEmpty()) return;
        queue.restore(list, at);
        resumeMs = Math.max(0, Math.min(ms, Math.max(0, song().durationMs - 1000)));
    }
    synchronized void setSleep(long minutes, boolean afterSong) {
        boolean fading = sleepAt != 0 && System.nanoTime() > sleepAt - FADE_NS - 7_000_000_000L;
        sleepAt = minutes > 0 ? System.nanoTime() + minutes * 60_000_000_000L : 0;
        sleepAfterSong = afterSong;
        if (fading && playing && test == 0) begin(positionMs()); // replaces sound already faded
    }
    synchronized void jump(int i) { if (queue.jump(i)) begin(0); }
    synchronized void next() { if (queue.next(false)) begin(0); }
    synchronized void previous() {
        if (song() == null) return;
        if (positionMs() < 4000) queue.previous();
        begin(0);
    }
    synchronized void add(Song s, boolean next) { queue.insert(s, next); }

    synchronized void seek(long ms) {
        if (song() == null) return;
        if (playing && test == 0) begin(ms); else resumeMs = ms;
    }

    /** Starts again from the same moment, after a change in how songs are played. */
    synchronized void renew() { if (playing && test == 0) begin(positionMs()); }

    synchronized void toggle() {
        if (playing) pause();
        else if (song() != null) begin(resumeMs);
    }

    synchronized void pause() {
        if (test == 0) resumeMs = positionMs();
        halt();
    }

    private void halt() {
        epoch++;
        playing = false; test = 0; stream = null; endFrame = -1; upcoming = null;
        link.sendStop();
    }

    synchronized void rejoin() {
        sendSettings();
        if (!playing) return;
        if (test == LISTEN) pause(); // the measurement is no longer complete
        else if (test != 0) playTest(test);
        else begin(positionMs());
    }

    synchronized void playTest(int kind) {
        if (test == 0) resumeMs = positionMs();
        halt();
        test = kind; playing = true;
        int e = epoch;
        new Thread(() -> runTest(e, kind), "test").start();
    }

    /** Plays chirps for measuring: each phone gets its own part. */
    synchronized void playListen(boolean same, List<HostLink.Peer> peers) {
        if (test == 0) resumeMs = positionMs();
        halt();
        test = LISTEN; playing = true;
        sendSettings();
        int e = epoch;
        new Thread(() -> {
            Stream s = open(e, SyncMeter.RATE, 0, "Listening to the speakers");
            if (s == null) return;
            int n = peers.size() + 1, size = 4096;
            short[][] parts = new short[n][];
            for (int i = 0; i < n; i++) parts[i] = SyncMeter.pattern(i, n, same);
            int length = parts[0].length / 2;
            for (long frame = 0; s.epoch == epoch; frame += size) {
                while (s.epoch == epoch && frame - (System.nanoTime() - s.startNs) / 1e9 * s.rate > 4.0 * s.rate) Net.sleep(30);
                for (int i = 0; i < n && s.epoch == epoch; i++) {
                    short[] part = new short[size * 2];
                    for (int k = 0; k < size; k++) {
                        int at = (int) ((frame + k) % length) * 2;
                        part[k * 2] = parts[i][at]; part[k * 2 + 1] = parts[i][at + 1];
                    }
                    if (i == 0) s.buffer.write(frame, part, size); else link.sendPcm(peers.get(i - 1), e, frame, part, size);
                }
            }
        }, "listen").start();
    }

    /** Called a few times a second. */
    synchronized void tick() {
        if (sleepAt != 0 && System.nanoTime() >= sleepAt) { if (playing) pause(); asleep = true; return; }
        Stream s = stream;
        if (!playing || s == null || test != 0) return;
        double frame = (System.nanoTime() - s.startNs) * (double) s.rate / 1e9;
        Part next = upcoming;
        if (next != null) {
            if (sleepAfterSong || !next.song.equals(queue.after())) { begin(positionMs()); return; } // the plan has changed since it was read
            if (frame < next.start + longestDelay() * s.rate / 1000) return;
            queue.next(true);
            heard = next;
            upcoming = null;
            return;
        }
        if (endFrame < 0) return;
        if (frame > endFrame + s.rate * (0.4 + longestDelay() / 1000.0)) {
            if (sleepAfterSong) { halt(); resumeMs = 0; queue.next(false); asleep = true; }
            else if (queue.next(true)) begin(0);
            else { halt(); resumeMs = 0; }
        }
    }

    private double longestDelay() { double most = 0; for (Phone x : phones()) most = Math.max(most, delayOf(x)); return most; }

    synchronized void close() { halt(); }

    private void begin(long ms) {
        Song song = song();
        halt();
        playing = true; resumeMs = ms; error = "";
        int e = epoch;
        new Thread(() -> decode(e, song, ms), "decode").start();
    }

    private synchronized Stream open(int e, int rate, long fromMs, String title) {
        if (e != epoch) return null;
        long lead = rate == lastRate ? 800_000_000L : 2_000_000_000L;
        lastRate = rate;
        heard = new Part(song(), 0, fromMs);
        Stream s = new Stream(e, rate, System.nanoTime() + lead, title);
        stream = s;
        link.sendStart(s);
        return s;
    }

    /** Sends audio to both phones, staying at most 6 seconds ahead. */
    private boolean feed(Stream s, short[] pcm, int frames) {
        short[] part = pcm;
        for (int at = 0; at < frames; at += Net.MAX_FRAMES / 2) {
            int n = Math.min(Net.MAX_FRAMES / 2, frames - at);
            if (at > 0 || n < frames) part = Arrays.copyOfRange(pcm, at * 2, (at + n) * 2);
            long frame = s.buffer.end();
            while (s.epoch == epoch && frame - (System.nanoTime() - s.startNs) / 1e9 * s.rate > 6.0 * s.rate) Net.sleep(30);
            if (s.epoch != epoch) return false;
            part = fade(s, frame, part, n);
            s.buffer.write(frame, part, n);
            link.sendPcm(s.epoch, frame, part, n);
        }
        return true;
    }

    private short[] fade(Stream s, long frame, short[] pcm, int n) {
        long end = sleepAt;
        double left = end == 0 ? 1e9 : (end - s.startNs) / 1e9 - frame / (double) s.rate;
        if (left > FADE_NS / 1e9 + 1) return pcm;
        short[] out = new short[n * 2];
        for (int i = 0; i < n; i++) {
            double g = Math.max(0, Math.min(1, (left - i / (double) s.rate) * 1e9 / FADE_NS));
            out[i * 2] = (short) (pcm[i * 2] * g * g);
            out[i * 2 + 1] = (short) (pcm[i * 2 + 1] * g * g);
        }
        return out;
    }

    private void runTest(int e, int kind) {
        int rate = 44100;
        Stream s = open(e, rate, 0, kind == CLICKS ? "Sync clicks" : "Left / right check");
        if (s == null) return;
        short[] loop = new short[rate * 2 * (kind == CLICKS ? 1 : 3)];
        if (kind == CLICKS) { tone(loop, 0, 0, 25, 1500); tone(loop, 1, 0, 25, 1500); }
        else { // one beep on the left, then two on the right
            tone(loop, 0, 0, 300, 500);
            tone(loop, 1, rate * 3 / 2, 180, 800);
            tone(loop, 1, rate * 3 / 2 + rate * 3 / 10, 180, 800);
        }
        while (feed(s, loop, loop.length / 2)) { }
    }

    private static void tone(short[] buf, int ch, int from, int ms, double hz) {
        int n = 441 * ms / 10;
        for (int i = 0; i < n; i++) {
            double env = Math.min(1, Math.min(i, n - i) / 40.0);
            buf[(from + i) * 2 + ch] = (short) (14000 * env * Math.sin(2 * Math.PI * hz * i / 44100));
        }
    }

    /** Plays from this song on, each next song following in the same stream without a break. */
    private void decode(int e, Song song, long fromMs) {
        Stream s = null;
        Reader r = null;
        Tail tail = null; // the end of the last song, still to be mixed into this one
        boolean first = true;
        Song now = song;
        try {
            while (e == epoch) {
                r = source.open(now, fromMs);
                short[] pcm = r.next();
                if (pcm == null) throw new java.io.IOException("empty");
                int rate = r.rate();
                float gain = evenVolume ? source.gain(now) : 1;
                if (first) {
                    s = open(e, Math.max(44100, rate), r.timeMs(), now.title);
                    if (s == null) return;
                } else synchronized (this) {
                    if (e != epoch) return;
                    upcoming = new Part(now, s.buffer.end(), 0);
                }
                Resampler change = rate == s.rate ? null : new Resampler(rate, s.rate);
                int hold = (int) (Math.min(crossfade, r.lengthMs() / 2000.0) * s.rate);
                Held held = new Held();
                while (pcm != null && e == epoch) {
                    if (change != null) pcm = change.run(pcm);
                    if (!pass(s, held, hold, level(pcm, gain), tail)) return;
                    try { pcm = r.next(); }
                    catch (java.io.IOException x) { if (first) throw x; pcm = null; } // damaged near the start of the next one, say
                }
                if (e != epoch) return;
                if (change != null && !pass(s, held, hold, level(change.end(), gain), tail)) return;
                r.close();
                r = null;
                // The song after this can only be chosen once this one is being heard.
                while (e == epoch && upcoming != null) Net.sleep(50);
                Song next;
                synchronized (this) { next = e != epoch || sleepAfterSong ? null : queue.after(); }
                if (next == null || !ready(next)) { finish(e, s, held); return; }
                double seconds = together(now, next) ? 0 : Math.min(crossfade, next.durationMs / 2000.0);
                tail = held.end(s, (int) (seconds * s.rate));
                if (tail == null) return;
                first = false;
                now = next;
                fromMs = 0;
            }
        } catch (Exception x) {
            synchronized (this) {
                if (e != epoch) return;
                if (first) { halt(); error = "Can't play \"" + now.title + "\""; }
                else { upcoming = null; endFrame = s.buffer.end(); } // tried again, and reported, when its turn comes
            }
        } finally { if (r != null) r.close(); }
    }
    /** Songs of one album, in its own order, are often meant to run on. Files without an album get their folder's name from Android. */
    private boolean together(Song a, Song b) {
        return a.equals(b) || !queue.shuffle() && a.album.equals(b.album) && !a.album.equals("Unknown album") && !a.folder.endsWith("/" + a.album);
    }
    /** Checks that a song can be opened before anything is promised. */
    private boolean ready(Song next) {
        try (Reader r = source.open(next, 0)) { return r.next() != null; } catch (Exception e) { return false; }
    }
    private void finish(int e, Stream s, Held held) {
        if (held.end(s, 0) == null) return;
        synchronized (this) { if (e == epoch) endFrame = s.buffer.end(); }
    }
    private boolean pass(Stream s, Held held, int hold, short[] pcm, Tail tail) {
        if (pcm.length == 0) return true;
        if (tail != null) tail.mix(pcm);
        if (hold == 0) return feed(s, pcm, pcm.length / 2);
        return held.add(s, pcm, hold);
    }
    private static short[] level(short[] pcm, float gain) {
        if (gain != 1) for (int i = 0; i < pcm.length; i++) pcm[i] = clip16(pcm[i] * gain);
        return pcm;
    }
    static short clip16(float v) { return (short) Math.max(-32768, Math.min(32767, Math.round(v))); }

    /** The last seconds read, kept back because they may be mixed with the next song. */
    private final class Held {
        private final ArrayDeque<short[]> parts = new ArrayDeque<>();
        private int frames;
        boolean add(Stream s, short[] pcm, int most) {
            parts.add(pcm);
            frames += pcm.length / 2;
            while (frames - parts.peek().length / 2 >= most) {
                short[] p = parts.poll();
                frames -= p.length / 2;
                if (!feed(s, p, p.length / 2)) return false;
            }
            return true;
        }
        /** Sends all but the last frames, which are returned. Null if playback has moved on. */
        Tail end(Stream s, int keep) {
            short[] all = new short[frames * 2];
            int at = 0;
            for (short[] p : parts) { System.arraycopy(p, 0, all, at, p.length); at += p.length; }
            int cut = Math.max(0, frames - keep);
            if (cut > 0 && !feed(s, Arrays.copyOf(all, cut * 2), cut)) return null;
            return new Tail(Arrays.copyOfRange(all, cut * 2, all.length));
        }
    }
    /** The end of a song, getting quieter while the next one gets louder. */
    static final class Tail {
        private final short[] pcm;
        private int at;
        Tail(short[] pcm) { this.pcm = pcm; }
        void mix(short[] into) {
            for (int i = 0; i + 1 < into.length && at < pcm.length; i += 2, at += 2) {
                double t = Math.PI / 2 * at / pcm.length;
                float out = (float) Math.cos(t), in = (float) Math.sin(t);
                into[i] = clip16(into[i] * in + pcm[at] * out);
                into[i + 1] = clip16(into[i + 1] * in + pcm[at + 1] * out);
            }
        }
    }

    /** A song being read, as stereo sound. */
    interface Reader extends AutoCloseable {
        /** @return null at the end */
        short[] next() throws java.io.IOException;
        /** Known once something has been read, like the time of the latest piece. */
        int rate();
        long timeMs();
        long lengthMs();
        @Override void close();
    }
    interface Source {
        Reader open(Song s, long fromMs) throws java.io.IOException;
        float gain(Song s);
    }
    /** Where songs come from. */
    Source source = new Source() {
        @Override public Reader open(Song s, long fromMs) throws java.io.IOException { return new SongReader(context, s, fromMs); }
        @Override public float gain(Song s) { return Loudness.gain(context, s); }
    };

    /** A song's place in the stream. */
    private static final class Part {
        final Song song; final long start, baseMs;
        Part(Song song, long start, long baseMs) { this.song = song; this.start = start; this.baseMs = baseMs; }
    }

    static MediaFormat selectAudio(MediaExtractor ex) {
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) { ex.selectTrack(i); return f; }
        }
        return null;
    }

    static short[] stereo(ByteBuffer b, MediaCodec.BufferInfo info, MediaFormat f) {
        int ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        boolean isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING)
                && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
        ((Buffer) b).position(info.offset);
        ((Buffer) b).limit(info.offset + info.size);
        b.order(ByteOrder.nativeOrder());
        int right = ch > 1 ? 1 : 0;
        int n = info.size / (ch * (isFloat ? 4 : 2));
        short[] out = new short[n * 2];
        if (isFloat) {
            FloatBuffer v = b.asFloatBuffer();
            for (int i = 0; i < n; i++) { out[i * 2] = clip(v.get(i * ch)); out[i * 2 + 1] = clip(v.get(i * ch + right)); }
        } else {
            ShortBuffer v = b.asShortBuffer();
            for (int i = 0; i < n; i++) { out[i * 2] = v.get(i * ch); out[i * 2 + 1] = v.get(i * ch + right); }
        }
        return out;
    }
    private static short clip(float v) { return (short) Math.max(-32768, Math.min(32767, v * 32767)); }
}
