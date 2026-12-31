package com.flexstereo.app;

/** Sets this phone's media volume as a percentage and notices when its volume buttons are used. */
final class VolumeControl {
    interface Device {
        int get();
        int max();
        void set(int step);
        /** Identifies the connected Bluetooth speaker; empty when there is none. */
        String speaker();
    }

    private static final long SETTLE_MS = 2000;
    private final Device device;
    private final boolean host;
    private int last, pending = -1;
    private float target = -1;
    private String speaker;
    private long settleUntil;

    VolumeControl(Device d, boolean host) { device = d; this.host = host; last = d.get(); speaker = d.speaker(); }

    float current() { return device.get() / (float) Math.max(1, device.max()); }

    void set(float v) {
        target = Math.max(0, Math.min(1, v));
        int step = Math.round(target * device.max());
        if (target > 0 && step == 0) step = 1;
        if (step != device.get()) device.set(step);
        last = device.get();
        pending = -1;
    }

    /** Call a few times a second. Returns the new volume if it was changed on this phone, otherwise -1. */
    float poll(long nowMs) {
        String s = device.speaker();
        if (!s.equals(speaker)) { // Android switches to that speaker's own volume, which isn't a button press
            speaker = s;
            settleUntil = nowMs + SETTLE_MS;
            pending = -1;
            return -1;
        }
        if (settleUntil != 0) {
            if (nowMs < settleUntil) return -1;
            settleUntil = 0;
            last = device.get();
            if (s.isEmpty()) return -1;
            if (host) return current();
            if (target >= 0) set(target);
            return -1;
        }
        int now = device.get();
        if (now == last) { pending = -1; return -1; }
        if (now != pending) { pending = now; return -1; }
        last = now;
        pending = -1;
        target = current();
        return target;
    }
}
