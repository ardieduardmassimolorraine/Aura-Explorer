package com.atlascompany.aura.link;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps a folder of the other device and one here alike. Nothing is ever destroyed: a replaced file
 * goes to the trash of its side, a file changed on both sides is kept twice, and deleting a file on
 * one side leaves the other one where it is. Every copy is checked against a fingerprint.
 */
public final class FolderSync {
    public interface Bin { void discard(File file) throws IOException; }

    public interface Watcher {
        /** A file arrived or left here. */
        void changed(File file);
    }

    public static final class Result {
        public int fetched, sent, conflicts;
        public final List<String> problems = new ArrayList<>();
    }

    private final Requester there;
    private final String remoteRoot;
    private final File localRoot, memory;
    private final Bin bin;
    private final Watcher watcher;
    private final AtomicBoolean cancel;
    /** What both sides looked like when they were last alike, by lower-case path. */
    private final Properties known = new Properties();
    private final Set<String> seen = new HashSet<>();
    private final Result result = new Result();
    private boolean complete = true;

    public FolderSync(Requester there, String remoteRoot, File localRoot, File memory, Bin bin, Watcher watcher, AtomicBoolean cancel) {
        this.there = there;
        this.remoteRoot = remoteRoot;
        this.localRoot = localRoot;
        this.memory = memory;
        this.bin = bin;
        this.watcher = watcher;
        this.cancel = cancel;
    }

    public Result run() throws IOException {
        if (memory.isFile()) try (InputStream in = new FileInputStream(memory)) {
            known.load(in);
        }
        // The whole copy gone means it is to be fetched again, not that every file was deleted on purpose.
        if (!localRoot.isDirectory()) {
            known.clear();
            if (!localRoot.mkdirs()) throw new IOException("Cannot create the folder on this phone");
        }
        try {
            folder("", true, true);
            if (complete) for (String key : new ArrayList<>(known.stringPropertyNames()))
                if (!seen.contains(key)) known.remove(key);
        } finally {
            save();
        }
        return result;
    }

    private void save() throws IOException {
        File part = new File(memory.getPath() + ".new");
        try (OutputStream out = new FileOutputStream(part)) {
            known.store(out, null);
        }
        if (!part.renameTo(memory)) throw new IOException("Cannot remember what was copied");
    }

    private static String join(String folder, String name) { return folder.isEmpty() ? name : folder + "/" + name; }

    private static String lower(String s) { return s.toLowerCase(Locale.ROOT); }

    private static boolean ignored(String name) {
        String n = lower(name);
        return n.startsWith(".") || n.startsWith("~$") || n.endsWith(".part") || n.equals("desktop.ini") || n.equals("thumbs.db");
    }

    /** Names Windows refuses would come back changed, and then be copied over and over. */
    static boolean allowedThere(String name) {
        return !name.matches("(?s).*[<>:\"/\\\\|?*\\x00-\\x1f].*") && !name.endsWith(".") && !name.endsWith(" ")
                && !name.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?");
    }

    private void folder(String rel, boolean remoteThere, boolean localThere) throws IOException {
        stopIfAsked();
        Map<String, Requester.Item> remote = new LinkedHashMap<>();
        if (remoteThere) {
            List<Requester.Item> items = there.list(join(remoteRoot, rel)).items;
            // A listing cut short must not be read as files that are missing over there.
            if (items.size() >= 4000) {
                complete = false;
                result.problems.add("Too many files in one folder: " + (rel.isEmpty() ? "." : rel));
                return;
            }
            for (Requester.Item i : items) if (!ignored(i.name)) remote.put(lower(i.name), i);
        }
        Map<String, File> local = new LinkedHashMap<>();
        if (localThere) {
            File[] files = new File(localRoot, rel).listFiles();
            if (files == null) throw new IOException("Cannot read " + (rel.isEmpty() ? localRoot.getName() : rel));
            for (File f : files)
                if (!ignored(f.getName()) && !Files.isSymbolicLink(f.toPath())) local.put(lower(f.getName()), f);
        }
        Set<String> names = new LinkedHashSet<>(remote.keySet());
        names.addAll(local.keySet());
        for (String name : names) {
            stopIfAsked();
            Requester.Item r = remote.get(name);
            File l = local.get(name);
            String real = r != null ? r.name : l.getName(), path = join(rel, real), key = lower(path);
            seen.add(key);
            try {
                if (r != null && l != null && r.folder != l.isDirectory())
                    result.problems.add("A file and a folder share the name " + path);
                else if (r != null ? r.folder : l.isDirectory()) subfolder(path, key, r != null, l != null);
                else file(rel, key, r, l);
            } catch (Requester.Refused no) {
                complete = false;
                result.problems.add(path + ": " + no.getMessage());
            } catch (IOException e) {
                if (!there.connected() || cancel.get()) throw e;
                complete = false;
                result.problems.add(path + ": " + e.getMessage());
            }
            if (!there.connected()) throw new IOException("The computer disconnected");
        }
    }

    private void subfolder(String path, String key, boolean remoteThere, boolean localThere) throws IOException {
        boolean before = "d".equals(known.getProperty(key));
        // New on one side: make it on the other, even when empty. Removed on one side: leave it removed.
        if (!before && !localThere && remoteThere) {
            here(path);
            localThere = true;
        } else if (!before && localThere && !remoteThere) {
            overThere(path);
            remoteThere = true;
        }
        known.setProperty(key, "d");
        folder(path, remoteThere, localThere);
    }

