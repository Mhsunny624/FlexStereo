package com.flexstereo.app;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class NamesTest {
    private static Song song(String title, String artist, String album) {
        Song s = new Song();
        s.title = title; s.artist = artist; s.album = album; s.folder = "/storage/emulated/0/Download";
        return s;
    }
    private static void check(String title, String artist, String wantTitle, String wantArtist) {
        Song s = song(title, artist, "Unknown album"), other = song("Other", "JalRaj", "Unknown album");
        Names.tidy(List.of(s, other));
        assertEquals(wantTitle, s.title); assertEquals(wantArtist, s.artist);
    }
    private static final String NONE = "Unknown artist";

    @Test public void tidies() {
        check("Ek Taraf", "JalRaj _ Official video _ Latest Hindi Song 2020", "Ek Taraf", "JalRaj");
        check("Ek Raat (Reprise) | JalRaj | Vilen | Latest Hindi Cover 2020", NONE, "Ek Raat (Reprise) (Latest Hindi Cover 2020)", "JalRaj");
        check("Ek Raat (Reprise) | JalRaj | New Hindi Songs 2020", NONE, "Ek Raat (Reprise)", "JalRaj");
        check("Mina Vale - Blue Harbour (Official Video).mp3", NONE, "Blue Harbour", "Mina Vale");
        check("Blue Harbour - JalRaj", NONE, "Blue Harbour", "JalRaj");
        check("Blue_Harbour", "Mina Vale - Topic", "Blue Harbour", "Mina Vale");
        check("03. Mina Vale - Blue Harbour [Lyrics]", "Mina Vale", "Blue Harbour", "Mina Vale");
        check("Blue Harbour | Mina Vale | Lyrical Video", NONE, "Blue Harbour", "Mina Vale");
    }
    @Test public void leavesTheRestAlone() {
        check("Blue Harbour (Slowed + Reverb)", "Mina Vale", "Blue Harbour (Slowed + Reverb)", "Mina Vale");
        check("Blue Harbour - Live", NONE, "Blue Harbour - Live", NONE);
        check("Blue Harbour | Big Film | Sol Kade & Orchid", NONE, "Blue Harbour | Big Film | Sol Kade & Orchid", NONE); // which one sings isn't clear
        check("Video Games", "Mina Vale", "Video Games", "Mina Vale");
        check("New Songs of Love", "Mina Vale", "New Songs of Love", "Mina Vale");
        check("1999", "Mina Vale", "1999", "Mina Vale");
        check("7 Years", "Mina Vale", "7 Years", "Mina Vale");
        check("\u0986\u09ae\u09be\u09b0 \u0997\u09be\u09a8 | Official Music Video", "Mina Vale", "\u0986\u09ae\u09be\u09b0 \u0997\u09be\u09a8", "Mina Vale");
        check("AC/DC-ish", "Simon & Garfunkel", "AC/DC-ish", "Simon & Garfunkel");
    }
    @Test public void headings() {
        Song s = song("Ek Taraf", "JalRaj _ Official video _ L", "JalRaj _ Official video _ L");
        Names.tidy(List.of(s));
        assertEquals("", Names.album(s));
        assertEquals("", Names.album(song("A", "B", "Download")));
        assertEquals("Tidelines", Names.album(song("A song", "Mina Vale", "Tidelines")));
    }
}
