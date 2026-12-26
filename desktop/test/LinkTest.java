import com.atlascompany.aura.link.ComputerSide;
import com.atlascompany.aura.link.LinkCode;
import com.atlascompany.aura.link.PhoneSide;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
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

        side.close();
        serving.join(3000);
        refused("after the phone leaves", () -> computer.list(""));
        check(connected.get() == null, "the computer notices");
        computer.close();
        System.out.println("LINK OK");
    }
}
