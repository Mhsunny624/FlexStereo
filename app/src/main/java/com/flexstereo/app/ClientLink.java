package com.flexstereo.app;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Second phone: finds the host, follows its clock and receives audio. Reconnects by itself. */
final class ClientLink {
    final ClockSync clock = new ClockSync();
    volatile Stream stream;
    volatile int channel = 1;
    volatile double delayMs;
    /** Turns this speaker down to match the others. */
    volatile float gain = 1;
    /** Name of the Bluetooth speaker in use, for the host. */
    private volatile String speaker = "";
    private volatile boolean exactHost;
    /** Volume asked for by the host, or -1 before it has said. */
    volatile float volume = -1;
    private final java.util.concurrent.atomic.AtomicInteger report = new java.util.concurrent.atomic.AtomicInteger(-1);
    volatile String status = "Searching for the host…";
    /** What the host is playing; null until it has said. */
    volatile String title, artist;
    volatile byte[] art;
    volatile boolean playing;
    /** The host closed the session, so there is nothing to reconnect to. */
    volatile boolean ended, full, exit;
    private volatile DataOutputStream commands;
    /** Equalizer settings from the host. */
    volatile float[] eq = new float[Equalizer.SIZE];
    private final String name;
    private volatile String address;
    private volatile boolean running = true;
    private volatile Socket socket;
    private volatile DatagramSocket search, ping;

    /** @param address host address, or several separated by commas; searches as well */
    ClientLink(String name, String address) { this.name = name; this.address = address; }
    void setAddress(String a) { address = a; Net.close(search); }

    void setSpeaker(String s) {
        if (s.equals(speaker)) return;
        speaker = s;
        tellSpeaker();
    }
    private void tellSpeaker() {
        DataOutputStream o = commands;
        if (o != null && exactHost) new Thread(() -> { try { synchronized (o) { o.writeByte(Net.SPEAKER); o.writeUTF(speaker); } } catch (IOException ignored) { } }).start();
    }
    private volatile int battery = -1;
    void setBattery(int percent, boolean charging) { battery = Net.BATTERY + Math.max(0, Math.min(20, Math.round(percent / 5f))) + (charging ? 21 : 0); }
    void reportVolume(float v) { report.set(Math.round(v * 100)); }

    /** 0 play or pause, 1 next, 2 previous. */
    void command(int c) {
        DataOutputStream o = commands;
        if (o != null) new Thread(() -> { try { write(o, Net.COMMAND + c); } catch (IOException ignored) { } }).start();
    }
    private static void write(DataOutputStream o, int b) throws IOException { synchronized (o) { o.writeByte(b); } }
    boolean connected() { return commands != null; }

    void start() { new Thread(this::loop, "client").start(); }

    void stop() { running = false; stream = null; Net.close(socket); Net.close(search); Net.close(ping); }

    private void loop() {
        while (running) {
            try {
                for (String a : address.split(",")) {
                    if (a.isEmpty() || !running) continue;
                    status = "Connecting…";
                    try { session(InetAddress.getByName(a)); } catch (IOException ignored) { }
                    stream = null;
                    commands = null;
                }
                if (!running) break;
                status = "Searching for the host…";
                InetAddress host = find();
                status = "Connecting…";
                session(host);
            } catch (IOException e) {
                if (running) status = "Searching for the host…";
            }
            stream = null;
            commands = null;
            playing = false;
            if (running) Net.sleep(1000);
        }
    }

    private InetAddress find() throws IOException {
        try (DatagramSocket s = new DatagramSocket(null)) {
            search = s;
            s.setReuseAddress(true);
            s.setSoTimeout(6000);
            s.bind(new InetSocketAddress(Net.BEACON));
            byte[] b = new byte[256];
            while (running) {
                DatagramPacket p = new DatagramPacket(b, b.length);
                s.receive(p);
                if (new String(b, 0, p.getLength(), StandardCharsets.UTF_8).startsWith(Net.MAGIC + "|")) return p.getAddress();
            }
            throw new IOException("stopped");
        }
    }