    private File here(String rel) throws IOException {
        File f = rel.isEmpty() ? localRoot : new File(localRoot, rel);
        if (!f.isDirectory() && !f.mkdirs()) throw new IOException("Cannot create " + rel);
        return f;
    }

    /** Makes sure the folder exists over there and returns its full path. */
    private String overThere(String rel) throws IOException {
        String at = remoteRoot;
        if (rel.isEmpty()) return at;
        for (String part : rel.split("/")) {
            if (!allowedThere(part)) throw new IOException("This name is not allowed on the computer");
            boolean found = false;
            for (Requester.Item i : there.list(at).items)
                if (i.folder && i.name.equalsIgnoreCase(part)) {
                    at = join(at, i.name);
                    found = true;
                    break;
                }
            if (!found) at = join(at, there.mkdir(at, part));
        }
        return at;
    }

    private static boolean same(String[] stamp, int at, long size, long modified) {
        return Long.parseLong(stamp[at]) == size && Math.abs(Long.parseLong(stamp[at + 1]) - modified) <= 2000;
    }

    private void remember(String key, File l, long size, long modified) {
        known.setProperty(key, l.length() + ":" + l.lastModified() + ":" + size + ":" + modified);
    }

    private void file(String rel, String key, Requester.Item r, File l) throws IOException {
        String saved = known.getProperty(key);
        String[] before = saved == null || saved.equals("d") ? null : saved.split(":");
        if (r != null && l != null) {
            boolean here = before == null || !same(before, 0, l.length(), l.lastModified());
            boolean away = before == null || !same(before, 2, r.size, r.modified);
            if (!here && !away) return;
            String remotePath = join(join(remoteRoot, rel), r.name);
            if (before != null && away && !here) fetch(rel, key, r, l);
            else if (before != null && here && !away) send(rel, key, l, r);
            else if (l.length() == r.size && fingerprint(l).equals(there.hash(remotePath, 0, r.size))) remember(key, l, r.size, r.modified);
            else both(rel, key, r, l);
        } else if (r != null) {
            // Known and unchanged over there: it was removed here, and stays removed here.
            if (before == null || !same(before, 2, r.size, r.modified)) fetch(rel, key, r, null);
        } else if (before == null || !same(before, 0, l.length(), l.lastModified())) send(rel, key, l, null);
    }

    /** Changed on both sides: this phone's file gets a second name and both are kept on both sides. */
    private void both(String rel, String key, Requester.Item r, File l) throws IOException {
        int dot = l.getName().lastIndexOf('.');
        String name = l.getName(), base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        File mine = FileServer.unused(l.getParentFile(), base + " (phone copy)" + ext);
        if (!l.renameTo(mine)) throw new IOException("Could not keep both copies");
        watcher.changed(l);
        watcher.changed(mine);
        result.conflicts++;
        known.remove(key);
        fetch(rel, key, r, null);
        String other = join(rel, mine.getName());
        seen.add(lower(other));
        send(rel, lower(other), mine, null);
    }

    private void fetch(String rel, String key, Requester.Item r, File old) throws IOException {
        File folder = here(rel);
        if (folder.getUsableSpace() < r.size + 50_000_000L) throw new IOException("Not enough space on this phone");
        String from = join(join(remoteRoot, rel), r.name);
        File fresh = new File(folder, ".aura-sync-" + System.nanoTime());
        File target = old != null ? old : new File(folder, r.name);
        long size = old == null ? 0 : old.length(), modified = old == null ? 0 : old.lastModified();
        try {
            there.download(from, fresh, cancel, n -> { });
            if (!fingerprint(fresh).equals(there.hash(from, 0, fresh.length()))) throw new IOException("It changed while copying");
            if (old != null && (old.length() != size || old.lastModified() != modified))
                throw new IOException("It changed while copying");
            fresh.setLastModified(r.modified);
            if (target.exists()) {
                if (old == null) throw new IOException("A new file with this name appeared");
                bin.discard(target);
            }
            if (target.exists() || !fresh.renameTo(target)) throw new IOException("Could not save the file");
        } finally {
            fresh.delete();
        }
        remember(key, target, r.size, r.modified);
        result.fetched++;
        watcher.changed(target);
    }

    private void send(String rel, String key, File l, Requester.Item old) throws IOException {
        if (!allowedThere(l.getName())) {
            result.problems.add("This name is not allowed on the computer: " + l.getName());
            return;
        }
        String folder = overThere(rel);
        long size = l.length(), modified = l.lastModified();
        String saved = there.upload(l, folder, cancel, n -> { });
        String sent = join(folder, saved);
        boolean keep = false;
        try {
            if (!fingerprint(l).equals(there.hash(sent, 0, size)) || l.length() != size)
                throw new IOException("It changed while copying");
            if (old != null) {
                // The new one is safely there before the old one goes to the trash.
                there.delete(join(folder, old.name));
                keep = true;
                there.rename(sent, old.name);
            } else if (!saved.equals(l.getName())) throw new IOException("The computer would rename it");
            keep = true;
        } finally {
            if (!keep && there.connected()) try {
                there.delete(sent);
            } catch (IOException leftover) {
                // Stays over there as a second copy; nothing is lost.
            }
        }
        known.setProperty(key, size + ":" + modified + ":" + size + ":" + modified);
        result.sent++;
    }

    static String fingerprint(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] piece = new byte[1 << 17];
            for (int n; (n = in.read(piece)) > 0; ) hash.update(piece, 0, n);
            return new java.math.BigInteger(1, hash.digest()).toString(16);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("Cannot compare files here");
        }
    }

    private void stopIfAsked() throws IOException {
        if (cancel.get()) throw new IOException("Cancelled");
    }
}
