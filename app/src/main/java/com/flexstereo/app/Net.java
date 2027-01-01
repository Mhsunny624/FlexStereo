package com.flexstereo.app;

final class Net {
    static final int TCP = 45870, BEACON = 45871, CLOCK = 45872;
    static final String MAGIC = "FLEXSTEREO1";
    static final byte START = 1, PCM = 2, STOP = 3, SETTINGS = 4, PING = 5, SONG = 6, ART = 7, STATE = 8, BYE = 9, EQ = 10, TUNE = 11, EXACT_HOST = 12, FULL = 13, EXIT = 14;
    /** Single bytes sent by the second phone. 0 is a heartbeat and 1 to 101 is volume 0 to 100%. */
    static final int MODERN = 102, WITH_EQ = 103, EXACT = 104, SPEAKER = 105, KNOWS_EXIT = 106, BATTERY = 120, /* + charge in steps of 5%, + 21 when charging */ COMMAND = 110; // COMMAND + 0 play/pause, + 1 next, + 2 previous
    static final int MAX_ART = 1 << 20;
    static final int MAX_FRAMES = 8192;
    private Net() {}
    static void close(AutoCloseable c) { if (c != null) try { c.close(); } catch (Exception ignored) { } }
    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
