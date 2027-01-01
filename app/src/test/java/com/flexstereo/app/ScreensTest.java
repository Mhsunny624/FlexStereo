package com.flexstereo.app;

import static org.junit.Assert.*;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.Predicate;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;

/** Opens every screen without a phone, to catch crashes before a release. Pictures go to build/shots. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
public class ScreensTest {
    private ActivityController<MainActivity> c;
    private ServiceController<StereoService> service;
    private SharedPreferences prefs;

    @Before public void setUp() {
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0);
        prefs.edit().putBoolean("auto", false).putBoolean("onlineLyrics", false).commit();
        Updater.available = 0; Updater.stage = 0; Updater.message = "";
    }
    @After public void tearDown() {
        if (c != null) c.pause().stop().destroy();
        if (service != null) service.destroy();
        idle(1000);
    }

    private static void idle(long ms) { Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)); }
    private static Song song(int id, String title, String artist, String album) {
        Song s = new Song();
        s.id = id; s.uri = Uri.parse("content://media/external/audio/media/" + id);
        s.title = title; s.artist = artist; s.album = album; s.folder = "/storage/emulated/0/Download"; s.durationMs = 200000 + id * 1000; s.added = id;
        return s;
    }
    private static List<Song> songs() {
        return new ArrayList<>(List.of(song(1, "Blue Harbour", "Mina Vale", "Tidelines"), song(2, "Copper Rain", "Mina Vale", "Tidelines"),
                song(3, "Night Ferry", "Orchid Static", "Low Orbit"), song(4, "A very long song title that has to be shortened somewhere", "Sol Kade", "Zenith")));
    }
    private MainActivity start(String role) {
        c = Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        idle(300);
        if (role != null) {
            service = Robolectric.buildService(StereoService.class, new Intent().putExtra("role", role).putExtra("address", ""));
            service.create().startCommand(0, 1);
            idle(600);
        }
        return c.get();
    }
    private HostScreen host() throws Exception {
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField("host");
        f.setAccessible(true);
        HostScreen h = (HostScreen) f.get(c.get());
        assertNotNull(h);
        return h;
    }
    private static View find(View v, Predicate<View> p) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (p.test(v)) return v;
        if (v instanceof ViewGroup) for (int i = ((ViewGroup) v).getChildCount() - 1; i >= 0; i--) { View r = find(((ViewGroup) v).getChildAt(i), p); if (r != null) return r; }
        return null;
    }
    private View top() {
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        return d != null && d.isShowing() ? d.getWindow().getDecorView() : c.get().getWindow().getDecorView();
    }
    private View see(String s) {
        View v = find(top(), x -> s.contentEquals(x instanceof TextView ? ((TextView) x).getText() : "") || s.equals(String.valueOf(x.getContentDescription())));
        assertNotNull("can't see: " + s, v);
        return v;
    }
    private void tap(String s) {
        View v = see(s);
        while (!v.hasOnClickListeners() && v.getParent() instanceof View) {
            if (v.getParent() instanceof AdapterView) {
                AdapterView<?> l = (AdapterView<?>) v.getParent();
                int i = l.getPositionForView(v);
                assertTrue("can't tap row: " + s, l.performItemClick(v, i, i));
                idle(700);
                return;
            }
            v = (View) v.getParent();
        }
        assertTrue("can't tap: " + s, v.performClick());
        idle(700);
    }
    private void back() { ShadowDialog d = Shadows.shadowOf(ShadowDialog.getLatestDialog()); ShadowDialog.getLatestDialog().dismiss(); idle(400); }
    private void shot(String name) throws IOException {
        idle(300);
        View v = top();
        if (v.getWidth() == 0) return;
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        File f = new File("build/shots/" + name + ".png");
        f.getParentFile().mkdirs();
        try (OutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 90, o); }
    }

    @Test public void firstScreen() throws Exception {
        prefs.edit().putString("role", "host").commit();
        start(null);
        see("Continue as host"); see("Connect when I open the app"); shot("start");
        tap("Need help connecting?"); see("Scan code");
    }

    private void tour(String tag) throws Exception {
        start("host");
        HostScreen h = host();
        h.use(songs());
        idle(500);
        see("Recently added"); shot(tag + "-home");
        tap("Library"); tap("Songs"); tap("Blue Harbour"); see("Open player"); shot(tag + "-songs");
        tap("Playlists"); see("New playlist"); tap("New playlist");
        ((EditText) find(top(), v -> v instanceof EditText)).setText("Road trip");
        ((android.app.AlertDialog) ShadowDialog.getLatestDialog()).getButton(-1).performClick(); idle(400);
        see("Road trip"); tap("Songs"); h.saved.savePlaylists(new LinkedHashMap<>(Map.of("Road trip", new ArrayList<>(List.of(1L, 3L, 4L)))));
        tap("Playlists"); see("Road trip"); shot(tag + "-playlists");
        ListView list = (ListView) find(top(), v -> v instanceof ListView);
        tap("Recently added"); see("Shuffle"); tap("Back"); list.performItemClick(list.getChildAt(5), 5, 5); idle(500); see("Shuffle"); shot(tag + "-playlist"); tap("Back");
        tap("Albums"); shot(tag + "-albums");
        tap("Open player"); idle(600); see("Show lyrics"); shot(tag + "-player");
        tap("Next"); idle(600); see("Copper Rain"); tap("Previous"); idle(600); see("Blue Harbour");
        Bitmap cover = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888); cover.eraseColor(0xFF7A2BD0);
        java.lang.reflect.Method paint = HostScreen.class.getDeclaredMethod("setTint", Bitmap.class); paint.setAccessible(true); paint.invoke(h, cover); shot(tag + "-tint");
        tap("Show lyrics"); shot(tag + "-lyrics"); tap("Hide lyrics");
        tap("Play queue"); shot(tag + "-queue"); tap("Close");
        HostPages.sleep(h); idle(300); shot(tag + "-sleep"); tap("30 minutes"); see("Stops in 30 minutes");
        HostPages.equalizer(h); idle(300); tap("Rock"); shot(tag + "-eq"); assertTrue(h.saved.eqOn()); back();
        h.showSpeakers(); idle(400); see("Sync automatically"); tap("Fine-tune the sync"); shot(tag + "-speakers"); back();
        HostPages.settings(h); idle(300); see("Equalizer"); shot(tag + "-settings"); back();
        h.showStand(); idle(300); shot(tag + "-stand"); back();
        RuntimeEnvironment.setQualifiers("+land"); c.configurationChange(RuntimeEnvironment.getApplication().getResources().getConfiguration()); idle(500); shot(tag + "-wide");
    }
    @Test public void hostDark() throws Exception { tour("dark"); }
    @Test public void hostLight() throws Exception { prefs.edit().putInt("theme", Ui.DAY).putInt("accent", 1).commit(); tour("light"); }

    @Test public void hostWallpaper() throws Exception { prefs.edit().putInt("accent", Ui.WALLPAPER).commit(); tour("wall"); }
    @Test public void hostWallpaperLight() throws Exception { prefs.edit().putInt("theme", Ui.DAY).putInt("accent", Ui.WALLPAPER).commit(); tour("wall-light"); }

    @Test public void updateShowsProgress() throws Exception {
        start(null);
        Updater.available = 99; Updater.stage = Updater.DOWNLOADING; Updater.message = "Downloading…"; Updater.total = 540_000; Updater.done = 300_000;
        UpdateBox box = new UpdateBox(c.get(), new Ui(c.get()));
        idle(300); see("New  1.0.99");
        for (int i = 0; i < 12; i++) { shot("update-loading"); idle(100); }
        shot("update-loading");
        see("56%"); see("0.30 of 0.54 MB");
        Updater.stage = Updater.STOPPED; Updater.message = "Update failed."; idle(300); see("Try again"); shot("update-failed");
        box.dialog.dismiss();
    }
    @Test public void syncShowsProgress() throws Exception {
        start("host");
        HostScreen h = host();
        h.use(songs());
        h.autoSync.busy = true; h.autoSync.status = "Measuring exactly (2 of 3). Please keep quiet…"; h.autoSync.progress = 0.5f;
        Phone other = new Phone("x", "Galaxy A54"); other.speaker = "Bose Flex 2"; other.channel = 1;
        h.autoSync.speakers = List.of(h.p.me, other); h.autoSync.clear = new double[]{36, 16};
        h.showSpeakers(); idle(300);
        for (int i = 0; i < 20; i++) { shot("syncing"); idle(100); }
        see("Listening…");
        h.autoSync.busy = false; h.autoSync.failed = true; h.autoSync.status = "Couldn't hear Bose Flex 2 next to Raindrops. Move this phone closer to Bose Flex 2, or turn that speaker up, and try again.";
        idle(600); see("Bose Flex 2"); shot("sync-failed");
    }
    @Test public void picksTheRightLyrics() throws Exception {
        assertArrayEquals(new String[]{"Blue Harbour", "Mina Vale"}, OnlineLyrics.names("Mina Vale - Blue Harbour (Official Video).mp3", "Unknown artist"));
        assertArrayEquals(new String[]{"Blue Harbour", "Mina Vale"}, OnlineLyrics.names("03. Blue_Harbour [Lyrics]", "Mina Vale"));
        assertArrayEquals(new String[]{"Harbour - Live", "Mina Vale"}, OnlineLyrics.names("Harbour - Live", "Mina Vale"));
        org.json.JSONArray all = new org.json.JSONArray("[{'id':1,'trackName':'Blue Harbour','artistName':'Someone Else','duration':201,'syncedLyrics':'[00:01.00]no'},"
                + "{'id':2,'trackName':'Blue Harbour','artistName':'Mina Vale','duration':240,'syncedLyrics':'[00:01.00]no'},"
                + "{'id':3,'trackName':'Blue Harbour','artistName':'Mina Vale','duration':201,'syncedLyrics':null,'plainLyrics':'words'},"
                + "{'id':4,'trackName':'Blue Harbour','artistName':'Mina Vale & Sol Kade','duration':203,'syncedLyrics':'[00:01.00]yes'}]");
        assertEquals(4, OnlineLyrics.best(all, "Blue harbour", "Mina Vale", 201).getInt("id"));
        assertEquals(1, OnlineLyrics.best(all, "Blue harbour", "", 200).getInt("id"));
        assertNull(OnlineLyrics.best(all, "Night Ferry", "Mina Vale", 201));
    }

    @Test public void backAsksBeforeClosing() throws Exception {
        start("host");
        HostScreen h = host();
        ClientLink a = join("Galaxy A54", "a", "Bose Flex 2");
        c.get().onBackPressed(); idle(300);
        see("Exit FlexStereo?"); see("The music stops, and FlexStereo closes on the other phones too."); see("Keep playing"); shot("exit");
        tap("Exit");
        h.service.hostLink.stop(); // what Android does next, when it ends the service
        for (int i = 0; i < 40 && !a.ended; i++) Thread.sleep(50);
        assertTrue(a.exit);
    }
    @Test public void disconnectingLeavesTheOtherAppOpen() throws Exception {
        start("host");
        ClientLink a = join("Galaxy A54", "a", "");
        host().service.hostLink.stop();
        for (int i = 0; i < 40 && !a.ended; i++) Thread.sleep(50);
        assertTrue(a.ended); assertFalse(a.exit);
    }

    private static String title(Notification n) { return String.valueOf(n.extras.getCharSequence("android.title")); }
    @Test public void warnsAboutTheOtherPhone() throws Exception {
        start("host");
        HostScreen h = host();
        ClientLink a = new ClientLink("Galaxy A54|a", "127.0.0.1");
        a.setSpeaker("Bose Flex 2"); a.setBattery(11, false);
        a.start();
        for (int i = 0; i < 40 && !a.connected(); i++) Thread.sleep(50);
        Thread.sleep(1500); idle(600);
        Phone x = h.p.phones().get(1);
        assertEquals(10, x.battery); assertTrue(x.low()); see("Galaxy A54's battery is low");
        ShadowNotificationManager m = Shadows.shadowOf(c.get().getSystemService(NotificationManager.class));
        assertEquals("Galaxy A54's battery is low", title(m.getNotification("a", 10)));
        a.setBattery(50, true); Thread.sleep(1300); idle(600);
        see("No Bluetooth speaker yet"); assertNull(m.getNotification("a", 10));
        a.setSpeaker(""); Thread.sleep(300); idle(5000);
        assertEquals("Bose Flex 2 disconnected", title(m.getNotification("a", 11))); see("Connect it to Galaxy A54 again"); shot("warning");
        a.setSpeaker("Bose Flex 2"); Thread.sleep(300); idle(600); assertNull(m.getNotification("a", 11));
        a.stop(); Thread.sleep(400); idle(7000);
        assertEquals("Galaxy A54 disconnected", title(m.getNotification("a", 12)));
    }
    @Test public void coverColour() {
        for (int c : new int[]{0xFF102080, 0xFFB01020, 0xFF20A040, 0xFF602090}) {
            Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888); b.eraseColor(c);
            float[] was = new float[3], is = new float[3]; int t = Tint.of(b);
            Color.colorToHSV(c, was); Color.colorToHSV(t, is);
            assertEquals(was[0], is[0], 6); assertTrue(Color.luminance(t) >= 0.38f);
        }
        Bitmap grey = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888); grey.eraseColor(0xFF707070);
        assertEquals(0, Tint.of(grey)); assertEquals(0, Tint.of(null));
    }

    private void finger(View v, int action, float x, float y, long at) {
        MotionEvent e = MotionEvent.obtain(1000, 1000 + at, action, x, y, 0);
        v.dispatchTouchEvent(e); e.recycle(); idle(16);
    }
    private void swipe(ListView l, String title, float by, String picture) throws Exception {
        View row = see(title);
        while (row.getParent() != l) row = (View) row.getParent();
        float x = l.getWidth() / 2f, y = row.getTop() + row.getHeight() / 2f;
        finger(l, MotionEvent.ACTION_DOWN, x, y, 0);
        for (int i = 1; i <= 8; i++) finger(l, MotionEvent.ACTION_MOVE, x + by * i / 8, y, i * 16);
        if (picture != null) shot(picture);
        finger(l, MotionEvent.ACTION_UP, x + by, y, 200);
        idle(500);
        assertEquals(0, row.getTranslationX(), 0);
    }
    @Test public void swipingQueuesSongs() throws Exception {
        start("host");
        HostScreen h = host();
        List<Song> all = songs();
        h.use(all); idle(300);
        h.p.restore(new ArrayList<>(all.subList(0, 2)), 0, 0); idle(500);
        tap("Library"); tap("Songs");
        java.lang.reflect.Field f = HostScreen.class.getDeclaredField("list"); f.setAccessible(true);
        ListView l = (ListView) f.get(h);
        float d = c.get().getResources().getDisplayMetrics().density;
        swipe(l, "Night Ferry", 30 * d, null); // not far enough
        assertEquals(2, h.p.queue.items().size());
        swipe(l, "Night Ferry", 120 * d, "swipe-right");
        assertEquals(3, h.p.queue.items().get(1).id); assertEquals(3, h.p.queue.items().size());
        swipe(l, "Night Ferry", -120 * d, "swipe-left");
        assertEquals(4, h.p.queue.items().size()); assertEquals(3, h.p.queue.items().get(3).id);
        assertEquals(1, h.p.song().id);
    }
    @Test public void touchUpIsOfferedWhenSynced() throws Exception {
        start("host");
        HostScreen h = host();
        h.use(songs());
        join("Galaxy A54", "a", "Bose Flex 2"); idle(600);
        h.showSpeakers(); idle(300);
        assertNull(find(top(), x -> x instanceof TextView && ((TextView) x).getText().toString().startsWith("Touch up")));
        h.p.phones().get(1).synced = true; idle(600);
        see("Touch up while music plays"); shot("touch-up");
    }

    @Test public void seekBar() throws Exception {
        start("host");
        HostScreen h = host();
        List<Song> all = songs();
        h.use(all); idle(300);
        h.p.restore(new ArrayList<>(all), 0, 90000); idle(500);
        java.lang.reflect.Method open = HostScreen.class.getDeclaredMethod("openPlayer", boolean.class); open.setAccessible(true); open.invoke(h, true); idle(600);
        SeekWave w = (SeekWave) see("Song position");
        shot("seek-paused");
        for (int i = 0; i < 20; i++) { w.setPlaying(true); w.draw(new Canvas(Bitmap.createBitmap(w.getWidth(), w.getHeight(), Bitmap.Config.ARGB_8888))); android.os.SystemClock.sleep(50); }
        w.setPlaying(true); shot("seek-playing");
        finger(w, MotionEvent.ACTION_DOWN, w.getWidth() * 0.3f, 50, 0);
        finger(w, MotionEvent.ACTION_MOVE, w.getWidth() * 0.75f, 50, 50);
        for (int i = 0; i < 10; i++) { shot("seek-drag"); idle(50); }
        assertTrue(w.dragging);
        finger(w, MotionEvent.ACTION_UP, w.getWidth() * 0.75f, 50, 100);
        assertFalse(w.dragging);
        assertEquals(0.75 * all.get(0).durationMs, h.p.positionMs(), 3000);
        assertTrue(w.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertEquals(0.70 * all.get(0).durationMs, h.p.positionMs(), 3000);
    }

    @Test public void carriesOnFromLastTime() throws Exception {
        prefs.edit().putString("queue", "3,2,1").putLong("queueSong", 2).putLong("queueMs", 61000).commit();
        start("host");
        HostScreen h = host();
        h.use(songs());
        idle(300);
        assertEquals("Copper Rain", h.p.song().title);
        assertEquals(61000, h.p.positionMs());
        assertFalse(h.p.playing);
    }

    @Test public void secondPhone() throws Exception { start("client"); see("Looking for the host"); see("Scan the host's code instead"); shot("second"); }

    @Test public void opensByItself() {
        prefs.edit().putBoolean("auto", true).putString("role", "host").commit();
        c = Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();
        Intent i = Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
        assertEquals("host", i.getStringExtra("role"));
    }

    @Test public void codeCanBeRead() throws Exception {
        Bitmap b = HostPages.code(List.of("192.168.0.12", "10.0.0.4"));
        int w = b.getWidth();
        int[] px = new int[w * w];
        b.getPixels(px, 0, w, 0, 0, w, w);
        int big = w + 200;
        int[] page = new int[big * big];
        Arrays.fill(page, -1);
        for (int y = 0; y < w; y++) System.arraycopy(px, y * w, page, (y + 100) * big + 100, w);
        String t = new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(new com.google.zxing.RGBLuminanceSource(big, big, page)))).getText();
        assertEquals("FLEXSTEREO1|192.168.0.12,10.0.0.4", t);
    }

    private ClientLink join(String name, String id, String speaker) throws Exception {
        ClientLink k = new ClientLink(name + "|" + id, "127.0.0.1");
        k.setSpeaker(speaker);
        k.start();
        for (int i = 0; i < 40 && !k.connected(); i++) Thread.sleep(50);
        Thread.sleep(300);
        idle(600);
        return k;
    }
    @Test public void fourPhones() throws Exception {
        start("host");
        HostScreen h = host();
        h.use(songs());
        ClientLink a = join("Galaxy A54", "a", "Bose Flex 2");
        h.showSpeakers(); idle(500);
        see("Add another phone (2 of 4)"); see("Swap left and right"); shot("speakers-2");
        ClientLink b = join("Pixel 8", "b", "JBL Go"), c4 = join("Galaxy S21", "c", "");
        assertEquals(4, h.p.phones().size()); shot("speakers-4");
        assertEquals(List.of(0, 1, 0, 1), h.p.phones().stream().map(x -> x.channel).collect(java.util.stream.Collectors.toList()));
        h.service.setSide(h.p.phones().get(2), Phone.BOTH); ((Switch) see("Set each speaker separately")).toggle(); idle(500); tap("Fine-tune the sync"); shot("speakers-4-apart");
        h.p.phones().get(1).offset = -40.5; h.service.saveTuning(); Thread.sleep(300);
        assertEquals(0, a.delayMs, 0); assertEquals(40.5, b.delayMs, 0.001); assertEquals(40.5, h.p.delayMs(), 0.001); assertEquals(Phone.BOTH, b.channel);
        a.stop(); Thread.sleep(400); idle(600); see("Add another phone (3 of 4)");
        a = join("Galaxy A54", "a", "Bose Flex 2");
        assertEquals(-40.5, h.p.phones().get(3).offset, 0.001); // remembered
        a.stop(); b.stop(); c4.stop();
    }
}
