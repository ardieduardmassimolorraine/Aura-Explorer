package com.atlascompany.aura;

import com.atlascompany.aura.link.FileServer;
import com.atlascompany.aura.link.Requester;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Copies and moves where at least one end is another device. Nothing over there is ever overwritten,
 * and a move removes the original, to a Trash, only after all of it has arrived. Not for the main thread.
 */
final class RemoteOps {
    /** A listing is cut off at this many, so a folder this large is never removed after moving. */
    private static final int FULL = 4000;

    static void transfer(File context, List<File> files, File dest, boolean move, int conflict,
                         AtomicBoolean cancel, FileOps.Progress p, List<String> made) throws Exception {
        long total = 0;
        for (File f : files) total += size(f, cancel);
        p.total(total);
        int left = 0;
        for (File f : files) {
            FileOps.check(cancel);
            p.on(f.getName());
            if (Remote.is(f) && Remote.is(dest)) {
                Remote from = Remote.of(f), to = Remote.of(dest);
                if ((to.rel + "/").startsWith(from.rel + "/") && to.device.equals(from.device) && from.isDirectory())
                    throw new IOException(L.t("Cannot put a folder inside itself"));
                if (from.device.equals(to.device) && move) {
                    Devices.requester(from.device).move(from.rel, to.rel);
                    made.add(from.getName());
                    continue;
                }
                // Between two devices, or a copy on the same one: through this phone.
                File room = new File(context, "relay-" + System.nanoTime());
                try {
                    if (!room.mkdirs()) throw new IOException(L.t("Not enough space"));
                    boolean whole = down(from, room, FileOps.KEEP_BOTH, cancel, p);
                    File here = new File(room, from.getName());
                    String name = up(here, to, cancel, p);
                    if (name != null) made.add(name);
                    if (move && whole) Devices.requester(from.device).delete(from.rel);
                    else if (move) left++;
                } finally {
                    FileOps.delete(room, new AtomicBoolean(), x -> { });
                }
            } else if (Remote.is(f)) {
                Remote from = Remote.of(f);
                File target = new File(dest, from.getName());
                if (target.exists() && conflict == FileOps.SKIP) continue;
                if (target.exists() && conflict == FileOps.KEEP_BOTH) target = FileOps.unique(target);
                boolean whole = down(from, target, conflict, cancel, p, true);
                made.add(target.getName());
                if (move && whole) Devices.requester(from.device).delete(from.rel);
                else if (move) left++;
            } else {
                Remote to = Remote.of(dest);
                boolean whole = !hasHidden(f);
                String name = up(f, to, cancel, p);
                if (name != null) made.add(name);
                // The original goes to this phone's Trash, never straight away.
                if (move && whole) {
                    File trash = Places.trash();
                    if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException(L.t("Cannot create Trash"));
                    if (!f.renameTo(FileServer.unused(trash, f.getName()))) left++;
                } else if (move) left++;
            }
        }
        if (left > 0) throw new IOException(L.t("Copied. Some originals were kept because not everything could be moved."));
    }

    /** Brings files here, each under its own name; same names from different folders are numbered. */
    static void fetch(List<File> files, File room, AtomicBoolean cancel, FileOps.Progress p, List<File> here) throws Exception {
        if (!room.isDirectory() && !room.mkdirs()) throw new IOException(L.t("Not enough space"));
        for (File f : files) {
            File target = FileServer.unused(room, f.getName());
            down(Remote.of(f), target, FileOps.KEEP_BOTH, cancel, p, true);
            here.add(target);
        }
    }

    static void compress(File context, List<File> files, Remote dest, String name, String password,
                         AtomicBoolean cancel, FileOps.Progress p, List<String> made) throws Exception {
        File room = new File(context, "zip-" + System.nanoTime()), source = new File(room, "files");
        try {
            if (!source.mkdirs()) throw new IOException(L.t("Not enough space"));
            long total = 0;
            for (File f : files) total += size(f, cancel);
            // Fetching, packing and sending back each count the files once.
            p.total(total * 3);
            List<File> here = new ArrayList<>();
            fetch(files, source, cancel, p, here);
            File out = new File(room, name);
            Archives.pack(here, out, password, cancel, new FileOps.Progress() {
                @Override public void total(long bytes) { }
                @Override public void on(String file) { p.on(file); }
                @Override public void add(long bytes) { p.add(bytes); }
            });
            made.add(Devices.requester(dest.device).upload(out, dest.rel, cancel, p::add));
        } finally {
            FileOps.delete(room, new AtomicBoolean(), x -> { });
        }
    }

