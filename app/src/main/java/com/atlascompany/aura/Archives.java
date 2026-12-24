package com.atlascompany.aura;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.ZipParameters;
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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** ZIP creation (optionally AES encrypted) and extraction of ZIP, RAR, RAR5, 7z, TAR and more. */
final class Archives {
    private static boolean ready;

    /** Loads the native 7-Zip engine explicitly; its desktop auto-setup cannot find files on Android. */
    private static synchronized void load() throws Exception {
        if (ready) return;
        System.loadLibrary("7-Zip-JBinding");
        SevenZip.initLoadedLibraries();
        ready = true;
    }

    static void zip(List<File> sources, File out, String password, AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        boolean encrypt = password != null && !password.isEmpty();
        boolean done = false;
        try (ZipFile zip = new ZipFile(out, encrypt ? password.toCharArray() : null)) {
            for (File f : sources) {
                FileOps.check(cancel);
                p.on(f.getName());
                ZipParameters params = new ZipParameters();
                if (encrypt) {
                    params.setEncryptFiles(true);
                    params.setEncryptionMethod(EncryptionMethod.AES);
                }
                if (f.isDirectory()) zip.addFolder(f, params);
                else zip.addFile(f, params);
            }
            done = true;
        } finally {
            if (!done) out.delete();
        }
    }

    static void extract(File archive, File destDir, String password, AtomicBoolean cancel, FileOps.Progress p) throws IOException {
        if (!destDir.isDirectory() && !destDir.mkdirs()) throw new IOException("Cannot create " + destDir.getName());
        try {
            load();
        } catch (Exception | UnsatisfiedLinkError e) {
            throw new IOException("The archive engine could not start on this phone: " + e.getMessage(), e);
        }
        try (Opener opener = new Opener(archive, password == null ? "" : password);
             IInArchive in = SevenZip.openInArchive(null, opener.first(), opener)) {
            Extractor ex = new Extractor(in, archive, destDir, password == null ? "" : password, cancel, p);
            try {
                in.extract(null, false, ex);
            } finally {
                ex.closeCurrent();
            }
            if (ex.error != null) throw new IOException(ex.error);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            String m = cancel.get() ? "Cancelled" : "Could not extract. The file may be damaged or need a password.";
            throw new IOException(m, e);
        }
    }

    /** Supplies the archive stream, its password and any further volumes of a split archive. */
    private static final class Opener implements IArchiveOpenCallback, IArchiveOpenVolumeCallback, ICryptoGetTextPassword, AutoCloseable {
        private final File file;
        private final String password;
        private final List<RandomAccessFile> open = new ArrayList<>();
        private String current;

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

        @Override public String cryptoGetTextPassword() { return password; }
        @Override public void setTotal(Long files, Long bytes) { }
        @Override public void setCompleted(Long files, Long bytes) { }

        @Override public void close() throws IOException {
            for (RandomAccessFile r : open) r.close();
        }
    }

    private static final class Extractor implements IArchiveExtractCallback, ICryptoGetTextPassword {
        private final IInArchive in;
        private final File archive, dest;
        private final String password;
        private final AtomicBoolean cancel;
        private final FileOps.Progress progress;
        private OutputStream out;
        private File outFile;
        String error;

        Extractor(IInArchive in, File archive, File dest, String password, AtomicBoolean cancel, FileOps.Progress p) {
            this.in = in; this.archive = archive; this.dest = dest; this.password = password; this.cancel = cancel; this.progress = p;
        }

        @Override public ISequentialOutStream getStream(int index, ExtractAskMode mode) throws SevenZipException {
            closeCurrent();
            outFile = null;
            if (cancel.get()) throw new SevenZipException("Cancelled");
            if (mode != ExtractAskMode.EXTRACT) return null;
            String path = (String) in.getProperty(index, PropID.PATH);
            if (path == null || path.isEmpty()) {
                String n = archive.getName();
                int dot = n.lastIndexOf('.');
                path = dot > 0 ? n.substring(0, dot) : n + ".out";
            }
            File target = new File(dest, path.replace('\\', '/'));
            try {
                // Reject entries such as "../../x" that would escape the destination.
                if (!FileOps.isInside(target, dest)) throw new SevenZipException("Unsafe path in archive: " + path);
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
                throw new SevenZipException("Cannot write " + path, e);
            }
            progress.on(outFile.getName());
            return data -> {
                if (cancel.get()) throw new SevenZipException("Cancelled");
                try {
                    out.write(data);
                } catch (IOException e) {
                    throw new SevenZipException("Write failed. Is there enough free space?", e);
                }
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
                if (outFile != null) outFile.delete();
                error = password.isEmpty() ? "Extraction failed. The archive may need a password or be damaged."
                        : "Extraction failed. Wrong password or damaged archive.";
            }
        }

        @Override public void prepareOperation(ExtractAskMode mode) { }
        @Override public void setTotal(long total) { }
        @Override public void setCompleted(long value) { }
        @Override public String cryptoGetTextPassword() { return password; }
    }
}
