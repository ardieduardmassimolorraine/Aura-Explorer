import com.atlascompany.aura.link.ComputerSide;
import com.atlascompany.aura.link.FileServer;
import com.atlascompany.aura.link.FolderSync;
import com.atlascompany.aura.link.LinkCode;
import com.atlascompany.aura.link.PhoneBrowser;
import com.atlascompany.aura.link.PhoneSide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/** Folder sync through the real link, both ends on this machine. */
public class SyncTest {
    static int checks;
    static File pc, phone, bin, memory;
    static PhoneBrowser line;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
        System.out.println("ok  " + what);
    }

    static void put(File root, String path, String text) throws IOException {
        File f = new File(root, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes("UTF-8"));
    }

    static String read(File root, String path) throws IOException {
        File f = new File(root, path);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), "UTF-8") : null;
    }

    static FolderSync.Result sync() throws IOException {
        FolderSync.Result r = new FolderSync(line, "Docs", phone, memory, f -> {
            if (!f.renameTo(FileServer.unused(bin, f.getName()))) throw new IOException("bin");
        }, f -> { }, new AtomicBoolean()).run();
        for (String p : r.problems) System.out.println("    problem: " + p);
        return r;
    }

    public static void main(String[] args) throws Exception {
        File base = Files.createTempDirectory("sync").toFile();
        pc = new File(base, "pc");
        phone = new File(base, "phone/Docs");
        bin = new File(base, "phoneBin");
        File pcBin = new File(base, "pcBin");
        memory = new File(base, "memory");
        bin.mkdirs();
        pcBin.mkdirs();
        put(pc, "Docs/a.txt", "one");
        put(pc, "Docs/sub/ñandú.txt", "two");
        new File(pc, "Docs/empty").mkdirs();
        byte[] big = new byte[2 * 1024 * 1024 + 5];
        new Random(3).nextBytes(big);
        Files.write(new File(pc, "Docs/big.bin").toPath(), big);

        ComputerSide computer = new ComputerSide("PC", n -> { });
        computer.share(new FileServer(pc, f -> { }, f -> f.renameTo(FileServer.unused(pcBin, f.getName())), n -> n));
        computer.addresses = () -> Arrays.asList("192.168.1.9", "100.90.1.2");
        LinkCode code = computer.code(Collections.singletonList("127.0.0.1"));
        PhoneSide side = new PhoneSide(new File(base, "phone"), f -> { });
        side.connect(code, "Phone");
        Thread serving = new Thread(() -> { try { side.serve(); } catch (Exception ended) { } });
        serving.setDaemon(true);
        serving.start();
        for (int i = 0; !computer.connected() && i < 100; i++) Thread.sleep(20);
        line = new PhoneBrowser(code, "127.0.0.1", "Phone");

        check(line.addresses().equals(Arrays.asList("192.168.1.9", "100.90.1.2")), "the computer tells its addresses");
        try {
            new PhoneSide(phone.getParentFile(), f -> { }).connect(new LinkCode(code.hosts, 1, code.key, "x"), "Phone");
            check(false, "closed port");
        } catch (PhoneSide.Unreachable u) {
            check(u.hosts.get(0).equals("127.0.0.1") && u.why.get(0) == PhoneSide.Unreachable.REFUSED, "a closed port is explained");
        }

        FolderSync.Result r = sync();
        check(r.fetched == 3 && r.sent == 0 && r.problems.isEmpty(), "first copy brings everything");
        check("one".equals(read(phone, "a.txt")) && "two".equals(read(phone, "sub/ñandú.txt")), "names and folders arrive");
        check(Arrays.equals(Files.readAllBytes(new File(phone, "big.bin").toPath()), big), "a big file arrives whole");
        check(new File(phone, "empty").isDirectory(), "an empty folder arrives");
        r = sync();
        check(r.fetched + r.sent + r.conflicts == 0, "nothing is copied twice");

        put(pc, "Docs/a.txt", "one changed on the computer");
        r = sync();
        check(r.fetched == 1 && "one changed on the computer".equals(read(phone, "a.txt")), "a change there comes here");
        check("one".equals(read(bin, "a.txt")), "the replaced file is in the trash");

        put(phone, "a.txt", "changed on the phone");
        put(phone, "new/from phone.txt", "three");
        r = sync();
        check(r.sent == 2 && "changed on the phone".equals(read(pc, "Docs/a.txt")), "a change here goes there");
        check("three".equals(read(pc, "Docs/new/from phone.txt")), "a new folder goes there");
        check("one changed on the computer".equals(read(pcBin, "a.txt")), "the computer's old file is in its trash");
        check(!new File(pc, "Docs/a (2).txt").exists(), "no spare copy is left");
        r = sync();
        check(r.fetched + r.sent + r.conflicts == 0, "and then it rests");

        put(pc, "Docs/a.txt", "computer side wins nothing");
        put(phone, "a.txt", "phone side, also changed!");
        r = sync();
        check(r.conflicts == 1, "a change on both sides is noticed");
        check("computer side wins nothing".equals(read(phone, "a.txt"))
                && "phone side, also changed!".equals(read(phone, "a (phone copy).txt"))
                && "phone side, also changed!".equals(read(pc, "Docs/a (phone copy).txt")), "both are kept on both sides");

        new File(phone, "a (phone copy).txt").delete();
        new File(pc, "Docs/sub/ñandú.txt").delete();
        r = sync();
        check(new File(pc, "Docs/a (phone copy).txt").exists() && new File(phone, "sub/ñandú.txt").exists(),
                "deleting on one side keeps the other side");
        check(!new File(phone, "a (phone copy).txt").exists() && !new File(pc, "Docs/sub/ñandú.txt").exists(),
                "and what was deleted does not come back");
        r = sync();
        check(r.fetched + r.sent == 0, "still not after another round");

        put(phone, "what?.txt", "x");
        r = sync();
        check(r.problems.size() == 1 && r.sent == 0, "a name Windows refuses is reported, not sent");
        new File(phone, "what?.txt").delete();

        try {
            new FolderSync(line, "Gone", new File(base, "phone/Gone"), new File(base, "m2"), f -> { }, f -> { }, new AtomicBoolean()).run();
            check(false, "missing folder");
        } catch (IOException expected) {
            check(true, "a folder that is not there changes nothing");
        }

        line.close();
        side.close();
        computer.close();
        System.out.println("SyncTest: " + checks + " checks passed");
    }
}