    static void extract(File context, Remote archive, String password, AtomicBoolean cancel, FileOps.Progress p,
                        List<String> made) throws Exception {
        File room = new File(context, "unzip-" + System.nanoTime());
        try {
            List<File> here = new ArrayList<>();
            // Fetching, opening and sending back are shown on one bar.
            p.total(archive.length() * 3);
            fetch(java.util.Collections.singletonList(archive), room, cancel, p, here);
            File out = new File(room, Archives.folderName(here.get(0)));
            Archives.extract(here.get(0), out, password, cancel, new FileOps.Progress() {
                @Override public void total(long bytes) { }
                @Override public void on(String file) { p.on(file); }
                @Override public void add(long bytes) { p.add(bytes); }
            });
            made.add(up(out, Remote.of(archive.getParentFile()), cancel, p));
        } finally {
            FileOps.delete(room, new AtomicBoolean(), x -> { });
        }
    }

    private static long size(File f, AtomicBoolean cancel) throws Exception {
        FileOps.check(cancel);
        if (!Remote.is(f)) return FileOps.sizeOf(f, cancel);
        if (!f.isDirectory()) return f.length();
        Remote r = Remote.of(f);
        long sum = 0;
        for (Requester.Item i : Devices.requester(r.device).list(r.rel).items)
            if (Remote.safe(i.name)) sum += i.folder ? size(r.child(i), cancel) : i.size;
        return sum;
    }

    /** Fetches into a room of its own, under the same name. */
    private static boolean down(Remote from, File room, int conflict, AtomicBoolean cancel, FileOps.Progress p) throws Exception {
        return down(from, new File(room, from.getName()), conflict, cancel, p, true);
    }

    /** True when everything that was listed arrived. */
    private static boolean down(Remote from, File target, int conflict, AtomicBoolean cancel, FileOps.Progress p, boolean top) throws Exception {
        FileOps.check(cancel);
        p.on(from.getName());
        Requester other = Devices.requester(from.device);
        if (from.isDirectory()) {
            if (!target.isDirectory() && !target.mkdirs()) throw new IOException(L.t("Could not create it"));
            List<Requester.Item> items = other.list(from.rel).items;
            boolean whole = items.size() < FULL;
            for (Requester.Item i : items) {
                if (!Remote.safe(i.name)) {
                    whole = false;
                    continue;
                }
                File to = new File(target, i.name);
                if (to.exists() && !i.folder && conflict == FileOps.SKIP) {
                    whole = false;
                    continue;
                }
                if (to.exists() && !i.folder && conflict == FileOps.KEEP_BOTH) to = FileOps.unique(to);
                whole &= down(from.child(i), to, conflict, cancel, p, false);
            }
            return whole;
        }
        if (target.isDirectory()) throw new IOException(L.t("A folder already uses that name"));
        other.download(from.rel, target, cancel, p::add);
        if (from.lastModified() > 0) target.setLastModified(from.lastModified());
        return true;
    }

    /** Sends a file or a whole folder; returns the name it got over there. */
    private static String up(File from, Remote to, AtomicBoolean cancel, FileOps.Progress p) throws Exception {
        FileOps.check(cancel);
        p.on(from.getName());
        if (Files.isSymbolicLink(from.toPath()) || from.getName().startsWith(".")) return null;
        Requester other = Devices.requester(to.device);
        if (!from.isDirectory()) return other.upload(from, to.rel, cancel, p::add);
        String name = other.mkdir(to.rel, from.getName());
        Remote inside = to.child(name, true);
        File[] children = from.listFiles();
        if (children == null) throw new IOException(L.t("Cannot open this folder"));
        for (File c : children) up(c, inside, cancel, p);
        return name;
    }

    private static boolean hasHidden(File f) {
        if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath())) return true;
        File[] children = f.isDirectory() ? f.listFiles() : null;
        if (children != null) for (File c : children) if (hasHidden(c)) return true;
        return false;
    }
}
