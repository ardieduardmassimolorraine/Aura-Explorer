package com.atlascompany.aura;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicBoolean;

/** Copy, move and delete. A source is removed only after its copy is complete. */
final class FileOps {
    static final int KEEP_BOTH = 0, REPLACE = 1, SKIP = 2;

    interface Progress {
        void on(String name);
        default void total(long bytes) { }
        default void add(long bytes) { }
    }

    static boolean isInside(File child, File parent) throws IOException {
        String c = child.getCanonicalPath(), p = parent.getCanonicalPath();
        return c.equals(p) || c.startsWith(p.endsWith("/") ? p : p + "/");
    }

    static File unique(File f) {
        if (!f.exists()) return f;
        String name = f.getName(), base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && !f.isDirectory()) { base = name.substring(0, dot); ext = name.substring(dot); }
        int i = 2;
        File out;
        do { out = new File(f.getParentFile(), base + " (" + i++ + ")" + ext); } while (out.exists());
        return out;
    }

    static long sizeOf(File f, AtomicBoolean cancel) {
        if (cancel.get() || Files.isSymbolicLink(f.toPath())) return 0;
        if (!f.isDirectory()) return f.length();
        long sum = 0;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) sum += sizeOf(c, cancel);
        return sum;
    }

    interface Moved { void moved(File from, File to); }

    /** Told where something went, so that what is remembered about it can follow. */
    static volatile Moved moves;

    /** Returns what arrived, or null if nothing did. */
    static File transfer(File src, File destDir, boolean move, int conflict, AtomicBoolean cancel, Progress p) throws IOException {
        if (src.isDirectory() && isInside(destDir, src))
            throw new IOException("Cannot put a folder inside itself: " + src.getName());
        File target = new File(destDir, src.getName());
        if (target.exists() && target.getCanonicalPath().equals(src.getCanonicalPath())) {
            if (move || conflict != KEEP_BOTH) return null;
        }
        if (target.exists()) {
            if (conflict == SKIP) return null;
            if (conflict == KEEP_BOTH) target = unique(target);
        }
        if (!(move && !target.exists() && src.renameTo(target))) copy(src, target, move, conflict, cancel, p);
        Moved told = moves;
        if (move && told != null && !src.exists()) told.moved(src, target);
        return target;
    }

    private static void copy(File src, File target, boolean move, int conflict, AtomicBoolean cancel, Progress p) throws IOException {
        check(cancel);
        p.on(src.getName());
        if (Files.isSymbolicLink(src.toPath())) return;
        if (src.isDirectory()) {
            if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Cannot create folder " + target.getName());
            File[] children = src.listFiles();
            if (children == null) throw new IOException("Cannot read " + src.getName());
            for (File c : children) copy(c, new File(target, c.getName()), move, conflict, cancel, p);
            if (move) src.delete(); // only succeeds when everything inside was moved
            return;
        }
        if (target.exists() && conflict == SKIP) return;
        if (target.isDirectory()) throw new IOException("A folder already uses the name " + target.getName());
        File part = unique(new File(target.getParentFile(), ".aura-part-" + System.nanoTime()));
        long expected = src.length(), copied = 0;
        try {
            try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[1 << 18];
                int n;
                while ((n = in.read(buf)) > 0) { check(cancel); out.write(buf, 0, n); copied += n; p.add(n); }
                // Before an original is removed, its copy must be on the disk, not only in memory.
                if (move) out.getFD().sync();
            }
            if (copied < expected || part.length() != copied) throw new IOException("The copy is not complete: " + src.getName());
            part.setLastModified(src.lastModified());
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (part.exists()) part.delete();
        }
        if (move && !src.delete()) throw new IOException("Copied, but could not remove " + src.getName());
    }

    static void delete(File f, AtomicBoolean cancel, Progress p) throws IOException {
        check(cancel);
        if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) delete(c, cancel, p);
        }
        p.on(f.getName());
        if (!f.delete() && f.exists()) throw new IOException("Cannot delete " + f.getName());
    }

    static void check(AtomicBoolean cancel) throws IOException {
        if (cancel.get()) throw new IOException("Cancelled");
    }
}
