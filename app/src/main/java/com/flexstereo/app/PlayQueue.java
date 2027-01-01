package com.flexstereo.app;

import java.util.*;

/** The list being played, with shuffle, repeat and "play next". */
final class PlayQueue<T> {
    static final int OFF = 0, ALL = 1, ONE = 2;
    private List<T> items = new ArrayList<>(), original = new ArrayList<>();
    private int index = -1;
    private boolean shuffle;
    int repeat = OFF;

    T current() { return index >= 0 && index < items.size() ? items.get(index) : null; }
    int index() { return index; }
    List<T> items() { return new ArrayList<>(items); }
    boolean shuffle() { return shuffle; }

    void set(List<T> list, int start) {
        original = new ArrayList<>(list);
        items = new ArrayList<>(list);
        index = list.isEmpty() ? -1 : Math.max(0, Math.min(start, list.size() - 1));
        if (shuffle) mix();
    }

    private void mix() {
        T now = current();
        if (now == null) return;
        items.remove(index);
        Collections.shuffle(items);
        items.add(0, now);
        index = 0;
    }

    void setShuffle(boolean on) {
        if (on == shuffle) return;
        shuffle = on;
        if (on) { mix(); return; }
        T now = current();
        items = new ArrayList<>(original);
        index = now == null ? -1 : items.indexOf(now);
    }

    /** Puts back a queue from an earlier session, in the order it had. */
    void restore(List<T> list, int at) { original = new ArrayList<>(list); items = new ArrayList<>(list); index = list.isEmpty() ? -1 : Math.max(0, Math.min(at, list.size() - 1)); }

    /** The song that many places away, going round at the ends. */
    T peek(int by) { return items.isEmpty() ? null : items.get(Math.floorMod(index + by, items.size())); }

    void move(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= items.size() || to >= items.size()) return;
        items.add(to, items.remove(from));
        if (!shuffle) original = new ArrayList<>(items);
        if (index == from) index = to;
        else if (from < index && to >= index) index--;
        else if (from > index && to <= index) index++;
    }

    boolean jump(int i) { if (i < 0 || i >= items.size()) return false; index = i; return true; }

    /** @param auto the song ended by itself. Returns false when playback should stop. */
    boolean next(boolean auto) {
        if (items.isEmpty()) return false;
        if (auto && repeat == ONE) return true;
        if (index + 1 < items.size()) { index++; return true; }
        index = 0;
        return !auto || repeat == ALL;
    }
    /** What next(true) would lead to, or null when playback should stop. */
    T after() {
        if (items.isEmpty()) return null;
        if (repeat == ONE) return current();
        return index + 1 < items.size() ? items.get(index + 1) : repeat == ALL ? items.get(0) : null;
    }
    void previous() { if (!items.isEmpty()) index = Math.floorMod(index - 1, items.size()); }

    /** Returns true if the queue was empty, so this is now the current song. */
    boolean insert(T t, boolean next) {
        boolean empty = items.isEmpty();
        T now = current();
        items.add(next ? index + 1 : items.size(), t);
        original.add(next ? original.indexOf(now) + 1 : original.size(), t);
        if (empty) index = 0;
        return empty;
    }

    /** Removes any song except the current one. */
    void remove(int i) {
        if (i < 0 || i >= items.size() || i == index) return;
        original.remove(items.remove(i));
        if (i < index) index--;
    }
}
