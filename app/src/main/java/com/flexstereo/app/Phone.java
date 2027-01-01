package com.flexstereo.app;

/** One phone and its speaker, as the host sees it. */
final class Phone {
    static final int LEFT = 0, RIGHT = 1, BOTH = 2, MAX = 4;
    /** Stays the same between sessions. */
    final String id, name;
    volatile String speaker = "";
    volatile int channel;
    volatile float volume;
    /** How much later this phone should play than the host, in ms. May be negative. */
    volatile double offset;
    /** How much louder its speaker is than the host's, in dB. */
    volatile double loud;
    /** Whether the offset was measured in this session, or remembered from an earlier one. */
    volatile boolean synced, remembered;
    /** Charge in percent, or -1 before the phone has said. */
    volatile int battery = -1;
    volatile boolean charging;
    /** The last speaker it used, and whether that one has gone. */
    volatile String had = "";
    volatile boolean lost;
    boolean low() { return battery >= 0 && battery <= 15 && !charging; }
    Phone(String id, String name) { this.id = id; this.name = name; }
}
