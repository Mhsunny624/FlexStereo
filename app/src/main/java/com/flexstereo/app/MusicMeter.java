package com.flexstereo.app;

/**
 * Finds how far apart two speakers are while music plays. One plays the left and one the right side, so wherever
 * the two sides differ, the microphone's recording shows which speaker was heard when.
 */
final class MusicMeter {
    /** Samples per second used here, and how many more there are in the microphone's sound. */
    static final int RATE = 14700, STEP = 3;
    /** Seconds the sound may reach the microphone after, or before, it was expected. */
    static final double LATEST = 1.2, EARLIEST = 0.3;
    private static final int SIZE = 8192, REACH = RATE * 80 / 1000, LOW = 250, HIGH = 5500;

    static final class Result {
        static final int FINE = 0, NOTHING = 1, SAME = 2, UNSURE = 3;
        int problem;
        /** How much later the second speaker is heard, in ms. */
        double late;
        /** How clearly each speaker stood out. */
        final double[] clear = new double[2];
        /** How much of the two sides is different, 0 to 1. */
        double apart;
    }
    private MusicMeter() {}

    /**
     * @param mic what was heard
     * @param a   what the first speaker was sent, starting LATEST seconds before the recording and ending EARLIEST after it
     * @param b   the same for the second speaker
     */
    static Result measure(float[] mic, float[] a, float[] b) {
        Result r = new Result();
        double power = 0;
        for (float v : mic) power += v * v;
        int shift = coarse(mic, a, b);
        if (power / mic.length < 4 || shift < 0) { r.problem = Result.NOTHING; return r; }
        int turns = (mic.length - SIZE) / (SIZE / 2) + 1;
        double[][][] tones = tones(mic, a, b, shift, turns);
        steady(tones);
        double[] all = between(tones, 0, turns, r);
        if (r.apart < 0.004) { r.problem = Result.SAME; return r; }
        Result no = new Result();
        double[] x = between(tones, 0, turns / 2, no), y = between(tones, turns / 2, turns, no);
        r.late = (all[1] - all[0]) * 1000 / RATE;
        double first = (x[1] - x[0]) * 1000 / RATE, second = (y[1] - y[0]) * 1000 / RATE;
        if (Math.min(r.clear[0], r.clear[1]) < 5 || Math.abs(first - r.late) > 1.5 || Math.abs(second - r.late) > 1.5) r.problem = Result.UNSURE;
        return r;
    }

    /** Copies what one speaker was sent out of the stream. Sample 0 was due at fromNs on the host's clock. */
    static void copy(Stream s, long fromNs, int channel, float[] out, int from, int to) {
        int count = to - from;
        if (count <= 0) return;
        double each = s.rate / (double) (RATE * STEP), first = (fromNs - s.startNs) * (double) s.rate / 1e9 + (double) from * STEP * each;
        long start = (long) Math.floor(first);
        float[] x = new float[(int) Math.ceil(count * STEP * each) + 3];
        s.buffer.read(start, x, x.length, channel);
        for (int i = 0; i < count; i++) {
            float sum = 0;
            for (int j = 0; j < STEP; j++) {
                double p = first - start + (i * STEP + j) * each;
                int k = (int) p;
                sum += x[k] + (x[k + 1] - x[k]) * (float) (p - k);
            }
            out[from + i] = sum / STEP;
        }
    }

    /** Where in the sent sound the recording starts, going by the louder speaker, or -1. */
    private static int coarse(float[] mic, float[] a, float[] b) {
        int n = Integer.highestOneBit(a.length + mic.length) * 2, span = a.length - mic.length;
        double[] best = new double[span];
        double[] mr = new double[n], mi = new double[n];
        for (int i = 0; i < mic.length; i++) mr[i] = mic[i];
        fft(mr, mi, false);
        for (float[] s : new float[][]{a, b}) {
            double[] xr = new double[n], xi = new double[n];
            for (int i = 0; i < s.length; i++) xr[i] = s[i];
            fft(xr, xi, false);
            for (int k = 0; k < n; k++) {
                double f = (double) k * RATE / n;
                double re = xr[k] * mr[k] + xi[k] * mi[k], im = xi[k] * mr[k] - xr[k] * mi[k], size = Math.sqrt(re * re + im * im);
                double g = f > LOW && f < HIGH && size > 0 ? 1 / size : 0;
                xr[k] = re * g; xi[k] = im * g;
            }
            fft(xr, xi, true);
            for (int i = 0; i < span; i++) best[i] += xr[i] * xr[i] + xi[i] * xi[i];
        }
        int top = 0;
        double mean = 0;
        for (int i = 0; i < span; i++) { mean += best[i] / span; if (best[i] > best[top]) top = i; }
        return best[top] > 12 * mean ? top : -1;
    }

