package com.atlascompany.aura;

import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.CompressionMethod;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import net.sf.sevenzipjbinding.ExtractAskMode;
import net.sf.sevenzipjbinding.ExtractOperationResult;
import net.sf.sevenzipjbinding.IArchiveExtractCallback;
import net.sf.sevenzipjbinding.IArchiveOpenCallback;
import net.sf.sevenzipjbinding.IArchiveOpenVolumeCallback;
import net.sf.sevenzipjbinding.ICryptoGetTextPassword;
import net.sf.sevenzipjbinding.IInArchive;
import net.sf.sevenzipjbinding.IInStream;
import net.sf.sevenzipjbinding.ISequentialOutStream;
import net.sf.sevenzipjbinding.PropID;
import net.sf.sevenzipjbinding.SevenZip;
import net.sf.sevenzipjbinding.SevenZipException;
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** ZIP creation (optionally AES encrypted) and extraction of ZIP, RAR, RAR5, 7z, TAR and more. */
final class Archives {
    private static boolean ready;

    /** Loads the native 7-Zip engine explicitly; its desktop auto-setup cannot find files on Android. */
    private static synchronized void load() throws IOException {
        if (ready) return;
        try {
            System.loadLibrary("7-Zip-JBinding");
            SevenZip.initLoadedLibraries();
            ready = true;
        } catch (Exception | UnsatisfiedLinkError e) {
            throw new IOException("The archive engine could not start on this phone: " + e.getMessage(), e);
        }
    }

    // ---------- create ----------

    /** ZIP or 7z, as the name asks. */
    static void pack(List<File> sources, File out, String password, AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        if (out.getName().toLowerCase(Locale.ROOT).endsWith(".7z")) SevenZ.create(sources, out, password, cancel, p);
        else zip(sources, out, password, cancel, p);
    }

    static synchronized void engine() throws IOException { load(); }

    static void zip(List<File> sources, File out, String password, AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        boolean encrypt = password != null && !password.isEmpty();
        long total = 0;
        for (File f : sources) total += FileOps.sizeOf(f, cancel);
        p.total(total);
        boolean done = false;
        try (ZipOutputStream zip = encrypt ? new ZipOutputStream(new FileOutputStream(out), password.toCharArray())
                : new ZipOutputStream(new FileOutputStream(out))) {
            byte[] buf = new byte[1 << 17];
            for (File f : sources) add(zip, f, f.getName(), out.getCanonicalPath(), encrypt, buf, cancel, p);
            done = true;
        } finally {
            if (!done) out.delete();
        }
    }

