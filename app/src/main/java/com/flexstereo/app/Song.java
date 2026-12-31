package com.flexstereo.app;

import android.net.Uri;

final class Song {
    final Uri uri; final String title, artist; final long durationMs;
    Song(Uri u, String t, String a, long d) { uri = u; title = t; artist = a; durationMs = d; }
    @Override public String toString() { return artist.isEmpty() ? title : title + "\n" + artist; }
}
