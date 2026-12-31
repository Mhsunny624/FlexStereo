package com.flexstereo.app;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.io.*;
import java.util.function.Consumer;

/** Works out a song's loudness shape in the background and remembers it. */
final class Waveform {
    static final int BARS = 120;
    private static volatile long wanted;
    private Waveform() {}

    static void load(Context context, Song song, Consumer<float[]> update) {
        long id = song.id;
        wanted = id;
        Context c = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            File f = new File(c.getCacheDir(), "wave-" + id + "-" + song.durationMs);
            float[] bars = read(f);
            if (bars == null) {
                Net.sleep(1500); // let playback start first, and skip songs that are only passed over
                bars = new float[BARS];
                if (wanted != id || !measure(c, song, bars, p -> main.post(() -> { if (wanted == id) update.accept(p); }))) return;
                write(f, bars);
            }
            float[] r = scaled(bars);
            main.post(() -> { if (wanted == id) update.accept(r); });
        }, "waveform");
        t.start();
    }

    private static float[] scaled(float[] b) {
        float max = 1;
        for (float v : b) max = Math.max(max, v);
        float[] r = new float[b.length];
        for (int i = 0; i < b.length; i++) r[i] = b[i] / max;
        return r;
    }

    private static float[] read(File f) {
        if (!f.exists()) return null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            float[] b = new float[BARS];
            for (int i = 0; i < BARS; i++) b[i] = in.readFloat();
            return b;
        } catch (IOException e) { return null; }
    }
    private static void write(File f, float[] b) {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            for (float v : b) out.writeFloat(v);
        } catch (IOException ignored) { }
    }

    private static boolean measure(Context c, Song song, float[] bars, Consumer<float[]> partial) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(c, song.uri, null);
            MediaFormat f = HostPlayer.selectAudio(ex);
            if (f == null || song.durationMs <= 0) return false;
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            codec.configure(f, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MediaFormat of = null;
            boolean fed = false;
            int shown = 0;
            while (wanted == song.id) {
                int i = fed ? -1 : codec.dequeueInputBuffer(5000);
                if (i >= 0) {
                    int n = ex.readSampleData(codec.getInputBuffer(i), 0);
                    if (n < 0) { fed = true; codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); }
                    else { codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o < 0) continue;
                if (of == null) of = codec.getOutputFormat(o);
                if (info.size > 0) {
                    short[] pcm = HostPlayer.stereo(codec.getOutputBuffer(o), info, of);
                    double sum = 0;
                    for (int k = 0; k < pcm.length; k += 8) sum += (double) pcm[k] * pcm[k];
                    int bar = (int) Math.max(0, Math.min(BARS - 1, info.presentationTimeUs / 1000 * BARS / song.durationMs));
                    bars[bar] = Math.max(bars[bar], (float) Math.sqrt(sum / Math.max(1, pcm.length / 8)));
                    if (bar >= shown + 15) { shown = bar; partial.accept(scaled(bars)); }
                }
                codec.releaseOutputBuffer(o, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return true;
            }
        } catch (Exception ignored) {
        } finally { if (codec != null) codec.release(); ex.release(); }
        return false;
    }
}