    private static void add(ZipOutputStream zip, File f, String name, String self, boolean encrypt, byte[] buf,
                            AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        FileOps.check(cancel);
        if (Files.isSymbolicLink(f.toPath()) || f.getCanonicalPath().equals(self)) return;
        p.on(f.getName());
        ZipParameters params = new ZipParameters();
        params.setLastModifiedFileTime(f.lastModified());
        if (f.isDirectory()) {
            params.setFileNameInZip(name + "/");
            params.setCompressionMethod(CompressionMethod.STORE);
            params.setEntrySize(0);
            zip.putNextEntry(params);
            zip.closeEntry();
            File[] children = f.listFiles();
            if (children == null) throw new IOException("Cannot read " + f.getName());
            for (File c : children) add(zip, c, name + "/" + c.getName(), self, encrypt, buf, cancel, p);
            return;
        }
        params.setFileNameInZip(name);
        params.setCompressionMethod(CompressionMethod.DEFLATE);
        // An empty file has nothing to hide, and encrypted it makes an entry the extractor rejects.
        if (encrypt && f.length() > 0) {
            params.setEncryptFiles(true);
            params.setEncryptionMethod(EncryptionMethod.AES);
        }
        zip.putNextEntry(params);
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                FileOps.check(cancel);
                zip.write(buf, 0, n);
                p.add(n);
            }
        }
        zip.closeEntry();
    }

    // ---------- read ----------

    /** One thing inside an archive, as shown before extracting anything. */
    static final class Item {
        final String path;
        final long size;
        final boolean folder, locked;
        final int index;
        Item(String path, long size, boolean folder, boolean locked, int index) {
            this.path = path; this.size = size; this.folder = folder; this.locked = locked; this.index = index;
        }
    }

    /** Even the names are hidden until the right password is given. */
    static final class Locked extends IOException {
        Locked() { super("This archive needs a password"); }
    }

    /** Formats whose contents can be browsed; compressed TARs and split .001 files are simply extracted. */
    static boolean browsable(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z") || n.endsWith(".tar")
                || n.endsWith(".jar") || n.endsWith(".iso") || n.endsWith(".cab");
    }

    /** The folder an archive is unpacked into. */
    static String folderName(File archive) {
        String n = archive.getName().replaceFirst("(?i)\\.part0*1\\.rar$", "").replaceFirst("(?i)\\.tar\\.(gz|bz2|xz)$", "");
        if (n.equals(archive.getName())) {
            int dot = n.lastIndexOf('.');
            n = dot > 0 ? n.substring(0, dot) : n + " files";
        }
        return n;
    }

    /** Entry names always with forward slashes and never starting at the root. */
    private static String clean(String path) {
        String s = path.replace('\\', '/');
        while (s.startsWith("/") || s.startsWith("./")) s = s.substring(s.startsWith("/") ? 1 : 2);
        return s;
    }

    static List<Item> list(File archive, String password) throws IOException {
        load();
        Opener opener = new Opener(archive, password);
        try (Opener o = opener; IInArchive in = SevenZip.openInArchive(null, o.first(), o)) {
            int n = in.getNumberOfItems();
            List<Item> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                Object path = in.getProperty(i, PropID.PATH), size = in.getProperty(i, PropID.SIZE);
                String name = path == null ? "" : clean((String) path);
                if (name.isEmpty()) name = folderName(archive);
                out.add(new Item(name, size instanceof Long ? (Long) size : 0,
                        Boolean.TRUE.equals(in.getProperty(i, PropID.IS_FOLDER)),
                        Boolean.TRUE.equals(in.getProperty(i, PropID.ENCRYPTED)), i));
            }
            return out;
        } catch (Exception e) {
            if (opener.askedPassword) throw new Locked();
            throw new IOException("Could not open this archive. It may be damaged or incomplete.", e);
        }
    }

    static boolean needsPassword(File archive) throws IOException {
        load();
        Opener opener = new Opener(archive, "");
        try (Opener o = opener; IInArchive in = SevenZip.openInArchive(null, o.first(), o)) {
            int n = in.getNumberOfItems();
            for (int i = 0; i < n; i++)
                if (Boolean.TRUE.equals(in.getProperty(i, PropID.ENCRYPTED))) return true;
            return false;
        } catch (Exception e) {
            if (opener.askedPassword) return true;
            throw new IOException("Could not open this archive. It may be damaged or incomplete.", e);
        }
    }

    /**
     * Extracts into destDir, which must not exist yet: it is removed again if anything fails,
     * so a failed extraction never leaves half-written files behind.
     */
    static void extract(File archive, File destDir, String password, AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        extract(archive, destDir, password, null, "", cancel, p);
    }

    /**
     * The same, for chosen entries only (null means everything). "from" is the folder inside the archive
     * being looked at, which is left out of the paths that get written.
     */
    static void extract(File archive, File destDir, String password, int[] only, String from,
                        AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        load();
        if (destDir.exists()) throw new IOException(destDir.getName() + " already exists");
        if (!destDir.mkdirs()) throw new IOException("Cannot create " + destDir.getName());
        boolean done = false;
        try {
            unpack(archive, destDir, password == null ? "" : password, only, from, cancel, p);
            String n = archive.getName().toLowerCase(Locale.ROOT);
            File[] made = destDir.listFiles();
            if (only == null && (n.endsWith(".tar.gz") || n.endsWith(".tgz") || n.endsWith(".tar.bz2") || n.endsWith(".tar.xz"))
                    && made != null && made.length == 1 && made[0].isFile()) {
                File tar = new File(destDir, ".aura-tar-" + System.nanoTime());
                if (made[0].renameTo(tar)) {
                    unpack(tar, destDir, "", null, "", cancel, p);
                    tar.delete();
                }
            }
            done = true;
        } finally {
            if (!done) {
                try { FileOps.delete(destDir, new AtomicBoolean(), x -> { }); } catch (IOException ignored) { }
            }
        }
    }

    private static void unpack(File archive, File destDir, String password, int[] only, String from,
                               AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        String failure = password.isEmpty() ? "Could not extract. The archive may need a password, be damaged or incomplete."
                : "Could not extract. Wrong password, or the archive is damaged or incomplete.";
        Extractor ex = null;
        try (Opener opener = new Opener(archive, password);
             IInArchive in = SevenZip.openInArchive(null, opener.first(), opener)) {
            long total = 0;
            int[] chosen = only == null ? null : only.clone();
            if (chosen != null) java.util.Arrays.sort(chosen);
            int count = chosen == null ? in.getNumberOfItems() : chosen.length;
            for (int i = 0; i < count; i++) {
                Object size = in.getProperty(chosen == null ? i : chosen[i], PropID.SIZE);
                if (size instanceof Long) total += (Long) size;
            }
            p.total(total);
            ex = new Extractor(in, archive, destDir, password, from, cancel, p);
            try {
                in.extract(chosen, false, ex);
            } finally {
                ex.closeCurrent();
            }
            if (ex.failed) throw new IOException(failure);
        } catch (Exception e) {
            if (cancel.get()) throw new IOException("Cancelled", e);
            if (ex != null && ex.reason != null) throw new IOException(ex.reason, e);
            throw new IOException(failure, e);
        }
    }

    /** Supplies the archive stream, its password and any further volumes of a split archive. */
    private static final class Opener implements IArchiveOpenCallback, IArchiveOpenVolumeCallback, ICryptoGetTextPassword, AutoCloseable {
        private final File file;
        private final String password;
        private final List<RandomAccessFile> open = new ArrayList<>();
        private String current;
        boolean askedPassword;

        Opener(File file, String password) { this.file = file; this.password = password; }

        IInStream first() throws IOException {
            RandomAccessFile r = new RandomAccessFile(file, "r");
            open.add(r);
            current = file.getAbsolutePath();
            return new RandomAccessFileInStream(r);
        }

        @Override public Object getProperty(PropID id) { return id == PropID.NAME ? current : null; }

        @Override public IInStream getStream(String name) {
            try {
                File f = new File(name);
                if (!f.isAbsolute()) f = new File(file.getParentFile(), name);
                if (!f.isFile()) return null;
                RandomAccessFile r = new RandomAccessFile(f, "r");
                open.add(r);
                current = name;
                return new RandomAccessFileInStream(r);
            } catch (IOException e) {
                return null;
            }
        }

        @Override public String cryptoGetTextPassword() {
            askedPassword = true;
            return password;
        }

        @Override public void setTotal(Long files, Long bytes) { }
        @Override public void setCompleted(Long files, Long bytes) { }

        @Override public void close() throws IOException {
            for (RandomAccessFile r : open) r.close();
        }
    }

    private static final class Extractor implements IArchiveExtractCallback, ICryptoGetTextPassword {
        private final IInArchive in;
        private final File archive, dest;
        private final String password, from;
        private final AtomicBoolean cancel;
        private final FileOps.Progress progress;
        private OutputStream out;
        boolean failed;
        String reason;
        private String last = "";

        Extractor(IInArchive in, File archive, File dest, String password, String from, AtomicBoolean cancel, FileOps.Progress p) {
            this.in = in; this.archive = archive; this.dest = dest; this.password = password; this.from = from;
            this.cancel = cancel; this.progress = p;
        }

        @Override public ISequentialOutStream getStream(int index, ExtractAskMode mode) throws SevenZipException {
            closeCurrent();
            if (cancel.get()) throw new SevenZipException("Cancelled");
            if (mode != ExtractAskMode.EXTRACT) return null;
            String path = (String) in.getProperty(index, PropID.PATH);
            if (path == null || path.isEmpty()) {
                String n = archive.getName();
                int dot = n.lastIndexOf('.');
                path = dot > 0 ? n.substring(0, dot) : n + ".out";
            }
            path = clean(path);
            if (!from.isEmpty() && path.startsWith(from)) path = path.substring(from.length());
            File target = new File(dest, path);
            File outFile;
            try {
                // Reject entries such as "../../x" that would escape the destination.
                if (!FileOps.isInside(target, dest)) {
                    reason = "Unsafe path inside the archive: " + path;
                    throw new SevenZipException(reason);
                }
                if (Boolean.TRUE.equals(in.getProperty(index, PropID.IS_FOLDER))) {
                    target.mkdirs();
                    return null;
                }
                target.getParentFile().mkdirs();
                outFile = FileOps.unique(target);
                out = new FileOutputStream(outFile);
            } catch (SevenZipException e) {
                throw e;
            } catch (IOException e) {
                reason = "Cannot write " + path;
                throw new SevenZipException(reason, e);
            }
            last = outFile.getName();
            progress.on(outFile.getName());
            return data -> {
                if (cancel.get()) throw new SevenZipException("Cancelled");
                try {
                    out.write(data);
                } catch (IOException e) {
                    reason = "Writing failed. Is there enough free space?";
                    throw new SevenZipException(reason, e);
                }
                progress.add(data.length);
                return data.length;
            };
        }

        void closeCurrent() throws SevenZipException {
            if (out == null) return;
            try { out.close(); } catch (IOException e) { throw new SevenZipException("Write failed", e); }
            out = null;
        }

        @Override public void setOperationResult(ExtractOperationResult result) throws SevenZipException {
            closeCurrent();
            if (result != ExtractOperationResult.OK) {
                failed = true;
                android.util.Log.w("AuraVault", "extract " + archive.getName() + " -> " + result + " after " + last);
            }
        }

        @Override public void prepareOperation(ExtractAskMode mode) { }
        @Override public void setTotal(long total) { }
        @Override public void setCompleted(long value) { }
        @Override public String cryptoGetTextPassword() { return password; }
    }
}
