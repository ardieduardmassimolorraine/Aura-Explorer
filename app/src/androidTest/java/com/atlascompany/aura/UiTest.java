package com.atlascompany.aura;

import static org.junit.Assert.fail;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.os.Environment;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.widget.EditText;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.BySelector;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Uses the app the way a person does, and keeps a picture of every screen. */
@RunWith(AndroidJUnit4.class)
public class UiTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
    private final File sd = Environment.getExternalStorageDirectory();
    private final File root = new File(sd, "AuraTest");
    private final File target = new File(sd, "AuraTarget");
    private final File shots = new File(sd, "Download/aura-shots");

    private Thread watchdog;

    /** A test that stops moving leaves behind what every thread was doing. */
    @Before public void watch() {
        watchdog = new Thread(() -> {
            try {
                Thread.sleep(150_000);
            } catch (InterruptedException finished) {
                return;
            }
            for (java.util.Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
                android.util.Log.e("AuraHang", "== " + t.getKey().getName() + " " + t.getKey().getState());
                for (StackTraceElement line : t.getValue()) android.util.Log.e("AuraHang", "   " + line);
            }
        });
        watchdog.setDaemon(true);
        watchdog.start();
    }

    @After public void rest() { watchdog.interrupt(); }

    @Before public void prepare() throws Exception {
        Fixtures.wipe(root);
        Fixtures.wipe(target);
        root.mkdirs();
        target.mkdirs();
        shots.mkdirs();
        write(new File(root, "Projects/readme.txt"), "project");
        write(new File(root, "Move me/inside.txt"), "moved by drag");
        write(new File(root, "notes.txt"), "Aura Explorer\nEdit this note.");
        write(new File(root, "report.txt"), "copied by drag");
        for (String name : new String[]{"photo.jpg", "photo2.jpg", "clip.mp4", "song.mp3", "doc.pdf", "pass.rar", "tree.zip"})
            Fixtures.copy(name, root);
        LinkSession.disconnect();
        HostSession.stop(app);
        Ui.prefs(app).edit().clear().putInt("lang", 1).putInt("zoom", 1).putBoolean("asked_notices", true).putBoolean("welcomed", true)
                .putString("last_0", root.getPath()).putString("last_1", target.getPath()).commit();
    }

    private static void write(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(text.getBytes("UTF-8")); }
    }

    private void launch() {
        app.startActivity(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        UiObject2 title = find(By.text("AURA EXPLORER"));
        if (title == null) {
            // A slow emulator can cover the app with a "not responding" box from another program.
            shot("00-blocked");
            UiObject2 wait = device.findObject(By.text("Wait"));
            if (wait != null) wait.click();
            title = find(By.text("AURA EXPLORER"));
        }
        assertNotNull("main screen", title);
        SystemClock.sleep(800);
    }

    private UiObject2 find(BySelector by) {
        return device.wait(Until.findObject(by), 8000);
    }

    /** A file in the list, scrolling to it when it is below the edge of the screen. */
    private UiObject2 row(String name) {
        UiObject2 o = device.wait(Until.findObject(By.text(name)), 2500);
        int w = device.getDisplayWidth(), h = device.getDisplayHeight();
        for (int i = 0; o == null && i < 6; i++) {
            boolean down = i < 3;
            device.swipe(w / 2, down ? h * 7 / 10 : h * 4 / 10, w / 2, down ? h * 4 / 10 : h * 7 / 10, 30);
            o = device.wait(Until.findObject(By.text(name)), 800);
        }
        if (o == null) shot("failed-missing-" + name);
        assertNotNull("not in the list: " + name, o);
        return o;
    }

    /** The text of a note: the box below its title. */
    private UiObject2 noteBody() {
        find(By.clazz(EditText.class));
        SystemClock.sleep(500);
        java.util.List<UiObject2> boxes = device.findObjects(By.clazz(EditText.class));
        return boxes.isEmpty() ? null : boxes.get(boxes.size() - 1);
    }

    private void open(String name) {
        row(name).click();
        SystemClock.sleep(700);
    }

    private void tap(BySelector by) {
        UiObject2 o = find(by);
        if (o == null) {
            // A long menu scrolls; what is wanted may be just below its edge.
            int w = device.getDisplayWidth(), h = device.getDisplayHeight();
            device.swipe(w / 2, h * 8 / 10, w / 2, h * 4 / 10, 30);
            o = find(by);
        }
        if (o == null) shot("failed-missing");
        assertNotNull("not on screen: " + by, o);
        o.click();
        SystemClock.sleep(700);
    }

    private void shot(String name) {
        SystemClock.sleep(500);
        device.takeScreenshot(new File(shots, name + ".png"));
    }

    /** When set, a picture is taken while the finger is still carrying. */
    private String carrying;

    private void drag(BySelector from, BySelector to) {
        drag(from, to, 1100);
    }

    private void drag(BySelector from, BySelector to, int hold) {
        UiObject2 a = find(from), b = find(to);
        assertNotNull("drag source " + from, a);
        assertNotNull("drag target " + to, b);
        Point p = a.getVisibleCenter(), q = b.getVisibleCenter();
        // Hold until the long press starts the drag, move, then let go.
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, p.x, p.y);
        SystemClock.sleep(hold);
        for (int i = 1; i <= 30; i++) {
            touch(down, MotionEvent.ACTION_MOVE, p.x + (q.x - p.x) * i / 30f, p.y + (q.y - p.y) * i / 30f);
            SystemClock.sleep(16);
        }
        SystemClock.sleep(200);
        if (carrying != null) device.takeScreenshot(new File(shots, carrying + ".png"));
        touch(down, MotionEvent.ACTION_UP, q.x, q.y);
        SystemClock.sleep(900);
    }

    private void touch(long down, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(e, true);
        e.recycle();
    }

    private boolean waitFor(File f) {
        for (int i = 0; i < 80 && !f.exists(); i++) SystemClock.sleep(100);
        return f.exists();
    }

    @Test public void dragFolderToOtherPanelAndMove() {
        launch();
        shot("01-panels");
        drag(By.text("Move me"), By.desc("Panel 2"));
        assertNotNull("copy or move question", find(By.text("Move here")));
        shot("02-drop-question");
        tap(By.text("Move here"));
        assertTrue("folder moved", waitFor(new File(target, "Move me/inside.txt")));
        assertTrue("source removed", !new File(root, "Move me").exists());
    }

    @Test public void dragFileOntoFolderAndCopy() {
        launch();
        // The first long press selects; a second one picks the selection up.
        row("report.txt").longClick();
        SystemClock.sleep(700);
        drag(By.text("report.txt"), By.text("Projects"));
        tap(By.text("Copy here"));
        assertTrue(waitFor(new File(root, "Projects/report.txt")));
        assertTrue("copy keeps the original", new File(root, "report.txt").exists());
    }

    @Test public void dropWithoutAskingWhenSet() {
        Ui.prefs(app).edit().putInt("drop", 1).commit();
        launch();
        // Sliding up and down selects, so the file is selected first and then carried.
        row("report.txt").longClick();
        SystemClock.sleep(700);
        drag(By.text("report.txt"), By.desc("Panel 2"));
        assertTrue(waitFor(new File(target, "report.txt")));
    }

    private void openRar(String password) {
        open("pass.rar");
        assertNotNull("contents of the archive", find(By.text("hello.txt")));
        shot("02-rar-contents");
        tap(By.text("Extract all"));
        tap(By.textStartsWith("Extract here"));
        UiObject2 field = find(By.clazz(EditText.class));
        assertNotNull("password question", field);
        // With the keyboard up, the question and its buttons must still be in view.
        field.click();
        SystemClock.sleep(1500);
        shot("03-rar-password");
        field.setText(password);
        tap(By.text("OK"));
    }

    @Test public void extractRarWithPassword() throws Exception {
        launch();
        openRar("secret");
        File big = new File(root, "pass/sub/big.bin");
        assertTrue("extracted", waitFor(new File(root, "pass/hello.txt")) && waitFor(big));
        SystemClock.sleep(1500);
        assertTrue(Fixtures.sha256(big).equals(Fixtures.manifest().get("sub/big.bin")));
        shot("04-rar-extracted");
    }

    @Test public void wrongRarPasswordExplains() {
        launch();
        openRar("nope");
        assertNotNull("error message", find(By.text("Not completed")));
        shot("05-rar-wrong-password");
        assertTrue("nothing left behind", !new File(root, "pass").exists());
    }

    @Test public void browseArchiveAndOpenOneFile() {
        launch();
        open("tree.zip");
        tap(By.text("sub"));
        assertNotNull("inside the folder", find(By.text("big.bin")));
        shot("07-archive-folder");
        device.pressBack();
        SystemClock.sleep(600);
        tap(By.text("hello.txt"));
        assertNotNull("the file opens in the editor", find(By.textContains("Hello from Aura")));
        assertTrue("nothing was extracted beside the archive", !new File(root, "tree").exists());
        shot("08-archive-file");
    }

    @Test public void extractOnlyTheChosen() {
        launch();
        open("tree.zip");
        UiObject2 one = find(By.text("hello.txt"));
        assertNotNull(one);
        one.longClick();
        SystemClock.sleep(600);
        shot("09-archive-chosen");
        tap(By.text("Extract selected (1)"));
        tap(By.textStartsWith("Extract here"));
        assertTrue("chosen file", waitFor(new File(root, "tree/hello.txt")));
        assertTrue("and only that one", !new File(root, "tree/sub").exists());
    }

    @Test public void searchGoesToTheFolder() throws Exception {
        write(new File(root, "deep/inner/needle-file.txt"), "found");
        launch();
        tap(By.desc("Search"));
        UiObject2 box = find(By.clazz(EditText.class));
        assertNotNull(box);
        box.setText("needle");
        assertNotNull("result", find(By.text("needle-file.txt")));
        shot("31-search-results");
        tap(By.desc("Show in folder"));
        assertNotNull("in its folder", find(By.text("needle-file.txt")));
        assertNotNull("the path is shown", find(By.text("inner")));
        assertNull("search closed", device.findObject(By.clazz(EditText.class)));
        shot("32-shown-in-folder");
        device.pressBack();
        assertNotNull("back to the results", find(By.desc("Show in folder")));
    }

    @Test public void changingThemeKeepsTheScreen() {
        launch();
        tap(By.desc("Theme"));
        tap(By.desc("Daylight"));
        assertNotNull("still on the files", find(By.text("notes.txt")));
        shot("33-daylight-in-place");
        tap(By.desc("Theme"));
        tap(By.desc("Midnight"));
        assertNotNull(find(By.text("AURA EXPLORER")));
    }

    @Test public void openFromAnotherApp() throws Exception {
        device.executeShellCommand("am start -W -a android.intent.action.VIEW -t application/vnd.rar -d file://"
                + new File(root, "pass.rar").getPath() + " -n " + app.getPackageName() + "/.OpenActivity");
        assertNotNull("archive contents", find(By.text("hello.txt")));
        assertNotNull("archive options", find(By.text("Extract all")));
        shot("06-open-with");
    }

    @Test public void builtInViewers() {
        launch();
        String[][] files = {{"photo.jpg", "10-photo"}, {"clip.mp4", "11-video"}, {"song.mp3", "12-audio"},
                {"doc.pdf", "13-pdf"}, {"notes.txt", "14-editor"}};
        for (String[] f : files) {
            open(f[0]);
            SystemClock.sleep(2000);
            shot(f[1]);
            assertTrue("still in Aura after " + f[0], device.hasObject(By.pkg(app.getPackageName()).depth(0)));
            if (f[0].equals("song.mp3")) assertNotNull("player queue", find(By.text("Queue")));
            device.pressBack();
            if (find(By.text("AURA EXPLORER")) == null) device.pressBack();
            UiObject2 main = find(By.text("AURA EXPLORER"));
            if (main == null) shot("failed-back-" + f[1]);
            assertNotNull("back after " + f[0], main);
        }
    }

    @Test public void toolsAndScreens() {
        launch();
        open("pass.rar");
        device.pressBack();
        SystemClock.sleep(600);
        row("photo.jpg").longClick();
        SystemClock.sleep(700);
        shot("20-selection");
        tap(By.desc("Close"));
        tap(By.desc("Search"));
        find(By.clazz(EditText.class)).setText("photo");
        SystemClock.sleep(1200);
        assertNotNull("search result", find(By.text("photo2.jpg")));
        shot("21-search");
        tap(By.desc("Back").pkg(app.getPackageName()));
        tap(By.desc("Menu"));
        tap(By.textStartsWith("View  "));
        tap(By.text("Grid"));
        shot("22-grid");
        tap(By.desc("Menu"));
        tap(By.textStartsWith("View  "));
        tap(By.text("List"));
        tap(By.text("Places"));
        shot("23-places");
        device.pressBack();
        tap(By.desc("New"));
        shot("24-new");
        device.pressBack();
        tap(By.text("Analyze"));
        SystemClock.sleep(2500);
        shot("25-analyzer");
        device.pressBack();
        tap(By.text("Home"));
        SystemClock.sleep(2500);
        for (String name : new String[]{"clip.mp4", "song.mp3"})
            assertNotNull("Home counts " + name, find(By.text("1  ·  " + Ui.size(new File(root, name).length()))));
        shot("26-home");
        tap(By.text("Images"));
        SystemClock.sleep(1500);
        shot("27-gallery");
        device.pressBack();
        device.pressBack();
        tap(By.desc("Menu"));
        tap(By.text("Settings"));
        shot("29-settings");
    }

    @Test public void detailsSayEverythingAboutAPhoto() {
        launch();
        row("photo.jpg").longClick();
        SystemClock.sleep(700);
        tap(By.desc("Details"));
        assertNotNull("general section", find(By.text("General")));
        assertNotNull("picture section", find(By.text("Resolution")));
        shot("60-details-photo");
        tap(By.text("Close"));
    }

    @Test public void aNoteIsStyledSavedAndTicked() throws Exception {
        launch();
        tap(By.desc("New"));
        tap(By.text("Markdown note"));
        UiObject2 name = find(By.clazz(EditText.class));
        assertNotNull("name question", name);
        SystemClock.sleep(800);
        shot("61-new-note-name");
        name.setText("plan");
        tap(By.text("OK"));
        UiObject2 page = noteBody();
        assertNotNull("notepad", page);
        SystemClock.sleep(1500);
        shot("62-empty-note");
        page.setText("# Plan\n\nSome **bold**, *italic*, ~~old~~ and `code`.\n\n- [ ] first task\n- [x] done task\n- bullet\n1. one\n\n> a quote\n\nSee [[readme]] and https://example.com\n\n```\nint a = 1;\n```");
        File note = new File(root, "plan.md");
        long end = SystemClock.uptimeMillis() + 8000;
        while (note.length() == 0 && SystemClock.uptimeMillis() < end) SystemClock.sleep(300);
        assertTrue("saved by itself", note.length() > 0);
        shot("63-note-writing");
        tap(By.desc("Read"));
        assertNotNull("reading page", find(By.textContains("first task")));
        shot("64-note-reading");
        // The box of the first task sits at the start of its line.
        UiObject2 reading = find(By.textContains("first task"));
        android.graphics.Rect where = reading.getVisibleBounds();
        tap(By.desc("Write"));
        tap(By.desc("More").pkg(app.getPackageName()));
        shot("65-note-menu");
        device.pressBack();
        SystemClock.sleep(500);
        tap(By.desc("Close"));
        assertNotNull("back on the files", find(By.text("plan.md")));
        shot("66-note-icon");
        assertTrue(where.height() > 0);
    }

    @Test public void listsContinueInANote() throws Exception {
        write(new File(root, "list.md"), "- [ ] milk");
        launch();
        open("list.md");
        UiObject2 page = noteBody();
        assertNotNull(page);
        page.click();
        SystemClock.sleep(800);
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END, android.view.KeyEvent.META_CTRL_ON);
        device.pressEnter();
        SystemClock.sleep(600);
        device.executeShellCommand("input text bread");
        SystemClock.sleep(2500);
        shot("67-note-list");
        byte[] read = java.nio.file.Files.readAllBytes(new File(root, "list.md").toPath());
        String text = new String(read, "UTF-8");
        assertTrue("next box was added: " + text, text.equals("- [ ] milk\n- [ ] bread"));
    }

    @Test public void settingsKeepTheAppOpen() throws Exception {
        launch();
        for (String panels : new String[]{"4", "2", "3"}) {
            tap(By.desc("Menu"));
            tap(By.text("Settings"));
            tap(By.text("Español"));
            tap(By.text("English"));
            tap(By.desc("Daylight"));
            tap(By.desc("Midnight"));
            row(panels).click();
            SystemClock.sleep(600);
            device.setOrientationLeft();
            SystemClock.sleep(1200);
            device.setOrientationNatural();
            SystemClock.sleep(1200);
            device.pressBack();
            assertNotNull("back on the files with " + panels + " panels", find(By.text("AURA EXPLORER")));
            assertNotNull("the bottom bar is still there", find(By.text("Analyze")));
            tap(By.desc("Panel " + panels));
        }
        device.unfreezeRotation();
        shot("68-after-settings");
    }

    @Test public void aDevicePanelCopiesMakesOpensAndDeletes() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-panel");
        Fixtures.wipe(pc);
        new File(pc, "Holidays").mkdirs();
        write(new File(pc, "Holidays/inside.txt"), "deeper");
        write(new File(pc, "from the pc.txt"), "hello from the computer");
        Ui.prefs(app).edit().putBoolean("ask_transfer", false).commit();
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        try {
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            tap(By.text("Show Test PC in a panel"));
            assertNotNull("the computer's files are in a panel", find(By.text("from the pc.txt")));
            shot("90-pc-panel");

            row("from the pc.txt").longClick();
            SystemClock.sleep(700);
            shot("91-pc-selected-in-panel");
            tap(By.text("Copy"));
            assertTrue("copied to the phone", waitFor(new File(root, "from the pc.txt")));

            tap(By.desc("Panel 1"));
            row("report.txt").longClick();
            SystemClock.sleep(700);
            tap(By.text("Copy"));
            assertTrue("copied to the computer", waitFor(new File(pc, "report.txt")));

            tap(By.desc("Panel 2"));
            SystemClock.sleep(2500); // the copy just made is still being highlighted
            row("Holidays").longClick();
            SystemClock.sleep(700);
            tap(By.desc("Panel 1"));
            SystemClock.sleep(300);
            tap(By.desc("Panel 2"));
            tap(By.text("Copy"));
            assertTrue("a whole folder arrives", waitFor(new File(root, "Holidays/inside.txt")));

            tap(By.desc("New"));
            tap(By.text("Folder"));
            find(By.clazz(EditText.class)).setText("made from phone");
            tap(By.text("OK"));
            assertTrue("folder made there", waitFor(new File(pc, "made from phone")));

            open("from the pc.txt");
            assertNotNull("opens a copy", find(By.textContains("hello from the computer")));
            device.pressBack();
            SystemClock.sleep(800);

            row("report.txt").longClick();
            SystemClock.sleep(700);
            tap(By.text("Delete"));
            tap(By.text("To Trash"));
            long end = SystemClock.uptimeMillis() + 8000;
            while (new File(pc, "report.txt").exists() && SystemClock.uptimeMillis() < end) SystemClock.sleep(300);
            assertTrue("deleted there", !new File(pc, "report.txt").exists());
            shot("92-pc-panel-after");
        } finally {
            computer.close();
            LinkSession.disconnect();
        }
    }

    @Test public void theOtherDeviceCanBeSearchedPackedSharedAndAnalyzed() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-tools");
        Fixtures.wipe(pc);
        write(new File(pc, "alpha/twin one.txt"), "the same words in both");
        write(new File(pc, "alpha/twin two.txt"), "the same words in both");
        write(new File(pc, "lonely.txt"), "nobody like me");
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        try {
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            tap(By.text("Show Test PC in a panel"));
            assertNotNull("the computer's files", find(By.text("lonely.txt")));

            tap(By.desc("Search"));
            find(By.clazz(EditText.class)).setText("twin");
            assertNotNull("found inside a folder over there", find(By.text("twin two.txt")));
            assertNotNull("says where in words", find(By.textContains("Test PC/alpha")));
            shot("95-pc-search");
            tap(By.desc("Back").pkg(app.getPackageName()));

            row("lonely.txt").longClick();
            SystemClock.sleep(700);
            tap(By.text("More"));
            tap(By.text("Compress to ZIP"));
            tap(By.text("OK"));
            tap(By.text("OK"));
            assertTrue("the archive is made over there", waitFor(new File(pc, "lonely.txt.zip")));
            SystemClock.sleep(3000);

            row("lonely.txt").longClick();
            SystemClock.sleep(700);
            tap(By.text("Share"));
            assertTrue("a copy is ready to share", waitFor(new File(app.getCacheDir(), "share/lonely.txt")));
            SystemClock.sleep(2500);
            shot("96-pc-share");
            device.pressBack();
            SystemClock.sleep(1000);

            tap(By.text("Analyze"));
            assertNotNull("its folders are measured", find(By.textContains("alpha")));
            SystemClock.sleep(1500);
            shot("97-pc-analyze");
            tap(By.text("Duplicates"));
            assertNotNull("copies are found over there", find(By.text("twin two.txt")));
            shot("98-pc-duplicates");
        } finally {
            computer.close();
            LinkSession.disconnect();
        }
    }

    @Test public void aDeviceOpensInThePanelItWasAskedFrom() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-chosen");
        Fixtures.wipe(pc);
        write(new File(pc, "over there.txt"), "hi");
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        try {
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            // Asked from the first panel: it has to appear there, not beside it.
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code).putExtra("panel", 0)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            tap(By.text("Show Test PC in a panel"));
            assertNotNull("its files", find(By.text("over there.txt")));
            assertNotNull("in the panel asked from", find(By.desc("Panel 1").hasDescendant(By.text("Test PC"))));
            shot("99-chosen-panel");
        } finally {
            computer.close();
            LinkSession.disconnect();
        }
    }

    private interface Check { boolean ok(); }

    private static boolean until(long millis, Check check) {
        long end = SystemClock.uptimeMillis() + millis;
        while (!check.ok()) {
            if (SystemClock.uptimeMillis() > end) return false;
            SystemClock.sleep(200);
        }
        return true;
    }

    @Test public void aDroppedConnectionComesBackByItself() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-back");
        Fixtures.wipe(pc);
        write(new File(pc, "still here.txt"), "hi");
        com.atlascompany.aura.link.FileServer shared = new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n);
        com.atlascompany.aura.link.ComputerSide first = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        com.atlascompany.aura.link.ComputerSide second = null;
        first.share(shared);
        try {
            String code = first.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            assertNotNull(find(By.text("Show Test PC in a panel")));
            byte[] key = first.key();
            first.close();
            assertNotNull("it says it is waiting", find(By.text("Waiting for Test PC to come back…")));
            shot("A5-waiting");
            second = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { }, key);
            second.share(shared);
            assertTrue("back without scanning", until(40000, () -> LinkSession.state == LinkSession.CONNECTED));
            tap(By.text("Show Test PC in a panel"));
            assertNotNull("its files again", find(By.text("still here.txt")));
            shot("A6-back");
        } finally {
            first.close();
            if (second != null) second.close();
            LinkSession.disconnect();
        }
    }

    @Test public void aVideoOnAnotherDevicePlaysWithoutBeingFetched() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-film");
        Fixtures.wipe(pc);
        pc.mkdirs();
        File film = new File(pc, "far film.mp4");
        java.nio.file.Files.copy(new File(root, "clip.mp4").toPath(), film.toPath());
        byte[] whole = java.nio.file.Files.readAllBytes(film.toPath());
        Fixtures.wipe(new File(app.getCacheDir(), "remote"));
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        RemoteSource.Factory factory = new RemoteSource.Factory();
        try {
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            tap(By.text("Show Test PC in a panel"));

            // Read from the middle, as after a jump.
            androidx.media3.datasource.DataSource source = factory.createDataSource();
            long from = whole.length / 2;
            android.net.Uri uri = RemoteSource.uri(Remote.root(Devices.LINK).child("far film.mp4", false));
            assertEquals(whole.length - from, source.open(new androidx.media3.datasource.DataSpec.Builder()
                    .setUri(uri).setPosition(from).build()));
            java.io.ByteArrayOutputStream got = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = source.read(buffer, 0, buffer.length)) != -1) got.write(buffer, 0, n);
            source.close();
            assertArrayEquals(java.util.Arrays.copyOfRange(whole, (int) from, whole.length), got.toByteArray());

            tap(By.text("far film.mp4"));
            SystemClock.sleep(3000);
            shot("A7-streaming");
            File[] fetched = new File(app.getCacheDir(), "remote").listFiles();
            assertTrue("nothing was downloaded first", fetched == null || fetched.length == 0);
        } finally {
            factory.close();
            computer.close();
            LinkSession.disconnect();
        }
    }

    private void type(int field, String value) {
        find(By.clazz(EditText.class));
        device.findObjects(By.clazz(EditText.class)).get(field).setText(value);
        SystemClock.sleep(300);
    }

    @Test public void theVaultLocksFilesAwayAndGivesThemBack() throws Exception {
        Fixtures.wipe(Vault.dir());
        Vault.lock();
        Ui.prefs(app).edit().putBoolean("vault_shots", true).commit();
        write(new File(root, "secret.txt"), "only for me");
        launch();
        row("secret.txt").longClick();
        SystemClock.sleep(700);
        tap(By.text("More"));
        tap(By.text("Move to Vault"));
        assertNotNull("a password is asked for first", find(By.textContains("There is no recovery")));
        type(0, "aura-1234");
        type(1, "aura-1234");
        shot("B0-vault-new");
        tap(By.text("Create Vault").clickable(true));
        UiObject2 inside = device.wait(Until.findObject(By.text("secret.txt")), 20000);
        if (inside == null) {
            // Says what was there instead.
            shot("failed-vault");
            device.dumpWindowHierarchy(new File(shots, "failed-vault.xml"));
            android.util.Log.e("AuraHang", "vault exists=" + Vault.exists() + " open=" + Vault.open()
                    + " files=" + java.util.Arrays.toString(Vault.dir().list()) + " original=" + new File(root, "secret.txt").exists());
        }
        assertNotNull("it is inside", inside);
        assertTrue("the readable original is gone", until(8000, () -> !new File(root, "secret.txt").exists()));
        shot("B1-vault");
        for (File f : Vault.dir().listFiles())
            assertFalse("nothing readable on the phone",
                    new String(java.nio.file.Files.readAllBytes(f.toPath()), "ISO-8859-1").contains("only for me"));
        tap(By.desc("Lock"));
        type(0, "not it");
        tap(By.text("Unlock"));
        assertNotNull("a wrong password is refused", device.wait(Until.findObject(By.text("Wrong password")), 30000));
        tap(By.text("OK"));
        type(0, "aura-1234");
        tap(By.text("Unlock"));
        device.wait(Until.findObject(By.text("secret.txt")), 30000).longClick();
        SystemClock.sleep(700);
        tap(By.text("Restore to its folder"));
        assertTrue("back where it was", waitFor(new File(root, "secret.txt")));
        assertEquals("only for me", new String(java.nio.file.Files.readAllBytes(new File(root, "secret.txt").toPath()), "UTF-8"));
        Vault.lock();
    }

    @Test public void theVaultKeepsBigFilesWhole() throws Exception {
        Fixtures.wipe(Vault.dir());
        Vault.lock();
        Vault.create("aura-1234".toCharArray());
        // The same answer as the standard function, and how long it takes here.
        byte[] salt = "0123456789abcdef".getBytes("US-ASCII");
        assertArrayEquals(javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new javax.crypto.spec.PBEKeySpec("pässword".toCharArray(), salt, 1000, 256)).getEncoded(),
                Vault.stretch("pässword".toCharArray(), salt, 1000));
        long before = SystemClock.uptimeMillis();
        Vault.unlock("aura-1234".toCharArray());
        android.util.Log.e("AuraHang", "unlock took " + (SystemClock.uptimeMillis() - before) + " ms");
        File big = new File(root, "big.bin");
        byte[] bytes = new byte[3 * (1 << 20) + 5];
        new java.util.Random(3).nextBytes(bytes);
        java.nio.file.Files.write(big.toPath(), bytes);
        java.util.concurrent.atomic.AtomicBoolean go = new java.util.concurrent.atomic.AtomicBoolean();
        Vault.Entry e = Vault.add(Vault.key(), big, go, n -> { });
        assertTrue(Vault.changePassword("aura-1234".toCharArray(), "other-99".toCharArray()));
        Vault.lock();
        assertFalse(Vault.unlock("aura-1234".toCharArray()));
        assertTrue(Vault.unlock("other-99".toCharArray()));
        File back = Vault.export(Vault.key(), e, target, go, n -> { });
        assertArrayEquals(bytes, java.nio.file.Files.readAllBytes(back.toPath()));
        // A shortened file must be noticed, not handed out as if whole.
        try (java.io.RandomAccessFile cut = new java.io.RandomAccessFile(new File(Vault.dir(), e.id + ".aura"), "rw")) {
            cut.setLength(cut.length() / 2);
        }
        try {
            Vault.export(Vault.key(), e, target, go, n -> { });
            fail("a damaged file was accepted");
        } catch (java.io.IOException expected) {
            assertNotNull(expected.getMessage());
        }
        Fixtures.wipe(Vault.dir());
        Vault.lock();
    }

    private void selectionAction(String file, String action) {
        row(file).longClick();
        SystemClock.sleep(700);
        tap(By.text("More"));
        tap(By.text(action));
    }

    @Test public void searchLooksInsideFiles() throws Exception {
        write(new File(root, "deep/inner/letter.txt"), "Meet me in Zanzibar next spring");
        launch();
        tap(By.desc("Search"));
        find(By.clazz(EditText.class)).setText("zanzibar");
        assertNotNull("not by name", find(By.text("Nothing found")));
        tap(By.text("Inside files"));
        assertNotNull("found by what it says", find(By.text("letter.txt")));
        assertNotNull("shows the words", find(By.textContains("in Zanzibar next")));
        shot("C0-inside-files");
    }

    @Test public void picturesAreConvertedAndKept() throws Exception {
        launch();
        selectionAction("photo.jpg", "Edit images");
        tap(By.text("Convert to PNG"));
        assertTrue("the copy", waitFor(new File(root, "photo.png")));
        assertTrue("the original stays", new File(root, "photo.jpg").exists());
    }

    @Test public void chosenFilesAreOrganizedByType() throws Exception {
        launch();
        selectionAction("photo.jpg", "Organize into folders");
        tap(By.text("By type"));
        assertTrue(waitFor(new File(root, "Images/photo.jpg")));
        assertFalse(new File(root, "photo.jpg").exists());
    }

    @Test public void aSevenZipArchiveHoldsWhatWasPacked() throws Exception {
        File in = new File(root, "pack/one.txt"), more = new File(root, "pack/sub/two.txt");
        write(in, "first");
        write(more, "second");
        File out = new File(root, "packed.7z"), back = new File(target, "back");
        Archives.pack(java.util.Collections.singletonList(new File(root, "pack")), out, "secret",
                new java.util.concurrent.atomic.AtomicBoolean(), n -> { });
        assertTrue("locked", Archives.needsPassword(out));
        Archives.extract(out, back, "secret", new java.util.concurrent.atomic.AtomicBoolean(), n -> { });
        assertEquals(6, new File(back, "pack/sub/two.txt").length());
        assertEquals(5, new File(back, "pack/one.txt").length());
    }

    @Test public void whatIsPackedComesOutExactlyTheSame() throws Exception {
        File pack = new File(root, "exact");
        java.util.Random random = new java.util.Random(11);
        String[] names = {"empty", "canci\u00f3n \u00f1.flac", "sub/deeper/\u540d\u524d.pdf", "sub/big.bin"};
        int[] sizes = {0, 12345, 77, 5 * 1024 * 1024 + 3};
        for (int i = 0; i < names.length; i++) {
            File f = new File(pack, names[i]);
            f.getParentFile().mkdirs();
            byte[] data = new byte[sizes[i]];
            random.nextBytes(data);
            try (FileOutputStream out = new FileOutputStream(f)) { out.write(data); }
        }
        new File(pack, "nothing inside").mkdirs();
        java.util.concurrent.atomic.AtomicBoolean go = new java.util.concurrent.atomic.AtomicBoolean();
        // Every kind is tried, and all the ones that fail are named together.
        StringBuilder wrong = new StringBuilder();
        for (String type : new String[]{"zip", "7z"}) for (String password : new String[]{"", "secret"}) {
            String what = type + (password.isEmpty() ? "" : " locked");
            File out = new File(root, "exact-" + password + "." + type), back = new File(target, "back " + what);
            try {
                Archives.pack(java.util.Collections.singletonList(pack), out, password, go, n -> { });
                Archives.extract(out, back, password, go, n -> { });
                for (int i = 0; i < names.length; i++) {
                    File there = new File(back, "exact/" + names[i]);
                    if (!there.isFile() || !java.util.Arrays.equals(java.nio.file.Files.readAllBytes(new File(pack, names[i]).toPath()),
                            java.nio.file.Files.readAllBytes(there.toPath()))) wrong.append(what).append(": ").append(names[i]).append("; ");
                }
                if (!new File(back, "exact/nothing inside").isDirectory()) wrong.append(what).append(": empty folder; ");
            } catch (IOException e) {
                android.util.Log.w("AuraVault", what, e);
                wrong.append(what).append(": ").append(e.getMessage()).append("; ");
            }
        }
        assertEquals("", wrong.toString());
    }

    @Test public void disconnectingWhileItReconnectsNeverFreezes() throws Exception {
        launch();
        // A paired device that is not there: the keeper goes round its waiting loop.
        String code = new com.atlascompany.aura.link.LinkCode(java.util.Collections.singletonList("127.0.0.1"), 9,
                new byte[32], "Gone").toString();
        Thread churn = new Thread(() -> {
            for (int i = 0; i < 150; i++) {
                Ui.prefs(app).edit().putString("paired", code).putBoolean("link_on", true).apply();
                LinkSession.resume(app);
                SystemClock.sleep(i % 7);
                LinkSession.disconnect();
            }
        });
        churn.setDaemon(true);
        churn.start();
        churn.join(60_000);
        assertFalse("stuck", churn.isAlive());
    }

    @Test public void aPausedJobWaitsAndThenFinishes() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        Tasks.Task t = Tasks.add(app, "Pause test", "", (cancel, p) -> {
            go.await();
            p.on("file");
            done.set(true);
        });
        Tasks.pause(t, true);
        go.countDown();
        SystemClock.sleep(800);
        assertFalse("held", done.get());
        Tasks.pause(t, false);
        assertTrue("went on", until(5000, done::get));
    }

    @Test public void theNewViewsAndTheMapAreShown() throws Exception {
        Ui.prefs(app).edit().putBoolean("columns", true).putBoolean("welcomed", false).commit();
        // The welcome box covers the title, so this start does not wait for it.
        app.startActivity(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        assertNotNull("welcome once", find(By.text("Welcome to Aura Explorer")));
        shot("C1-welcome");
        tap(By.text("Start"));
        assertNotNull(row("notes.txt"));
        shot("C2-details-view");
        row("photo.jpg").longClick();
        SystemClock.sleep(700);
        tap(By.text("More"));
        tap(By.text("Quick preview"));
        assertNotNull("preview", find(By.desc("Preview")));
        SystemClock.sleep(1000);
        shot("C3-preview");
        app.startActivity(new Intent(app, AnalyzerActivity.class).putExtra("path", root.getPath())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        tap(By.text("Map"));
        assertNotNull("the map", find(By.desc("Storage map")));
        SystemClock.sleep(1000);
        shot("C4-map");
        for (int look = 2; look < 4; look++) {
            Ui.prefs(app).edit().putInt("look", look).commit();
            launch();
            shot("C" + (3 + look) + "-theme");
        }
    }

    @Test public void theDropZoneGathersAndCopies() throws Exception {
        launch();
        row("report.txt").longClick();
        SystemClock.sleep(700);
        tap(By.text("More"));
        tap(By.text("Add to Drop Zone"));
        open("Projects");
        tool("Drop Zone");
        assertNotNull("what was gathered", find(By.text("report.txt")));
        shot("B2-dropzone");
        tap(By.text("Copy here"));
        assertTrue(waitFor(new File(root, "Projects/report.txt")));
    }

    @Test public void textTravelsToTheOtherDevice() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-clip");
        Fixtures.wipe(pc);
        pc.mkdirs();
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        try {
            Clips.clear(app);
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            assertNotNull(find(By.text("Show Test PC in a panel")));
            // Arriving here from the other side: it lands in the list.
            computer.clip("Test PC", "from the computer");
            app.startActivity(new Intent(app, ClipActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            assertNotNull("received", find(By.text("from the computer")));
            type(0, "from the phone");
            tap(By.text("Send to Test PC"));
            assertTrue("sent", until(8000, () -> Clips.list(app).size() == 2));
            shot("B3-clipboard");
        } finally {
            computer.close();
            LinkSession.disconnect();
        }
    }

    @Test public void aRuleSortsFilesAndTrashesOnlyWhatItSays() throws Exception {
        Ui.prefs(app).edit().remove("rules").commit();
        File inbox = new File(root, "Inbox");
        write(new File(inbox, "paper.pdf"), "pdf");
        write(new File(inbox, "tune.mp3"), "mp3");
        write(new File(inbox, "half.pdf.part"), "not yet");
        Automations.Rule r = new Automations.Rule();
        r.name = "Sort the inbox";
        r.folder = inbox.getPath();
        r.action = Automations.SORT;
        Automations.save(app, r);
        app.startActivity(new Intent(app, AutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        tap(By.text("Sort the inbox"));
        tap(By.text("Run now"));
        assertNotNull("says what it would touch", find(By.text("Matching files: 2")));
        shot("B4-rule-preview");
        tap(By.text("Run now"));
        assertTrue(waitFor(new File(inbox, "Documents/paper.pdf")));
        assertTrue(waitFor(new File(inbox, "Audio/tune.mp3")));
        assertTrue("unfinished downloads stay", new File(inbox, "half.pdf.part").exists());
        tap(By.text("New rule"));
        assertNotNull(find(By.text("Folder to watch")));
        shot("B5-rule-editor");
        Automations.remove(app, r.id);
    }

    private void tool(String name) {
        tap(By.desc("Menu"));
        tap(By.text("Tools"));
        tap(By.text(name));
    }

    @Test public void twoFoldersAreComparedAndTheMissingCopied() throws Exception {
        write(new File(target, "notes.txt"), "a different note altogether");
        write(new File(target, "only there.txt"), "from the second folder");
        launch();
        tool("Compare folders");
        assertNotNull("what only the first has", find(By.text("report.txt")));
        shot("A0-compare");
        tap(By.textStartsWith("Different"));
        assertNotNull("same name, other contents", find(By.text("notes.txt")));
        tap(By.textStartsWith("Only in B"));
        assertNotNull(find(By.text("only there.txt")));
        tap(By.textStartsWith("Copy 1"));
        assertTrue("copied across", waitFor(new File(root, "only there.txt")));
        assertNotNull("compared again", find(By.text("Nothing here")));
        shot("A1-compare-after");
    }

    @Test public void aRenameIsKeptInTheHistoryAndPanelsAsAWorkspace() throws Exception {
        History.clear(app);
        launch();
        tool("Workspaces");
        tap(By.text("Save these panels"));
        find(By.clazz(EditText.class)).setText("Study");
        tap(By.text("OK"));

        row("report.txt").longClick();
        SystemClock.sleep(700);
        tap(By.text("Rename"));
        find(By.clazz(EditText.class)).setText("renamed report.txt");
        tap(By.text("OK"));
        assertTrue(waitFor(new File(root, "renamed report.txt")));
        tool("History");
        assertNotNull("written down", find(By.text("Renamed report.txt")));
        shot("A2-history");
        device.pressBack();
        SystemClock.sleep(700);

        open("Projects");
        assertNotNull(find(By.text("readme.txt")));
        tool("Workspaces");
        shot("A3-workspaces");
        tap(By.text("Study"));
        assertNotNull("back where it was saved", find(By.text("notes.txt")));
    }

    @Test public void aSecondPhoneJoinsAndShowsInAPanel() throws Exception {
        File other = new File(app.getCacheDir(), "other-phone");
        Fixtures.wipe(other);
        other.mkdirs();
        write(new File(other, "on the other phone.txt"), "hi");
        com.atlascompany.aura.link.PhoneSide second = new com.atlascompany.aura.link.PhoneSide(other, f -> { });
        try {
            launch();
            tap(By.desc("Menu"));
            tap(By.text("Connect a PC or phone"));
            tap(By.text("Show my code"));
            assertNotNull("a code to scan", find(By.desc("QR")));
            shot("93-my-code");
            com.atlascompany.aura.link.LinkCode mine = com.atlascompany.aura.link.LinkCode.parse(HostSession.code);
            assertNotNull("readable code: " + HostSession.code, mine);
            com.atlascompany.aura.link.LinkCode local = new com.atlascompany.aura.link.LinkCode(
                    java.util.Collections.singletonList("127.0.0.1"), mine.port, mine.key, mine.name);
            new Thread(() -> {
                try {
                    second.connect(local, "Second Phone");
                    second.serve();
                } catch (Exception ignored) { }
            }).start();
            assertNotNull("joined", find(By.text("Connected to Second Phone")));
            boolean seen = false;
            try (com.atlascompany.aura.link.PhoneBrowser back = new com.atlascompany.aura.link.PhoneBrowser(local, "127.0.0.1", "Second Phone")) {
                for (com.atlascompany.aura.link.Requester.Item i : back.list("AuraTest").items) seen |= i.name.equals("notes.txt");
            }
            assertTrue("the second phone sees this one", seen);
            tap(By.text("Show Second Phone in a panel"));
            assertNotNull("this phone sees the second", find(By.text("on the other phone.txt")));
            shot("94-second-phone-panel");
        } finally {
            second.close();
            HostSession.stop(app);
        }
    }

    @Test public void backGoesUpOneFolder() {
        launch();
        open("Projects");
        assertNotNull(find(By.text("readme.txt")));
        device.pressBack();
        assertNotNull("system back", find(By.text("notes.txt")));
        open("Projects");
        tap(By.desc("Up one folder").pkg(app.getPackageName()));
        assertNotNull("arrow in the path", find(By.text("notes.txt")));
        open("Projects");
        shot("40-inside-folder");
        int w = device.getDisplayWidth(), h = device.getDisplayHeight();
        device.swipe(w / 4, h / 2, w * 3 / 4, h / 2, 12);
        UiObject2 back = find(By.text("notes.txt"));
        if (back == null) shot("failed-swipe");
        assertNotNull("swipe right", back);
    }

    @Test public void fourPanelsCopyToTheChosenOne() {
        Ui.prefs(app).edit().putInt("panels", 2).commit();
        launch();
        assertNotNull("fourth panel", find(By.desc("Panel 4")));
        row("report.txt").longClick();
        SystemClock.sleep(700);
        shot("41-four-panels-selection");
        tap(By.text("Copy"));
        tap(By.textStartsWith("Panel 2   ·"));
        assertTrue(waitFor(new File(target, "report.txt")));
    }

    @Test public void slideSelectsSeveralFiles() {
        launch();
        drag(By.text("doc.pdf"), By.text("pass.rar"));
        assertNotNull("three selected", find(By.text("3 selected")));
        shot("42-slide-select");
        tap(By.desc("Select all"));
        assertNotNull("everything", find(By.textContains("selected")));
        shot("43-select-all");
    }

    @Test public void pinchChangesBetweenListAndGrid() {
        launch();
        find(By.desc("Files 1")).pinchOpen(0.8f, 1200);
        SystemClock.sleep(900);
        assertTrue("pinching out makes a grid", Ui.zoom(app) == 2);
        shot("44-grid-small");
        find(By.desc("Files 1")).pinchOpen(0.8f, 1200);
        SystemClock.sleep(900);
        assertTrue("bigger icons", Ui.zoom(app) == 3);
        shot("45-grid-medium");
        find(By.desc("Files 1")).pinchClose(0.8f, 1200);
        SystemClock.sleep(900);
        assertTrue("pinching in goes back", Ui.zoom(app) == 2);
    }

    @Test public void dialogsAndLandscape() throws Exception {
        launch();
        tap(By.desc("Menu"));
        tap(By.text("Theme"));
        shot("50-theme-picker");
        device.pressBack();
        tap(By.desc("Menu"));
        shot("51-menu");
        device.pressBack();
        open("Projects");
        device.setOrientationLeft();
        SystemClock.sleep(1500);
        assertNotNull("both panels side by side", find(By.desc("Files 2")));
        shot("52-landscape");
        device.setOrientationNatural();
        SystemClock.sleep(1000);
        device.unfreezeRotation();
    }

    @Test public void slidingOnTheVideoChangesVolume() {
        android.media.AudioManager audio = (android.media.AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        launch();
        open("clip.mp4");
        SystemClock.sleep(1500);
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0);
        int w = device.getDisplayWidth(), h = device.getDisplayHeight();
        device.swipe(w * 3 / 4, h * 65 / 100, w * 3 / 4, h * 30 / 100, 30);
        SystemClock.sleep(300);
        shot("11b-volume");
        assertTrue("slide up on the right raises the volume", audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) > 0);
        device.swipe(w / 4, h * 65 / 100, w / 4, h * 30 / 100, 30);
        SystemClock.sleep(200);
        shot("11c-brightness");
    }

    @Test public void selectModePicksByTapping() {
        launch();
        tap(By.desc("Menu"));
        tap(By.text("Select files"));
        tap(By.text("notes.txt"));
        tap(By.text("report.txt"));
        assertNotNull("two picked", find(By.text("2 selected")));
        tap(By.desc("Invert selection"));
        assertNotNull("the others", find(By.textContains("selected")));
        shot("46-inverted");
        tap(By.desc("Select all"));
        tap(By.desc("Select all"));
        assertNotNull("nothing left selected", find(By.text("0 selected")));
        tap(By.desc("Close"));
        assertNotNull(find(By.text("AURA EXPLORER")));
    }

    @Test public void searchByDate() {
        assertTrue("date set", new File(root, "notes.txt").setLastModified(new java.util.GregorianCalendar(2005, 8, 4).getTimeInMillis()));
        launch();
        tap(By.desc("Search"));
        find(By.clazz(EditText.class)).setText("2005");
        assertNotNull("found by its year", find(By.text("notes.txt")));
        shot("47-search-date");
        assertTrue("only that year", !device.hasObject(By.text("report.txt")));
    }

    @Test public void duplicatesAreFound() throws Exception {
        write(new File(root, "Projects/copy of notes.txt"), "Aura Explorer\nEdit this note.");
        launch();
        tap(By.text("Analyze"));
        SystemClock.sleep(2500);
        tap(By.text("Duplicates"));
        assertNotNull("the copy", find(By.text("copy of notes.txt")));
        shot("48-duplicates");
    }

    /** The real link between the app and the computer's code, over the emulator's own network. */
    @Test public void computerManagesThePhone() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> phone = new java.util.concurrent.atomic.AtomicReference<>();
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", phone::set);
        try {
            launch();
            tap(By.desc("Menu"));
            tap(By.text("Connect a PC or phone"));
            shot("60-connect");
            device.pressBack();
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertNotNull("connected", find(By.text("Connected to Test PC")));
            shot("61-connected");
            boolean listed = false;
            for (com.atlascompany.aura.link.ComputerSide.Item i : computer.list("AuraTest").items) listed |= i.name.equals("notes.txt");
            assertTrue("sees the files", listed);
            java.util.concurrent.atomic.AtomicBoolean go = new java.util.concurrent.atomic.AtomicBoolean();
            File here = new File(app.getCacheDir(), "from-phone.bin");
            here.delete();
            computer.download("AuraTest/pass.rar", here, go, n -> { });
            assertTrue("download is identical", Fixtures.sha256(here).equals(Fixtures.sha256(new File(root, "pass.rar"))));
            String saved = computer.upload(here, "AuraTest", go, n -> { });
            assertTrue("upload arrived", Fixtures.sha256(new File(root, saved)).equals(Fixtures.sha256(here)));
            computer.rename("AuraTest/" + saved, "renamed by pc.bin");
            assertTrue("renamed", new File(root, "renamed by pc.bin").exists());
            computer.delete("AuraTest/renamed by pc.bin");
            assertTrue("gone to the Trash", !new File(root, "renamed by pc.bin").exists());
            tap(By.text("Disconnect"));
            assertNotNull("disconnected", find(By.text("Scan QR code")));
        } finally {
            computer.close();
        }
    }

    @Test public void gridOfThreeInBothThemes() {
        Ui.prefs(app).edit().remove("zoom").commit();
        launch();
        assertTrue("starts as a grid of three", Ui.zoom(app) == 3);
        shot("70-midnight");
        tap(By.desc("Panel 2"));
        shot("71-midnight-panel2");
        tap(By.desc("Panel 1"));
        tap(By.desc("Add panel"));
        assertNotNull("third panel", find(By.desc("Panel 3")));
        shot("72-midnight-three");
        tap(By.desc("Panel 1"));
        row("notes.txt").longClick();
        SystemClock.sleep(700);
        shot("73-midnight-selection");
        Ui.prefs(app).edit().putInt("look", 1).putInt("panels", 0).commit();
        launch();
        shot("74-daylight");
        tap(By.desc("Panel 2"));
        shot("75-prisma-panel2");
        tap(By.desc("Panel 1"));
        row("notes.txt").longClick();
        SystemClock.sleep(700);
        shot("76-prisma-selection");
    }

    @Test public void holdingLongerCarriesToTheOtherPanel() {
        Ui.prefs(app).edit().remove("zoom").putInt("drop", 1).commit();
        launch();
        row("report.txt");
        // One single touch: hold, keep holding, then carry it to the other tab.
        drag(By.text("report.txt"), By.desc("Panel 2"), 2600);
        assertTrue("carried in one go", waitFor(new File(target, "report.txt")));
    }

    @Test public void aFolderKeepsItsOwnIconInsideItself() throws Exception {
        Ui.prefs(app).edit().putInt("look", 4).remove("zoom").commit();
        File projects = new File(root, "Projects");
        File ini = new File(projects, "desktop.ini");
        // As Windows would have left it: two bytes a letter, with a note of its own.
        java.nio.file.Files.write(ini.toPath(), "\uFEFF[.ShellClassInfo]\r\nInfoTip=A\u00f1os\r\n".getBytes("UTF-16LE"));
        android.graphics.Bitmap picture = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888);
        picture.eraseColor(0xFF2E9E6B);

        FolderIcons.set(projects, picture);
        File icon = FolderIcons.of(projects);
        assertNotNull("the folder names its icon", icon);
        android.graphics.Bitmap back = FolderIcons.load(icon);
        assertNotNull("the phone can read the icon file", back);
        assertEquals(256, back.getWidth());
        String text = new String(java.nio.file.Files.readAllBytes(ini.toPath()), "UTF-16LE");
        assertTrue(text, text.contains("InfoTip=A\u00f1os") && text.contains("IconResource=.aura-icon.ico,0"));

        launch();
        row("Projects");
        SystemClock.sleep(1500);
        assertNull("kept out of sight", device.findObject(By.text("desktop.ini")));
        shot("A4-folder-icon");

        File moved = new File(target, "Projects");
        assertTrue(projects.renameTo(moved));
        assertNotNull("the icon goes with the folder", FolderIcons.of(moved));

        FolderIcons.remove(moved);
        assertNull(FolderIcons.of(moved));
        assertFalse(new File(moved, ".aura-icon.ico").exists());
        assertTrue("what was not ours stays", new File(moved, "desktop.ini").exists());
    }

    @Test public void musicTagsAreEditedAndAndroidReadsThem() throws Exception {
        File song = new File(root, "song.mp3");
        launch();
        row("song.mp3").longClick();
        SystemClock.sleep(700);
        tap(By.text("More"));
        tap(By.text("Edit music tags"));
        assertNotNull("the screen", find(By.text("MUSIC TAGS")));
        device.findObjects(By.clazz(EditText.class)).get(1).setText("Ardi Atlas");
        SystemClock.sleep(500);
        shot("B1-music-tags");
        UiObject2 save = device.findObject(By.text("Save tags"));
        if (save == null) {
            device.pressBack();
            SystemClock.sleep(600);
        }
        tap(By.text("Save tags"));
        long end = SystemClock.uptimeMillis() + 8000;
        while (!"Ardi Atlas".equals(AudioTags.read(song).artist) && SystemClock.uptimeMillis() < end) SystemClock.sleep(300);
        assertEquals("Ardi Atlas", AudioTags.read(song).artist);

        android.graphics.Bitmap picture = android.graphics.Bitmap.createBitmap(400, 400, android.graphics.Bitmap.Config.ARGB_8888);
        picture.eraseColor(0xFFB00020);
        java.io.ByteArrayOutputStream jpeg = new java.io.ByteArrayOutputStream();
        picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, jpeg);
        AudioTags.Tags change = new AudioTags.Tags();
        change.title = "Canción de prueba";
        change.cover = jpeg.toByteArray();
        change.coverWidth = change.coverHeight = 400;
        File wave = new File(root, "tone.wav");
        int samples = 16000;
        java.nio.ByteBuffer w = java.nio.ByteBuffer.allocate(44 + samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        w.put("RIFF".getBytes()).putInt(36 + samples * 2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1);
        w.putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(samples * 2);
        java.nio.file.Files.write(wave.toPath(), w.array());
        for (File f : new File[]{song, wave}) {
            AudioTags.write(f, change);
            android.media.MediaMetadataRetriever m = new android.media.MediaMetadataRetriever();
            m.setDataSource(f.getPath());
            String length = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            assertTrue(f.getName() + " still plays", length != null && Integer.parseInt(length) > 500);
            if (f == song) {
                assertEquals("Canción de prueba", m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE));
                assertNotNull("cover seen by the phone", m.getEmbeddedPicture());
            }
            m.release();
            assertEquals("Canción de prueba", AudioTags.read(f).title);
        }
    }

    @Test public void aNoteTakesTheNameOfItsTitle() throws Exception {
        launch();
        open("notes.txt");
        UiObject2 heading = find(By.desc("Title"));
        assertNotNull("title on the page", heading);
        heading.setText("Big ideas");
        SystemClock.sleep(600);
        shot("B2-note-title");
        tap(By.desc("Close"));
        File renamed = new File(root, "Big ideas.txt");
        assertTrue(waitFor(renamed));
        assertFalse(new File(root, "notes.txt").exists());
        assertEquals("Aura Explorer\nEdit this note.", new String(java.nio.file.Files.readAllBytes(renamed.toPath()), "UTF-8"));
    }

    @Test public void backupsColorsAndTemplates() throws Exception {
        File projects = new File(root, "Projects");
        FolderIcons.setColor(projects, 0xFF3B82F6);
        assertEquals(0xFF3B82F6, FolderIcons.color(projects));
        launch();
        row("Projects");
        SystemClock.sleep(1500);
        shot("B3-folder-color");
        FolderIcons.remove(projects);
        assertEquals(0, FolderIcons.color(projects));
        assertFalse(new File(projects, "desktop.ini").exists());

        Ui.prefs(app).edit().putString("pins", "/a/b").putString("paired", "secret").commit();
        File saved = Backup.save(app);
        String text = new String(java.nio.file.Files.readAllBytes(saved.toPath()), "UTF-8");
        assertFalse("pairing stays private", text.contains("secret"));
        Ui.prefs(app).edit().putString("pins", "").putInt("look", 1).commit();
        Backup.restore(app, text);
        assertEquals("/a/b", Ui.prefs(app).getString("pins", ""));
        saved.delete();

        Automations.Rule r = new Automations.Rule();
        r.name = "Keep";
        r.folder = projects.getPath();
        r.target = target.getPath();
        r.action = Automations.BACKUP;
        assertNull(Automations.problem(r));
        File zip = Automations.backup(app, r, new java.util.concurrent.atomic.AtomicBoolean());
        try (java.util.zip.ZipFile made = new java.util.zip.ZipFile(zip)) {
            assertNotNull(made.getEntry("Projects/readme.txt"));
        }
        assertTrue("the original stays", new File(projects, "readme.txt").exists());

        Templates.Template music = Templates.list(app).get(0);
        File made = new File(root, "New song");
        assertTrue(Templates.create(music, made));
        assertEquals(music.folders.size(), made.listFiles().length);
        assertFalse("never over an existing folder", Templates.create(music, made));
        assertTrue(Templates.save(app, "Mine", made));
        assertEquals("Mine", Templates.list(app).get(Templates.list(app).size() - 1).name);
    }

    @Test public void themesAndSpanish() {
        for (int theme = 1; theme < Ui.THEMES.length; theme++) {
            Ui.prefs(app).edit().putInt("look", theme).commit();
            Ui.prefs(app).edit().remove("zoom").commit();
            launch();
            shot("30-theme-" + Ui.THEMES[theme].name);
        }
        Ui.prefs(app).edit().putInt("look", 0).putInt("lang", 2).commit();
        launch();
        shot("31-spanish");
        assertNotNull("Spanish labels", find(By.text("Lugares")));
    }

    @Test public void selectionStaysWhileVisitingTheOtherPanel() {
        launch();
        row("notes.txt").longClick();
        SystemClock.sleep(700);
        tap(By.desc("Panel 2"));
        shot("80-other-panel");
        tap(By.desc("Panel 1"));
        assertNotNull("still selected", find(By.text("1 selected")));
    }

    @Test public void renamesSeveralAtOnce() {
        launch();
        row("photo.jpg").longClick();
        SystemClock.sleep(700);
        tap(By.text("photo2.jpg"));
        tap(By.text("Rename"));
        assertNotNull("rename screen", find(By.text("RENAME 2 ITEMS")));
        device.findObjects(By.clazz(EditText.class)).get(0).setText("Trip {n}");
        SystemClock.sleep(700);
        shot("81-batch-rename");
        tap(By.text("Rename 2"));
        assertTrue("renamed", waitFor(new File(root, "Trip 1.jpg")) && waitFor(new File(root, "Trip 2.jpg")));
        shot("82-after-rename");
    }

    @Test public void musicStaysAsAMiniPlayer() {
        launch();
        open("song.mp3");
        SystemClock.sleep(1500);
        device.pressBack();
        assertNotNull("mini player", find(By.desc("Now playing")));
        shot("83-mini-player");
    }

    /** The phone looking at, and copying from, the computer's files. */
    @Test public void phoneManagesTheComputer() throws Exception {
        File pc = new File(app.getCacheDir(), "pc");
        Fixtures.wipe(pc);
        new File(pc, "Holidays").mkdirs();
        write(new File(pc, "from the pc.txt"), "hello from the computer");
        java.util.concurrent.atomic.AtomicReference<String> phone = new java.util.concurrent.atomic.AtomicReference<>();
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", phone::set);
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        try {
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            tap(By.text("Browse in one list"));
            assertNotNull("computer file", find(By.text("from the pc.txt")));
            shot("62-pc-files");
            find(By.text("from the pc.txt")).click();
            SystemClock.sleep(700);
            shot("63-pc-selected");
            tap(By.text("To phone"));
            File arrived = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "from the pc.txt");
            assertTrue("copied to the phone", waitFor(arrived));
            arrived.delete();
        } finally {
            computer.close();
            LinkSession.disconnect();
        }
    }


    @Test public void tappingCopySendsToTheOtherPanel() {
        launch();
        row("report.txt").longClick();
        SystemClock.sleep(700);
        shot("85-one-bar");
        tap(By.text("Copy"));
        tap(By.text("Copy"));
        assertTrue(waitFor(new File(target, "report.txt")));
    }

    @Test public void holdingCutStaysToPasteInAnotherFolder() {
        launch();
        row("report.txt").longClick();
        SystemClock.sleep(700);
        find(By.text("Cut")).longClick();
        SystemClock.sleep(700);
        open("Projects");
        shot("86-ready-to-paste");
        tap(By.textStartsWith("Paste 1"));
        assertTrue(waitFor(new File(root, "Projects/report.txt")));
        assertTrue("moved", !new File(root, "report.txt").exists());
    }

    @Test public void thePictureItselfIsCarried() {
        Ui.prefs(app).edit().remove("zoom").putInt("drop", 1).commit();
        launch();
        row("photo.jpg");
        SystemClock.sleep(1500);
        carrying = "84-carrying";
        drag(By.text("photo.jpg"), By.desc("Panel 2"), 2600);
        assertTrue(waitFor(new File(target, "photo.jpg")));
    }


    @Test public void trashButtonsStayInsideTheBox() {
        launch();
        row("report.txt").longClick();
        SystemClock.sleep(700);
        tap(By.text("Delete"));
        SystemClock.sleep(700);
        shot("87-delete");
        android.graphics.Rect trash = find(By.text("To Trash")).getVisibleBounds();
        android.graphics.Rect cancel = find(By.text("Cancel")).getVisibleBounds();
        assertTrue("stacked", trash.bottom <= cancel.top);
        assertTrue("inside", trash.left > 0 && trash.right < device.getDisplayWidth());
        tap(By.text("To Trash"));
        SystemClock.sleep(1500);
        assertTrue(!new File(root, "report.txt").exists());
    }

    @Test public void theBarFitsWhatIsSelected() {
        launch();
        // An archive in the middle of the list, so no scrolling is still going on when it is held.
        row("pass.rar").longClick();
        SystemClock.sleep(700);
        shot("89-archive-bar");
        assertNotNull("an archive can be opened from the bar", find(By.text("Extract")));
        tap(By.desc("Close"));
        row("notes.txt").longClick();
        SystemClock.sleep(700);
        assertNotNull("a file can be shared from the bar", find(By.text("Share")));
        shot("90-file-bar");
    }

    @Test public void tagsFollowAFileWhenItIsRenamed() {
        launch();
        row("report.txt").longClick();
        SystemClock.sleep(700);
        tap(By.text("More"));
        tap(By.text("Tags"));
        tap(By.text("Work"));
        shot("C1-tag-sheet");
        tap(By.text("OK"));
        assertTrue("tagged", until(5000, () -> FileTags.of(new File(root, "report.txt")).contains("Work")));
        SystemClock.sleep(700);
        shot("C2-tagged-in-list");

        row("report.txt").longClick();
        SystemClock.sleep(700);
        tap(By.text("Rename"));
        find(By.clazz(EditText.class)).setText("renamed.txt");
        tap(By.text("OK"));
        assertTrue(waitFor(new File(root, "renamed.txt")));
        assertTrue("the tag went along", until(5000, () -> FileTags.of(new File(root, "renamed.txt")).contains("Work")));

        tap(By.text("Places"));
        tap(By.text("Tags"));
        tap(By.textStartsWith("Work"));
        assertNotNull("listed under its tag", find(By.text("renamed.txt")));
        shot("C3-by-tag");
    }

    @Test public void aComputerFolderIsKeptOnThePhone() throws Exception {
        File pc = new File(app.getCacheDir(), "pc-kept");
        Fixtures.wipe(pc);
        write(new File(pc, "Album/one.txt"), "first");
        write(new File(pc, "Album/deeper/two.txt"), "second");
        File kept = new File(sd, "Aura Sync/Test PC/Album");
        Fixtures.wipe(new File(sd, "Aura Sync"));
        com.atlascompany.aura.link.ComputerSide computer = new com.atlascompany.aura.link.ComputerSide("Test PC", name -> { });
        computer.share(new com.atlascompany.aura.link.FileServer(pc, f -> { }, File::delete, n -> n));
        try {
            String code = computer.code(java.util.Collections.singletonList("127.0.0.1")).toString();
            app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            tap(By.text("Keep a folder on this phone"));
            tap(By.text("Album"));
            shot("C4-choose-folder");
            tap(By.text("Keep this folder"));
            assertTrue("copied", waitFor(new File(kept, "one.txt")));
            assertTrue("with what is inside", waitFor(new File(kept, "deeper/two.txt")));
            assertNotNull("says it is up to date", device.wait(Until.findObject(By.textStartsWith("Up to date")), 10000));
            shot("C5-kept");

            write(new File(kept, "from phone.txt"), "made here");
            assertTrue("goes to the computer", until(40_000, () -> new File(pc, "Album/from phone.txt").length() == 9));
            write(new File(pc, "Album/one.txt"), "first, changed");
            assertTrue("comes to the phone", until(40_000, () -> new File(kept, "one.txt").length() == 14));

            computer.close();
            assertNotNull("still there without the computer",
                    device.wait(Until.findObject(By.textStartsWith("On this phone.")), 20000));
            shot("C6-computer-off");
            tap(By.text("Open Album"));
            assertNotNull("opens with the computer off", find(By.text("one.txt")));
        } finally {
            computer.close();
            for (KeptFolders.Folder f : KeptFolders.list(app)) KeptFolders.remove(app, f);
            LinkSession.disconnect();
        }
    }

    @Test public void aFailedConnectionSaysWhy() {
        String code = new com.atlascompany.aura.link.LinkCode(java.util.Collections.singletonList("127.0.0.1"), 1,
                new byte[32], "Test PC").toString();
        app.startActivity(new Intent(app, LinkActivity.class).putExtra("code", code)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        assertNotNull("says what happened at the address", find(By.textContains("127.0.0.1: answered, but Aura is not open there")));
        assertNotNull("an address can be typed", find(By.text("Add the computer's address")));
        shot("C7-why");
        LinkSession.disconnect();
    }
}
