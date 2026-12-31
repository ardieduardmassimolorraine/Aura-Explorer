package com.atlascompany.aura;

import net.sf.sevenzipjbinding.ICryptoGetTextPassword;
import net.sf.sevenzipjbinding.IOutCreateArchive7z;
import net.sf.sevenzipjbinding.IOutCreateCallback;
import net.sf.sevenzipjbinding.IOutItem7z;
import net.sf.sevenzipjbinding.ISequentialInStream;
import net.sf.sevenzipjbinding.SevenZip;
import net.sf.sevenzipjbinding.SevenZipException;
import net.sf.sevenzipjbinding.impl.OutItemFactory;
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream;
import net.sf.sevenzipjbinding.impl.RandomAccessFileOutStream;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Makes 7z archives; with a password the names inside are hidden too. */
final class SevenZ {
    private static final class Entry {
        final File file;
        final String path;
        Entry(File file, String path) { this.file = file; this.path = path; }
    }

    static void create(List<File> sources, File out, String password, AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        Archives.engine();
        List<Entry> entries = new ArrayList<>();
        for (File f : sources) gather(f, f.getName(), out.getCanonicalPath(), entries, cancel);
        boolean done = false;
        try (RandomAccessFile raf = new RandomAccessFile(out, "rw");
             IOutCreateArchive7z archive = SevenZip.openOutArchive7z()) {
            raf.setLength(0);
            archive.setLevel(5);
            Feed feed = password == null || password.isEmpty() ? new Feed(entries, cancel, p) : new Locked(entries, cancel, p, password);
            if (feed instanceof Locked) archive.setHeaderEncryption(true);
            try {
                archive.createArchive(new RandomAccessFileOutStream(raf), entries.size(), feed);
            } finally {
                feed.close();
            }
            done = true;
        } catch (SevenZipException e) {
            FileOps.check(cancel);
            throw new IOException(e.getMessage(), e);
        } finally {
            if (!done) out.delete();
        }
    }

    private static void gather(File f, String path, String self, List<Entry> into, AtomicBoolean cancel) throws IOException {
        FileOps.check(cancel);
        if (Files.isSymbolicLink(f.toPath()) || f.getCanonicalPath().equals(self)) return;
        into.add(new Entry(f, path));
        if (!f.isDirectory()) return;
        File[] children = f.listFiles();
        if (children == null) throw new IOException(L.t("Cannot open this folder"));
        for (File c : children) gather(c, path + "/" + c.getName(), self, into, cancel);
    }

    private static class Feed implements IOutCreateCallback<IOutItem7z> {
        private final List<Entry> entries;
        private final AtomicBoolean cancel;
        private final FileOps.Progress p;
        private RandomAccessFile open;
        private long reported;

        Feed(List<Entry> entries, AtomicBoolean cancel, FileOps.Progress p) {
            this.entries = entries; this.cancel = cancel; this.p = p;
        }

        @Override public IOutItem7z getItemInformation(int index, OutItemFactory<IOutItem7z> factory) {
            Entry e = entries.get(index);
            IOutItem7z item = factory.createOutItem();
            item.setPropertyPath(e.path);
            item.setPropertyIsDir(e.file.isDirectory());
            item.setDataSize(e.file.isDirectory() ? 0L : e.file.length());
            item.setPropertyLastModificationTime(new Date(e.file.lastModified()));
            return item;
        }

        @Override public ISequentialInStream getStream(int index) throws SevenZipException {
            close();
            File f = entries.get(index).file;
            if (f.isDirectory()) return null;
            p.on(f.getName());
            try {
                open = new RandomAccessFile(f, "r");
            } catch (IOException e) {
                throw new SevenZipException("Cannot read " + f.getName(), e);
            }
            return new RandomAccessFileInStream(open);
        }

        @Override public void setTotal(long total) { p.total(total); }

        @Override public void setCompleted(long done) throws SevenZipException {
            if (cancel.get()) throw new SevenZipException("Cancelled");
            p.add(done - reported);
            reported = done;
        }

        @Override public void setOperationResult(boolean ok) throws SevenZipException {
            if (!ok) throw new SevenZipException("A file could not be packed");
        }

        void close() {
            try {
                if (open != null) open.close();
            } catch (IOException ignored) {
            }
            open = null;
        }
    }

    private static final class Locked extends Feed implements ICryptoGetTextPassword {
        private final String password;

        Locked(List<Entry> entries, AtomicBoolean cancel, FileOps.Progress p, String password) {
            super(entries, cancel, p);
            this.password = password;
        }

        @Override public String cryptoGetTextPassword() { return password; }
    }
}
