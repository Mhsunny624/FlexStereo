package com.flexstereo.app;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Host side: announces itself, answers clock requests and sends audio to one second phone. */
final class HostLink {
    interface Listener {
        void onJoined();
        /** The second phone's own volume was changed. */
        default void onVolume(float v) { }
        /** The second phone can show songs and send commands. */
        default void onReady() { }
        default void onEqReady() { }
        /** 0 play or pause, 1 next, 2 previous. */
        default void onCommand(int c) { }
    }

    private final Listener listener;
    private final String name;
    private volatile boolean running = true;
    private volatile Peer peer;
    private ServerSocket server;
    private DatagramSocket clock, beacon;

    HostLink(String name, Listener listener) { this.name = name; this.listener = listener; }

    void start() throws IOException {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(Net.TCP));
            clock = new DatagramSocket(Net.CLOCK);
            beacon = new DatagramSocket();
            beacon.setBroadcast(true);
        } catch (IOException e) { stop(); throw e; }
        new Thread(this::acceptLoop, "accept").start();
        new Thread(this::clockLoop, "clock").start();
        new Thread(this::beaconLoop, "beacon").start();
    }

    void stop() {
        Net.close(server); Net.close(clock); Net.close(beacon);
        Peer p = peer;
        if (p == null) { running = false; return; }
        if (p.modern) send(Net.BYE, d -> { });
        new Thread(() -> { Net.sleep(300); running = false; p.close(); }).start(); // time for the goodbye to go out
    }

    boolean connected() { return peer != null; }
    String peerName() { Peer p = peer; return p == null ? "" : p.name; }

    private void acceptLoop() {
        while (running) {
            try {
                Socket s = server.accept();
                Peer old = peer;
                if (old != null) old.close();
                new Peer(s).start();
            } catch (IOException e) { if (running) Net.sleep(300); }
        }
    }

    private void clockLoop() {
        byte[] b = new byte[16];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(b, 16);
                clock.receive(p);
                if (p.getLength() != 16) continue;
                ByteBuffer.wrap(b).putLong(8, System.nanoTime());
                clock.send(p);
            } catch (IOException e) { if (running) Net.sleep(50); }
        }
    }

    private void beaconLoop() {
        byte[] msg = (Net.MAGIC + "|" + name).getBytes(StandardCharsets.UTF_8);
        while (running) {
            for (InetAddress a : broadcasts())
                try { beacon.send(new DatagramPacket(msg, msg.length, a, Net.BEACON)); } catch (IOException ignored) { }
            Net.sleep(1000);
        }
    }

    private static List<InetAddress> broadcasts() {
        List<InetAddress> out = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getBroadcast() != null) out.add(a.getBroadcast());
            }
        } catch (SocketException ignored) { }
        return out;
    }

    static List<String> addresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) out.add(a.getHostAddress());
            }
        } catch (SocketException ignored) { }
        return out;
    }

    private interface Body { void write(DataOutputStream d) throws IOException; }

    private void send(byte type, Body body) {
        Peer p = peer;
        if (p == null) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(b);
            d.writeByte(type);
            body.write(d);
            p.offer(b.toByteArray());
        } catch (IOException ignored) { }
    }

    void sendStart(Stream s) {
        dropQueuedAudio();
        send(Net.START, d -> { d.writeInt(s.epoch); d.writeInt(s.rate); d.writeLong(s.startNs); d.writeUTF(s.title); });
    }
    void sendStop() { dropQueuedAudio(); send(Net.STOP, d -> { }); }
    void sendSettings(int channel, float volume, int delayMs) {
        send(Net.SETTINGS, d -> { d.writeInt(channel); d.writeFloat(volume); d.writeInt(delayMs); });
    }
    void sendPcm(int epoch, long frame, short[] pcm, int frames) {
        if (peer == null) return;
        ByteBuffer raw = ByteBuffer.allocate(frames * 4);
        raw.asShortBuffer().put(pcm, 0, frames * 2);
        send(Net.PCM, d -> { d.writeInt(epoch); d.writeLong(frame); d.writeInt(frames); d.write(raw.array()); });
    }
    private boolean modern() { Peer p = peer; return p != null && p.modern; }
    void sendSong(String title, String artist) { if (modern()) send(Net.SONG, d -> { d.writeUTF(title); d.writeUTF(artist); }); }
    void sendArt(byte[] jpeg) { if (modern() && jpeg.length <= Net.MAX_ART) send(Net.ART, d -> { d.writeInt(jpeg.length); d.write(jpeg); }); }
    void sendState(boolean playing) { if (modern()) send(Net.STATE, d -> d.writeBoolean(playing)); }
    void sendEq(float[] gains) {
        Peer p = peer;
        if (p != null && p.withEq) send(Net.EQ, d -> { for (int i = 0; i < Equalizer.SIZE; i++) d.writeFloat(gains[i]); });
    }
    private void dropQueuedAudio() { Peer p = peer; if (p != null) p.queue.removeIf(m -> m[0] == Net.PCM); }

    private final class Peer {
        final Socket socket;
        final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>(3000);
        volatile String name = "";
        volatile boolean modern, withEq;
        Peer(Socket s) { socket = s; }

        void start() { new Thread(this::readLoop, "peer-in").start(); }

        void offer(byte[] m) { if (!queue.offer(m)) close(); }

        void readLoop() {
            try {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(6000);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                if (!Net.MAGIC.equals(in.readUTF())) return;
                name = in.readUTF();
                peer = this;
                new Thread(this::writeLoop, "peer-out").start();
                listener.onJoined();
                while (running) {
                    int b = in.readByte();
                    if (b > 0 && b <= 101 && peer == this) listener.onVolume((b - 1) / 100f);
                    if (b == Net.MODERN && peer == this) { modern = true; listener.onReady(); }
                    if (b == Net.WITH_EQ && peer == this) { withEq = true; listener.onEqReady(); }
                    if (b >= Net.COMMAND && b <= Net.COMMAND + 2 && peer == this) listener.onCommand(b - Net.COMMAND);
                }
            } catch (IOException ignored) {
            } finally { close(); }
        }

        void writeLoop() {
            try {
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 32768));
                while (running && !socket.isClosed()) {
                    byte[] m = queue.poll(1, TimeUnit.SECONDS);
                    if (m == null) out.writeByte(Net.PING); else out.write(m);
                    if (queue.isEmpty()) out.flush();
                }
            } catch (IOException | InterruptedException ignored) {
            } finally { close(); }
        }

        void close() { Net.close(socket); if (peer == this) peer = null; }
    }
}