    /** The tones in each turn of half a second: recording, first and second side, each as two parts. */
    private static double[][][] tones(float[] mic, float[] a, float[] b, int shift, int turns) {
        double[][][] out = new double[turns][6][SIZE];
        for (int t = 0; t < turns; t++) {
            int at = t * SIZE / 2;
            double[][] o = out[t];
            for (int i = 0; i < SIZE; i++) {
                double w = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / SIZE);
                int k = at + i + shift;
                o[0][i] = mic[at + i] * w; o[2][i] = k < a.length ? a[k] * w : 0; o[4][i] = k < b.length ? b[k] * w : 0;
            }
            for (int s = 0; s < 6; s += 2) fft(o[s], o[s + 1], false);
        }
        return out;
    }

    /** The microphone's clock can run slightly fast or slow. Finds by how much, and takes that out. */
    private static void steady(double[][][] tones) {
        int half = SIZE / 2, first = LOW * SIZE / RATE, last = HIGH * SIZE / RATE;
        double best = -1, most = 0;
        for (int step = -20; step <= 20; step++) {
            double slip = step * 5e-6 * half, fit = 0; // samples in each turn
            for (int k = first; k < last; k += 3) for (int s = 2; s < 6; s += 2) {
                double re = 0, im = 0, x = 1e-9, y = 1e-9;
                for (int t = 0; t < tones.length; t++) {
                    double[][] o = tones[t];
                    double turn = 2 * Math.PI * k / SIZE * slip * t, c = Math.cos(turn), n = Math.sin(turn);
                    double pr = o[0][k] * o[s][k] + o[1][k] * o[s + 1][k], pi = o[1][k] * o[s][k] - o[0][k] * o[s + 1][k];
                    re += pr * c - pi * n; im += pr * n + pi * c;
                    x += o[0][k] * o[0][k] + o[1][k] * o[1][k]; y += o[s][k] * o[s][k] + o[s + 1][k] * o[s + 1][k];
                }
                fit += (re * re + im * im) / (x * y);
            }
            if (fit > most) { most = fit; best = slip; }
        }
        double middle = (tones.length - 1) / 2.0;
        for (int t = 0; t < tones.length; t++) for (int k = first; k <= last + 1; k++) {
            double turn = 2 * Math.PI * k / SIZE * best * (t - middle), c = Math.cos(turn), n = Math.sin(turn), re = tones[t][0][k], im = tones[t][1][k];
            tones[t][0][k] = re * c - im * n; tones[t][1][k] = re * n + im * c;
        }
    }

    /** When each speaker is heard, in samples from the expected moment. Works out both paths to the microphone at once. */
    private static double[] between(double[][][] tones, int from, int to, Result r) {
        int half = SIZE / 2;
        double[] aa = new double[half], bb = new double[half], xx = new double[half], abr = new double[half], abi = new double[half];
        double[] xar = new double[half], xai = new double[half], xbr = new double[half], xbi = new double[half];
        for (int t = from; t < to; t++) {
            double[] mr = tones[t][0], mi = tones[t][1], ar = tones[t][2], ai = tones[t][3], br = tones[t][4], bi = tones[t][5];
            for (int k = 1; k < half; k++) {
                aa[k] += ar[k] * ar[k] + ai[k] * ai[k]; bb[k] += br[k] * br[k] + bi[k] * bi[k]; xx[k] += mr[k] * mr[k] + mi[k] * mi[k];
                abr[k] += ar[k] * br[k] + ai[k] * bi[k]; abi[k] += ai[k] * br[k] - ar[k] * bi[k]; // a times b turned back
                xar[k] += mr[k] * ar[k] + mi[k] * ai[k]; xai[k] += mi[k] * ar[k] - mr[k] * ai[k];
                xbr[k] += mr[k] * br[k] + mi[k] * bi[k]; xbi[k] += mi[k] * br[k] - mr[k] * bi[k];
            }
        }
        double[][] re = new double[2][SIZE], im = new double[2][SIZE];
        double different = 0, whole = 0;
        int n = to - from;
        for (int k = 1; k < half; k++) {
            double f = (double) k * RATE / SIZE;
            if (f < LOW || f > HIGH) continue;
            double soft = 1e-4 * (aa[k] + bb[k]) + 1e-9, p = aa[k] + soft, q = bb[k] + soft;
            double det = p * q - abr[k] * abr[k] - abi[k] * abi[k];
            // H = [x a*, x b*] times the inverse of [[a a*, a b*], [b a*, b b*]]
            double har = (xar[k] * q - (xbr[k] * abr[k] + xbi[k] * abi[k])) / det, hai = (xai[k] * q - (xbi[k] * abr[k] - xbr[k] * abi[k])) / det;
            double hbr = (xbr[k] * p - (xar[k] * abr[k] - xai[k] * abi[k])) / det, hbi = (xbi[k] * p - (xai[k] * abr[k] + xar[k] * abi[k])) / det;
            double left = xx[k] - (har * xar[k] + hai * xai[k]) - (hbr * xbr[k] + hbi * xbi[k]); // what neither explains
            left = Math.max(left, xx[k] * 1e-3) / Math.max(1, n - 2) + 1e-12;
            double ua = det / q, ub = det / p; // the part of each side that the other doesn't have
            different += Math.min(ua, ub); whole += (aa[k] + bb[k]) / 2;
            put(re[0], im[0], k, har, hai, (har * har + hai * hai) * ua / left);
            put(re[1], im[1], k, hbr, hbi, (hbr * hbr + hbi * hbi) * ub / left);
        }
        r.apart = whole == 0 ? 0 : different / whole;
        double[] when = new double[2];
        for (int s = 0; s < 2; s++) {
            fft(re[s], im[s], true);
            double[] e = new double[2 * REACH + 1];
            double mean = 0;
            int top = 0;
            for (int i = 0; i < e.length; i++) {
                int k = Math.floorMod(i - REACH, SIZE);
                e[i] = re[s][k] * re[s][k] + im[s][k] * im[s][k];
                mean += e[i] / e.length;
                if (e[i] > e[top]) top = i;
            }
            r.clear[s] = Math.sqrt(e[top] / Math.max(1e-30, mean));
            for (int i = Math.max(1, top - RATE * 6 / 1000); i < top; i++) if (e[i] > 0.4 * e[top] && e[i] >= e[i - 1] && e[i] > e[i + 1]) { top = i; break; } // the direct sound, before a stronger echo
            double part = 0;
            if (top > 0 && top < e.length - 1) { double l = e[top - 1], m = e[top], h = e[top + 1], d = l - 2 * m + h; if (d < 0) part = 0.5 * (l - h) / d; }
            when[s] = top + part - REACH;
        }
        return when;
    }
    /** Keeps the timing of one tone, counted by how sure it is. */
    private static void put(double[] re, double[] im, int k, double hr, double hi, double sure) {
        double size = Math.sqrt(hr * hr + hi * hi), g = size == 0 ? 0 : sure / (sure + 4) / size;
        re[k] = hr * g; im[k] = hi * g;
    }

    /** In place; the length must be a power of two. The way back isn't divided by the length. */
    static void fft(double[] re, double[] im, boolean back) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            int half = len / 2;
            double[] c = new double[half], s = new double[half];
            for (int k = 0; k < half; k++) { double t = 2 * Math.PI * k / len * (back ? 1 : -1); c[k] = Math.cos(t); s[k] = Math.sin(t); }
            for (int i = 0; i < n; i += len) for (int k = 0; k < half; k++) {
                int p = i + k, q = p + half;
                double r = re[q] * c[k] - im[q] * s[k], m = re[q] * s[k] + im[q] * c[k];
                re[q] = re[p] - r; im[q] = im[p] - m; re[p] += r; im[p] += m;
            }
        }
    }
}
