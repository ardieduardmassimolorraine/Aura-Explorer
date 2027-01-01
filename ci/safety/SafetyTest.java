package com.atlascompany.aura;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** No file may be lost or changed by the Vault, a copy or a move: every byte is compared. */
public class SafetyTest {
    private static final int MIB = 1 << 20;
    private static int checks;

    public static void main(String[] args) throws Exception {
        File room = Files.createTempDirectory("aura-safety").toFile();
        Places.home = new File(room, "phone");
        Random random = new Random(7);
        File source = new File(Places.home, "source");
        int[] sizes = {0, 1, 15, MIB - 1, MIB, MIB + 1, 2 * MIB, 3 * MIB + 7, 40 * MIB};
        String[] names = {"empty", "one byte", "canción ñ.flac", "a.b.c.txt", "exact MiB.bin", "emoji 😀.jpg", "no-extension", "名前.pdf", "large.mp4"};
        for (int i = 0; i < sizes.length; i++) write(new File(source, (i % 3 == 0 ? "" : "folder " + i % 3 + "/deeper/") + names[i]), sizes[i], random);
        new File(source, "empty folder").mkdirs();
        Map<String, String> original = tree(source);
        AtomicBoolean go = new AtomicBoolean();

        // Copy, then move: the same tree arrives, and a move leaves nothing behind.
        File copies = new File(room, "copies"), moves = new File(room, "moves");
        copies.mkdirs();
        moves.mkdirs();
        File copy = FileOps.transfer(source, copies, false, FileOps.KEEP_BOTH, go, n -> { });
        same(original, tree(copy), "copy");
        File moved = FileOps.transfer(copy, moves, true, FileOps.KEEP_BOTH, go, n -> { });
        same(original, tree(moved), "move");
        check(!copy.exists(), "the moved source is gone");

        // The same name twice never writes over what is there.
        File again = FileOps.transfer(source, moves, false, FileOps.KEEP_BOTH, go, n -> { });
        check(!again.equals(moved), "a second copy gets its own name");
        same(original, tree(moved), "the first is untouched");

        // Into the Vault and back.
        Vault.dir().mkdirs();
        Vault.create("correct horse".toCharArray());
        byte[] key = Vault.key();
        int files = 0;
        for (Map.Entry<String, String> one : original.entrySet()) {
            if (one.getValue().equals("folder")) continue;
            Vault.add(key, new File(source, one.getKey()), go, n -> { });
            files++;
        }
        check(Vault.list().size() == files, "every file is listed");
        Vault.lock();
        check(!Vault.unlock("wrong horse".toCharArray()), "a wrong password is refused");
        check(Vault.unlock("correct horse".toCharArray()), "the right one opens");
        check(Vault.changePassword("correct horse".toCharArray(), "battery staple".toCharArray()), "password changed");
        Vault.lock();
        check(Vault.unlock("battery staple".toCharArray()), "the new password opens");
        key = Vault.key();
        File back = new File(room, "back");
        for (Vault.Entry e : Vault.list()) {
            File parent = new File(e.from);
            String relative = source.toURI().relativize(parent.toURI()).getPath();
            File out = Vault.export(key, e, new File(back, relative), go, n -> { });
            check(out.getName().equals(e.name), "name kept: " + e.name);
            check(hash(out).equals(hash(new File(e.from, e.name))), "identical after the Vault: " + e.name);
        }

        // Stopped half way: the original stays and nothing half-made is left.
        File big = new File(source, "large.mp4");
        for (File f : all(source)) if (f.getName().equals("large.mp4")) big = f;
        String before = hash(big);
        int blobs = Vault.dir().list().length;
        AtomicBoolean stop = new AtomicBoolean();
        fails(() -> Vault.add(Vault.key(), find(source, "large.mp4"), stop, n -> stop.set(true)), "a cancelled lock");
        check(hash(big).equals(before) && Vault.dir().list().length == blobs, "cancel leaves everything as it was");
        AtomicBoolean halt = new AtomicBoolean();
        File half = new File(room, "half");
        half.mkdirs();
        fails(() -> FileOps.transfer(big(source), half, false, FileOps.KEEP_BOTH, halt, new FileOps.Progress() {
            public void on(String n) { }
            public void add(long bytes) { halt.set(true); }
        }), "a cancelled copy");
        check(half.list().length == 0 && hash(big(source)).equals(before), "no half file after cancelling");

        // A damaged or shortened file in the Vault is reported, never handed out half.
        Vault.Entry large = null;
        for (Vault.Entry e : Vault.list()) if (e.name.equals("large.mp4")) large = e;
        File blob = new File(Vault.dir(), large.id + ".aura");
        byte[] whole = Files.readAllBytes(blob.toPath());
        for (long cut : new long[]{whole.length - 1, whole.length / 2, 5}) {
            try (RandomAccessFile f = new RandomAccessFile(blob, "rw")) { f.setLength(cut); }
            File target = new File(room, "damaged " + cut);
            Vault.Entry e = large;
            fails(() -> Vault.export(Vault.key(), e, target, go, n -> { }), "shortened to " + cut);
            check(target.list().length == 0, "nothing handed out");
            Files.write(blob.toPath(), whole);
        }
        whole[whole.length / 2] ^= 1;
        Files.write(blob.toPath(), whole);
        Vault.Entry e = large;
        File target = new File(room, "flipped");
        fails(() -> Vault.export(Vault.key(), e, target, go, n -> { }), "one changed bit");
        check(target.list().length == 0, "nothing handed out");

        FileOps.delete(room, go, n -> { });
        System.out.println("SAFETY OK: " + checks + " checks, " + files + " files");
    }

    private interface Risky { void run() throws Exception; }

    private static void fails(Risky r, String what) {
        checks++;
        try {
            r.run();
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("should have failed: " + what);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static void same(Map<String, String> a, Map<String, String> b, String what) {
        check(a.equals(b), what + ": " + a + " / " + b);
    }

    private static void write(File f, int size, Random random) throws IOException {
        f.getParentFile().mkdirs();
        byte[] data = new byte[size];
        random.nextBytes(data);
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(data); }
    }

    private static java.util.List<File> all(File root) {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] children = root.listFiles();
        if (children != null) for (File c : children) {
            out.add(c);
            out.addAll(all(c));
        }
        return out;
    }

    private static File find(File root, String name) {
        for (File f : all(root)) if (f.getName().equals(name)) return f;
        throw new AssertionError("missing " + name);
    }

    private static File big(File root) { return find(root, "large.mp4"); }

    private static String hash(File f) throws Exception {
        return java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath())));
    }

    private static Map<String, String> tree(File root) throws Exception {
        Map<String, String> out = new TreeMap<>();
        for (File f : all(root)) out.put(root.toURI().relativize(f.toURI()).getPath().replaceAll("/$", ""), f.isDirectory() ? "folder" : hash(f));
        return out;
    }
}