    private void session(InetAddress host) throws IOException {
        try (Socket s = new Socket(); DatagramSocket u = new DatagramSocket()) {
            socket = s; ping = u;
            if (!running) return;
            s.connect(new InetSocketAddress(host, Net.TCP), 4000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(6000);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            out.writeUTF(Net.MAGIC);
            out.writeUTF(name);
            title = artist = null;
            art = null;
            write(out, Net.MODERN);
            exactHost = false;
            gain = 1;
            write(out, Net.WITH_EQ);
            write(out, Net.EXACT);
            write(out, Net.KNOWS_EXIT);
            commands = out;
            clock.reset();
            volume = -1;
            report.set(-1);
            new Thread(() -> clockLoop(u, host, s, out), "clock").start();
            status = "Connected";
            read(new DataInputStream(new BufferedInputStream(s.getInputStream(), 65536)));
        }
    }

    private void clockLoop(DatagramSocket u, InetAddress host, Socket s, DataOutputStream out) {
        byte[] b = new byte[16];
        try { u.setSoTimeout(300); } catch (SocketException e) { return; }
        long beat = 0;
        int told = -1;
        while (running && !s.isClosed()) {
            try {
                long now = System.nanoTime();
                if (now - beat > 1_000_000_000L) { write(out, 0); beat = now; int b2 = battery; if (b2 != told) { write(out, b2); told = b2; } }
                int v = report.getAndSet(-1);
                if (v >= 0) write(out, v + 1);
            } catch (IOException e) { return; }
            try {
                long sent = System.nanoTime();
                ByteBuffer.wrap(b).putLong(0, sent).putLong(8, 0);
                u.send(new DatagramPacket(b, 16, host, Net.CLOCK));
                DatagramPacket r = new DatagramPacket(b, 16);
                u.receive(r);
                long got = System.nanoTime();
                ByteBuffer v = ByteBuffer.wrap(b);
                if (v.getLong(0) == sent) clock.add(sent, v.getLong(8), got);
            } catch (IOException ignored) { }
            Net.sleep(clock.ready() ? 300 : 40);
        }
    }

    private void read(DataInputStream in) throws IOException {
        byte[] raw = new byte[Net.MAX_FRAMES * 4];
        short[] pcm = new short[Net.MAX_FRAMES * 2];
        while (running) {
            switch (in.readByte()) {
                case Net.START: {
                    int epoch = in.readInt(), rate = in.readInt();
                    long t = in.readLong();
                    if (rate < 4000 || rate > 192000) throw new IOException("bad rate");
                    stream = new Stream(epoch, rate, t, in.readUTF());
                    break;
                }
                case Net.PCM: {
                    int epoch = in.readInt();
                    long frame = in.readLong();
                    int n = in.readInt();
                    if (n < 0 || n > Net.MAX_FRAMES || frame < 0) throw new IOException("bad audio");
                    in.readFully(raw, 0, n * 4);
                    ByteBuffer.wrap(raw).asShortBuffer().get(pcm, 0, n * 2);
                    Stream s = stream;
                    if (s != null && s.epoch == epoch) s.buffer.write(frame, pcm, n);
                    break;
                }
                case Net.STOP: stream = null; break;
                case Net.SETTINGS: {
                    channel = Math.max(0, Math.min(2, in.readInt()));
                    volume = Math.max(0, Math.min(1, in.readFloat()));
                    delayMs = Math.max(0, Math.min(1000, in.readInt()));
                    break;
                }
                case Net.SONG: title = in.readUTF(); artist = in.readUTF(); art = null; break;
                case Net.STATE: playing = in.readBoolean(); break;
                case Net.ART: {
                    int n = in.readInt();
                    if (n < 0 || n > Net.MAX_ART) throw new IOException("bad art");
                    byte[] b = new byte[n];
                    in.readFully(b);
                    art = b;
                    break;
                }
                case Net.EQ: {
                    float[] g = new float[Equalizer.SIZE];
                    for (int i = 0; i < g.length; i++) g[i] = in.readFloat();
                    eq = g;
                    break;
                }
                case Net.TUNE: {
                    double ms = in.readDouble();
                    float g = in.readFloat();
                    if (ms >= 0 && ms <= 2000) delayMs = ms;
                    gain = g >= 0 && g <= 1 ? g : 1;
                    break;
                }
                case Net.EXACT_HOST: exactHost = true; tellSpeaker(); break;
                case Net.FULL: full = true; ended = true; running = false; return;
                case Net.EXIT: exit = true; // fall through
                case Net.BYE: ended = true; running = false; return;
                case Net.PING: break;
                default: throw new IOException("bad message");
            }
        }
    }
}
