package com.flexstereo.app;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Host side: announces itself, answers clock requests and sends audio to up to three other phones. */
final class HostLink {
    interface Listener {
        /** Sets up the phone's side, volume and delay, before anything is sent to it. */
        void onJoined(Peer p);
        /** A phone's own volume was changed. */
        default void onVolume(Peer p, float v) { }
        /** The phone can show songs and send commands. */
        default void onReady(Peer p) { }
        default void onEqReady(Peer p) { }
        default void onSpeaker(Peer p) { }
        default void onBattery(Peer p) { }
        default void onLeft(Peer p) { }
        /** 0 play or pause, 1 next, 2 previous. */
        default void onCommand(int c) { }
    }

    private final Listener listener;
    private final String name;
    private volatile boolean running = true;
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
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

    /** The other phones close the app too, rather than only disconnecting. */
    volatile boolean exiting;

    void stop() {
        Net.close(server); Net.close(clock); Net.close(beacon);
        if (peers.isEmpty()) { running = false; return; }
        for (Peer p : peers) if (p.modern) send(p, exiting && p.knowsExit ? Net.EXIT : Net.BYE, d -> { });
        new Thread(() -> { Net.sleep(300); running = false; for (Peer p : peers) p.close(); }).start(); // time for the goodbye to go out
    }

    boolean connected() { return !peers.isEmpty(); }
    List<Peer> peers() { return new ArrayList<>(peers); }

    private void acceptLoop() {
        while (running) {
            try {
                new Peer(server.accept()).start();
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

    private static byte[] message(byte type, Body body) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(b);
            d.writeByte(type);
            body.write(d);
            return b.toByteArray();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    private static void send(Peer p, byte type, Body body) { p.offer(message(type, body)); }
    private void send(byte type, Body body) {
        if (peers.isEmpty()) return;
        byte[] m = message(type, body);
        for (Peer p : peers) p.offer(m);
    }

    void sendStart(Stream s) {
        dropQueuedAudio();
        send(Net.START, d -> { d.writeInt(s.epoch); d.writeInt(s.rate); d.writeLong(s.startNs); d.writeUTF(s.title); });
    }
    void sendStop() { dropQueuedAudio(); send(Net.STOP, d -> { }); }
    void sendSettings(Peer p, int channel, float volume, double delayMs, float gain) {
        send(p, Net.SETTINGS, d -> { d.writeInt(channel); d.writeFloat(volume); d.writeInt((int) Math.round(delayMs)); });
        if (p.exact) send(p, Net.TUNE, d -> { d.writeDouble(delayMs); d.writeFloat(gain); });
    }
    private static byte[] pcm(int epoch, long frame, short[] pcm, int frames) {
        ByteBuffer raw = ByteBuffer.allocate(frames * 4);
        raw.asShortBuffer().put(pcm, 0, frames * 2);
        return message(Net.PCM, d -> { d.writeInt(epoch); d.writeLong(frame); d.writeInt(frames); d.write(raw.array()); });
    }
    void sendPcm(int epoch, long frame, short[] pcm, int frames) {
        if (peers.isEmpty()) return;
        byte[] m = pcm(epoch, frame, pcm, frames);
        for (Peer p : peers) p.offer(m);
    }
    void sendPcm(Peer p, int epoch, long frame, short[] pcm, int frames) { p.offer(pcm(epoch, frame, pcm, frames)); }
    void sendSong(Peer p, String title, String artist) { if (p.modern) send(p, Net.SONG, d -> { d.writeUTF(title); d.writeUTF(artist); }); }
    void sendArt(Peer p, byte[] jpeg) { if (p.modern && jpeg.length <= Net.MAX_ART) send(p, Net.ART, d -> { d.writeInt(jpeg.length); d.write(jpeg); }); }
    void sendState(Peer p, boolean playing) { if (p.modern) send(p, Net.STATE, d -> d.writeBoolean(playing)); }
    void sendEq(Peer p, float[] gains) { if (p.withEq) send(p, Net.EQ, d -> { for (int i = 0; i < Equalizer.SIZE; i++) d.writeFloat(gains[i]); }); }
    private void dropQueuedAudio() { for (Peer p : peers) p.queue.removeIf(m -> m[0] == Net.PCM); }

    final class Peer {
        final Socket socket;
        final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>(3000);
        private volatile boolean modern, withEq, exact, knowsExit;
        /** Set before the phone is announced. */
        volatile Phone phone;
        Peer(Socket s) { socket = s; }

        boolean here() { return peers.contains(this); }

        void start() { new Thread(this::readLoop, "peer-in").start(); }

        void offer(byte[] m) { if (!queue.offer(m)) close(); }

        void readLoop() {
            try {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(6000);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                if (!Net.MAGIC.equals(in.readUTF())) return;
                String[] who = in.readUTF().split("\\|", 2); // newer phones add a lasting id after their name
                phone = new Phone(who.length > 1 ? who[1] : who[0] + "@" + socket.getInetAddress().getHostAddress(), who[0]);
                for (Peer p : peers) if (p.phone.id.equals(phone.id)) p.close(); // it has come back
                boolean full;
                synchronized (peers) {
                    full = peers.size() >= Phone.MAX - 1;
                    if (!full) peers.add(this);
                }
                if (full) { refuse(in); return; }
                listener.onJoined(this);
                new Thread(this::writeLoop, "peer-out").start();
                while (running) {
                    int b = in.readUnsignedByte();
                    if (b > 0 && b <= 101) listener.onVolume(this, (b - 1) / 100f);
                    if (b == Net.MODERN) { modern = true; listener.onReady(this); }
                    if (b == Net.WITH_EQ) { withEq = true; listener.onEqReady(this); }
                    if (b == Net.EXACT) { exact = true; send(this, Net.EXACT_HOST, d -> { }); listener.onSpeaker(this); }
                    if (b == Net.KNOWS_EXIT) knowsExit = true;
                    if (b == Net.SPEAKER) { phone.speaker = in.readUTF(); listener.onSpeaker(this); }
                    if (b >= Net.BATTERY && b < Net.BATTERY + 42) {
                        phone.charging = b - Net.BATTERY > 20;
                        phone.battery = (b - Net.BATTERY) % 21 * 5;
                        listener.onBattery(this);
                    }
                    if (b >= Net.COMMAND && b <= Net.COMMAND + 2) listener.onCommand(b - Net.COMMAND);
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

        /** Tells a fifth phone that there is no room. */
        private void refuse(DataInputStream in) throws IOException {
            socket.setSoTimeout(1500);
            boolean knows = false;
            try { while (!knows) knows = in.readByte() == Net.EXACT; } catch (IOException ignored) { }
            OutputStream out = socket.getOutputStream();
            out.write(knows ? Net.FULL : Net.BYE);
            out.flush();
            Net.sleep(300);
        }

        void close() { Net.close(socket); if (peers.remove(this)) listener.onLeft(this); }
    }
}
