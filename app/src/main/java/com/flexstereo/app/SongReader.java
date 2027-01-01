package com.flexstereo.app;

import android.content.Context;
import android.media.*;
import java.io.IOException;

/** Reads a song file as 16-bit stereo, piece by piece. */
final class SongReader implements HostPlayer.Reader {
    private final MediaExtractor ex = new MediaExtractor();
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private MediaCodec codec;
    private MediaFormat out;
    private boolean fed, ended;
    private long time;
    private final long length;

    SongReader(Context c, Song song, long fromMs) throws IOException {
        try {
            ex.setDataSource(c, song.uri, null);
            MediaFormat f = HostPlayer.selectAudio(ex);
            if (f == null) throw new IOException("no audio");
            length = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) / 1000 : song.durationMs;
            if (fromMs > 0) ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            codec.configure(f, null, null, 0);
            codec.start();
        } catch (IOException | RuntimeException e) { close(); throw e instanceof IOException ? (IOException) e : new IOException(e); }
    }

    /** Jumps to another place in the song. */
    void seek(long ms) throws IOException {
        if (out == null) next(); // clearing a decoder that has given nothing yet makes it forget how the song is packed
        ex.seekTo(ms * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
        codec.flush();
        fed = ended = false;
    }

    @Override public short[] next() throws IOException {
        try {
            for (int idle = 0; !ended; ) {
                if (!fed) {
                    int i = codec.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        int n = ex.readSampleData(codec.getInputBuffer(i), 0);
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true; }
                        else { codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) out = codec.getOutputFormat();
                if (o < 0) { if (fed && ++idle > 1000) throw new IOException("the decoder stopped"); continue; }
                if (out == null) out = codec.getOutputFormat();
                short[] pcm = info.size > 0 ? HostPlayer.stereo(codec.getOutputBuffer(o), info, out) : null;
                time = info.presentationTimeUs / 1000;
                ended = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                codec.releaseOutputBuffer(o, false);
                if (pcm != null && pcm.length > 0) return pcm;
            }
            return null;
        } catch (RuntimeException e) { throw new IOException(e); }
    }
    @Override public int rate() { return out.getInteger(MediaFormat.KEY_SAMPLE_RATE); }
    @Override public long timeMs() { return Math.max(0, time); }
    @Override public long lengthMs() { return length; }

    @Override public void close() {
        if (codec != null) { codec.release(); codec = null; }
        ex.release();
    }
}
