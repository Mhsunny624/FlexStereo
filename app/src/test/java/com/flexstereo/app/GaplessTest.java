package com.flexstereo.app;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;

/** Plays made-up songs through the real player and looks at the sound that comes out. */
@RunWith(RobolectricTestRunner.class)
public class GaplessTest {
    private HostPlayer p;
    private final Map<Long, Integer> rates = new HashMap<>();

    private static Song song(int id, double seconds) {
        Song s = new Song();
        s.id = id; s.title = "Song " + id; s.artist = "A"; s.album = "Album " + id; s.folder = "/Music"; s.durationMs = (long) (seconds * 1000);
        return s;
    }
    /** Every song is a steady level of 1000 times its number, so joins are easy to see. */
    @Before public void setUp() {
        p = new HostPlayer(RuntimeEnvironment.getApplication(), new HostLink("host", x -> { }));
        p.source = new HostPlayer.Source() {
            @Override public HostPlayer.Reader open(Song s, long from) {
                int rate = rates.getOrDefault(s.id, 44100);
                return new HostPlayer.Reader() {
                    long at = from * rate / 1000, time; final long all = s.durationMs * rate / 1000;
                    @Override public short[] next() {
                        int n = (int) Math.min(1152, all - at);
                        if (n <= 0) return null;
                        short[] o = new short[n * 2];
                        Arrays.fill(o, (short) (1000 * s.id));
                        time = at * 1000 / rate; at += n;
                        return o;
                    }
                    @Override public int rate() { return rate; }
                    @Override public long timeMs() { return time; }
                    @Override public long lengthMs() { return s.durationMs; }
                    @Override public void close() { }
                };
            }
            @Override public float gain(Song s) { return s.id == 4 ? 0.5f : 1; }
        };
    }
    @After public void tearDown() { p.close(); }

    private Stream waitFor(long frames) throws Exception {
        for (int i = 0; i < 200; i++) { Stream s = p.stream(); if (s != null && s.buffer.end() >= frames) return s; Thread.sleep(20); }
        throw new AssertionError("nothing played: " + p.error);
    }
    private static float[] sound(Stream s, long from, int n) { float[] o = new float[n]; s.buffer.read(from, o, n, 0); return o; }

    @Test public void noGap() throws Exception {
        p.play(new ArrayList<>(List.of(song(1, 2), song(2, 30))), 0);
        Stream s = waitFor(3 * 44100);
        float[] x = sound(s, 2 * 44100 - 50, 100);
        for (int i = 0; i < 100; i++) assertEquals(i < 50 ? 1000 : 2000, x[i], 0);
        assertEquals(1, p.song().id);
        Thread.sleep(Math.max(0, (s.startNs - System.nanoTime()) / 1_000_000) + 2300);
        p.tick();
        assertEquals(2, p.song().id);
        assertSame(s, p.stream());
        assertTrue(p.positionMs() > 50 && p.positionMs() < 1500);
    }
    @Test public void blends() throws Exception {
        p.crossfade = 1;
        p.play(new ArrayList<>(List.of(song(1, 3), song(2, 30))), 0);
        Stream s = waitFor(4 * 44100);
        assertEquals(1000, sound(s, 2 * 44100 - 10, 1)[0], 0);
        assertEquals((1000 + 2000) * Math.sqrt(0.5), sound(s, 2 * 44100 + 22050, 1)[0], 3);
        assertEquals(2000, sound(s, 3 * 44100 + 10, 1)[0], 0);
        float[] x = sound(s, 2 * 44100 - 100, 44100 + 200);
        for (int i = 1; i < x.length; i++) assertTrue(Math.abs(x[i] - x[i - 1]) < 5);
    }
    @Test public void otherRatesAndLevels() throws Exception {
        rates.put(2L, 48000);
        p.play(new ArrayList<>(List.of(song(1, 1), song(2, 2), song(4, 20))), 0);
        Stream s = waitFor(2 * 44100);
        assertEquals(2000, sound(s, 2 * 44100, 1)[0], 3);
        Thread.sleep(Math.max(0, (s.startNs - System.nanoTime()) / 1_000_000) + 1200);
        p.tick();
        s = waitFor((long) (3.5 * 44100));
        assertEquals(2000, sound(s, (long) (2.99 * 44100), 1)[0], 3);
        assertEquals(2000, sound(s, (long) (3.01 * 44100), 1)[0], 3); // 4000 at half level
    }
    @Test public void changedPlans() throws Exception {
        p.play(new ArrayList<>(List.of(song(1, 3), song(2, 30))), 0);
        Stream s = waitFor(4 * 44100);
        p.add(song(3, 30), true);
        p.tick();
        for (int i = 0; i < 100 && (p.stream() == s || p.stream() == null); i++) Thread.sleep(20);
        Stream t = waitFor(4 * 44100);
        assertNotSame(s, t);
        assertEquals(1, p.song().id);
        assertEquals(3000, sound(t, t.buffer.end() - 10, 1)[0], 0);
    }
    @Test public void stopsAtTheEnd() throws Exception {
        p.play(new ArrayList<>(List.of(song(1, 1))), 0);
        Stream s = waitFor(44100);
        Thread.sleep(Math.max(0, (s.startNs - System.nanoTime()) / 1_000_000) + 1800);
        p.tick();
        assertFalse(p.playing);
    }

    @Test public void resamplesCleanly() {
        for (int[] r : new int[][]{{48000, 44100}, {44100, 48000}, {96000, 44100}, {22050, 44100}}) {
            Resampler c = new Resampler(r[0], r[1]);
            List<Short> out = new ArrayList<>();
            for (int at = 0; at < r[0]; at += 1000) {
                int count = Math.min(1000, r[0] - at);
                short[] in = new short[count * 2];
                for (int i = 0; i < count; i++) in[i * 2] = in[i * 2 + 1] = (short) Math.round(10000 * Math.sin(2 * Math.PI * 1000 * (at + i) / r[0]));
                for (short v : c.run(in)) out.add(v);
            }
            for (short v : c.end()) out.add(v);
            assertEquals(r[1], out.size() / 2, 60);
            double bad = 0; int n = 0;
            for (int i = 2000; i < r[1] - 2000; i++, n++) { double d = out.get(i * 2) - 10000 * Math.sin(2 * Math.PI * 1000 * i / r[1]); bad += d * d; }
            assertTrue(r[0] + " to " + r[1] + ": " + Math.sqrt(bad / n), Math.sqrt(bad / n) < 2);
        }
    }
    @Test public void measuresLoudness() {
        for (int rate : new int[]{44100, 48000}) { // a full-scale 997 Hz tone in both channels is 0 LUFS
            Loudness.Meter m = new Loudness.Meter(rate);
            short[] x = new short[rate * 4 * 2];
            for (int i = 0; i < rate * 4; i++) x[i * 2] = x[i * 2 + 1] = (short) Math.round(3276.7 * Math.sin(2 * Math.PI * 997 * i / rate));
            m.add(x);
            assertEquals(-20, m.lufs(), 0.1);
            assertEquals(2, Loudness.gain(m.lufs(), 0.3), 0.05);
        }
        assertEquals(0.5, Loudness.gain(-8, 1), 0.01);
        assertEquals(1, Loudness.gain(-20, 1), 0);
        assertEquals(1, Loudness.gain(-100, 0), 0);
    }
}
