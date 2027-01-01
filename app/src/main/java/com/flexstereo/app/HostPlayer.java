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
    private long baseMs, resumeMs;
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
        return baseMs + Math.max(0, (System.nanoTime() - s.startNs) / 1_000_000);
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
        playing = false; test = 0; stream = null; endFrame = -1;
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
        if (!playing || s == null || endFrame < 0) return;
        double frame = (System.nanoTime() - s.startNs) * (double) s.rate / 1e9;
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
        baseMs = fromMs;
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

    private void decode(int e, Song song, long fromMs) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(context, song.uri, null);
            MediaFormat format = selectAudio(ex);
            if (format == null) throw new java.io.IOException("no audio");
            if (fromMs > 0) ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MediaFormat of = null;
            Stream s = null;
            boolean inputDone = false;
            while (e == epoch) {
                if (!inputDone) {
                    int i = codec.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        int n = ex.readSampleData(codec.getInputBuffer(i), 0);
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true; }
                        else { codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) of = codec.getOutputFormat();
                if (o < 0) continue;
                if (of == null) of = codec.getOutputFormat();
                short[] pcm = info.size > 0 ? stereo(codec.getOutputBuffer(o), info, of) : null;
                long time = info.presentationTimeUs / 1000;
                boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                codec.releaseOutputBuffer(o, false);
                if (pcm != null) {
                    if (s == null) {
                        s = open(e, of.getInteger(MediaFormat.KEY_SAMPLE_RATE), Math.max(0, time), song.title);
                        if (s == null) return;
                    }
                    if (!feed(s, pcm, pcm.length / 2)) return;
                }
                if (end) {
                    if (s == null) throw new java.io.IOException("empty");
                    synchronized (this) { if (e == epoch) endFrame = s.buffer.end(); }
                    return;
                }
            }
        } catch (Exception x) {
            synchronized (this) {
                if (e == epoch) { halt(); error = "Can't play \"" + song.title + "\""; }
            }
        } finally {
            if (codec != null) codec.release();
            ex.release();
        }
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
