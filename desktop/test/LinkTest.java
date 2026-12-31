import com.atlascompany.aura.link.ComputerSide;
import com.atlascompany.aura.link.LinkCode;
import com.atlascompany.aura.link.FileServer;
import com.atlascompany.aura.link.PhoneBrowser;
import com.atlascompany.aura.link.PhoneSide;
import com.atlascompany.aura.link.Renamer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.Collections;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Runs both ends of the link against temporary folders. */
public class LinkTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok  " + what);
    }

    interface Action { void run() throws Exception; }

    static void refused(String what, Action a) throws Exception {
        try {
            a.run();
        } catch (IOException expected) {
            check(true, what + " (" + expected.getMessage() + ")");
            return;
        }
        throw new AssertionError("was allowed: " + what);
    }

    public static void main(String[] args) throws Exception {
        File phone = Files.createTempDirectory("phone").toFile();
        File pc = Files.createTempDirectory("pc").toFile();
        File shared = new File(phone, "shared");
        new File(shared, "DCIM").mkdirs();
        Files.write(new File(phone, "secret.txt").toPath(), "no".getBytes());
        byte[] big = new byte[3 * 1024 * 1024 + 17];
        new Random(7).nextBytes(big);
        Files.write(new File(shared, "DCIM/big.bin").toPath(), big);

        AtomicReference<String> connected = new AtomicReference<>();
        ComputerSide computer = new ComputerSide("Test PC", connected::set);
        LinkCode code = LinkCode.parse(computer.code(Collections.singletonList("127.0.0.1")).toString());
        check(code != null && code.name.equals("Test PC"), "the code can be read back");

        LinkCode wrong = new LinkCode(code.hosts, code.port, new byte[32], "x");
        refused("a wrong key gets nothing", () -> new PhoneSide(shared, f -> { }).connect(wrong, "Thief"));
        check(!computer.connected(), "and is not counted as a phone");

        PhoneSide side = new PhoneSide(shared, f -> { });
        side.connect(code, "Test phone");
        Thread serving = new Thread(() -> {
            try {
                side.serve();
            } catch (Exception ended) {
            }
        });
        serving.start();
        for (int i = 0; i < 100 && connected.get() == null; i++) Thread.sleep(20);
        check("Test phone".equals(connected.get()) && side.computer().equals("Test PC"), "both ends know each other");

        check(computer.list("").items.size() == 1 && computer.list("DCIM").items.get(0).size == big.length, "listing");
        AtomicBoolean go = new AtomicBoolean();
        File got = new File(pc, "big.bin");
        computer.download("DCIM/big.bin", got, go, n -> { });
        check(Arrays.equals(big, Files.readAllBytes(got.toPath())), "download is identical");
        String whole = new java.math.BigInteger(1, java.security.MessageDigest.getInstance("SHA-256").digest(big)).toString(16);
        check(computer.hash("DCIM/big.bin", 0, big.length).equals(whole), "fingerprint worked out over there");
        check(computer.upload(got, "DCIM", go, n -> { }).equals("big (2).bin"), "upload never overwrites");
        check(Arrays.equals(big, Files.readAllBytes(new File(shared, "DCIM/big (2).bin").toPath())), "upload is identical");

        check(computer.mkdir("", "From PC").equals("From PC"), "new folder");
        computer.rename("From PC", "Renamed");
        check(new File(shared, "Renamed").isDirectory(), "rename");
        computer.delete("DCIM/big (2).bin");
        check(new File(shared, ".AuraTrash/big (2).bin").exists(), "delete goes to the Trash");

        refused("reading outside the storage", () -> computer.download("../secret.txt", new File(pc, "s"), go, n -> { }));
        refused("listing outside the storage", () -> computer.list(".."));
        refused("a name with a path in it", () -> computer.mkdir("", "../out"));
        refused("deleting the whole storage", () -> computer.delete(""));
        side.allowChanges(false);
        refused("changes when they are off", () -> computer.delete("Renamed"));
        check(computer.list("DCIM").items.size() == 1, "reading still works, no half files left");
        side.allowChanges(true);
        AtomicBoolean stop = new AtomicBoolean();
        refused("cancelling an upload", () -> computer.upload(got, "Renamed", stop, n -> stop.set(true)));
        check(new File(shared, "Renamed").list().length == 0, "leaves nothing behind");

        // The other way round: the phone looks at the computer on a second line.
        Files.write(new File(pc, ".hidden").toPath(), "x".getBytes());
        refused("browsing while the computer shares nothing", () -> new PhoneBrowser(code, "127.0.0.1", "Test phone"));
        File binned = new File(phone, "bin");
        binned.mkdirs();
        computer.share(new FileServer(pc, f -> { }, f -> f.renameTo(new File(binned, f.getName())), n -> n));
        PhoneBrowser browser = new PhoneBrowser(code, "127.0.0.1", "Test phone");
        check(browser.list("").items.size() == 1, "the phone lists the computer, hidden files aside");
        File back = new File(phone, "back.bin");
        browser.download("big.bin", back, go, n -> { });
        check(Arrays.equals(big, Files.readAllBytes(back.toPath())), "phone downloads from the computer");
        check(browser.upload(back, "", go, n -> { }).equals("back.bin"), "phone uploads to the computer");
        browser.rename("back.bin", "from phone.bin");
        check(new File(pc, "from phone.bin").exists(), "phone renames on the computer");
        String box = browser.mkdir("", "box");
        browser.move("from phone.bin", box);
        check(new File(pc, "box/from phone.bin").exists(), "phone moves files on the computer");
        refused("a folder cannot go inside itself", () -> browser.move(box, box));
        browser.move("box/from phone.bin", "");
        browser.delete(box);
        browser.delete("from phone.bin");
        check(new File(binned, "from phone.bin").exists(), "phone deletes into the computer's bin");
        refused("hidden files stay private", () -> browser.download(".hidden", new File(phone, "h"), go, n -> { }));
        refused("outside the shared folder", () -> browser.list("../.."));

        StringBuilder heard = new StringBuilder();
        refused("text where none is taken", () -> computer.clip("Test PC", "hi"));
        FileServer.clipboard = (from, text) -> heard.append(from).append(':').append(text).append(';');
        computer.clip("Test PC", "héllo ñ");
        browser.clip("Test phone", "back");
        check(heard.toString().equals("Test PC:héllo ñ;Test phone:back;"), "text travels both ways");

        side.close();
        serving.join(3000);
        refused("after the phone leaves", () -> computer.list(""));
        check(connected.get() == null, "the computer notices");
        Thread.sleep(200);
        refused("browsing ends with the link", () -> browser.list(""));
        computer.close();

        // The next day: the same key, so the phone comes back without scanning.
        ComputerSide again = new ComputerSide("Test PC", connected::set, computer.key());
        PhoneSide returning = new PhoneSide(shared, f -> { });
        returning.connect(code, "Test phone");
        for (int i = 0; i < 100 && connected.get() == null; i++) Thread.sleep(20);
        check("Test phone".equals(connected.get()), "a paired phone comes back with the old code");
        returning.close();
        again.close();
        renaming();
        System.out.println("LINK OK");
    }

    static void renaming() throws Exception {
        File dir = Files.createTempDirectory("names").toFile();
        List<File> files = new ArrayList<>();
        for (String n : new String[]{"IMG_1.JPG", "IMG_2.JPG", "IMG_3.JPG"}) {
            File f = new File(dir, n);
            Files.write(f.toPath(), n.getBytes());
            files.add(f);
        }
        Renamer.Rules r = new Renamer.Rules();
        r.find = "img_";
        r.replace = "trip-";
        r.scope = 0;
        check(Renamer.preview(files, r).get(0).equals("trip-1.JPG"), "find and replace keeps the extension");
        r.regex = true;
        r.find = "IMG_(\\d)";
        r.replace = "$1 photo";
        check(Renamer.preview(files, r).get(2).equals("3 photo.JPG"), "expressions with groups");
        r = new Renamer.Rules();
        r.pattern = "Holiday {n}";
        r.digits = 3;
        r.scope = 2;
        r.letters = 1;
        List<String> names = Renamer.preview(files, r);
        check(names.get(1).equals("holiday 002.jpg"), "numbering and lower case: " + names.get(1));
        List<File> done = Renamer.apply(files, names);
        check(done.get(2).getName().equals("holiday 003.jpg") && done.get(2).exists(), "applied");
        List<String> swap = Arrays.asList("holiday 002.jpg", "holiday 001.jpg", "holiday 003.jpg");
        List<File> swapped = Renamer.apply(done, swap);
        check(new String(Files.readAllBytes(swapped.get(0).toPath())).equals("IMG_1.JPG")
                && swapped.get(0).getName().equals("holiday 002.jpg"), "two names can swap");
        check(Renamer.problems(swapped, Arrays.asList("a", "A", "b"))[1], "repeated names are refused");
        check(Renamer.problems(swapped, Arrays.asList("holiday 003.jpg", "x", "holiday 003.jpg"))[0], "taken names are refused");
        refused("nothing changes when one name is bad", () -> Renamer.apply(swapped, Arrays.asList("ok", "a/b", "ok2")));
        check(swapped.get(0).exists() && !new File(dir, "ok").exists(), "all or nothing");
    }
}
