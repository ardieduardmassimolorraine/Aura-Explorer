package com.atlascompany.aura;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Files kept encrypted (AES-256-GCM) in a hidden folder of the phone, so they survive reinstalling the
 * app. A random master key seals them; the password only seals that key, so changing it is instant.
 * Nothing can open the Vault without the password: there is no back door and no recovery.
 */
final class Vault {
    static final class Entry {
        final String id, name, from;
        final long size, added, modified;

        Entry(String id, String name, String from, long size, long added, long modified) {
            this.id = id; this.name = name; this.from = from;
            this.size = size; this.added = added; this.modified = modified;
        }
    }

    private static final int ROUNDS = 210_000, PIECE = 1 << 20;
    private static final byte[] KEY_MAGIC = "AURAVLT1".getBytes(StandardCharsets.US_ASCII);
    private static volatile byte[] master;

    static File dir() { return new File(Places.home(), ".AuraVault"); }
    private static File keyFile() { return new File(dir(), "vault.key"); }
    private static File indexFile() { return new File(dir(), "index"); }
    private static File blob(String id) { return new File(dir(), id + ".aura"); }

    static boolean exists() { return keyFile().isFile(); }
    static boolean open() { return master != null; }
    static void lock() { master = null; }

    /** The open master key, to be handed to jobs that must finish even if the Vault locks meanwhile. */
    static byte[] key() throws IOException {
        byte[] k = master;
        if (k == null) throw new IOException("The Vault is locked");
        return k;
    }

    static synchronized void create(char[] password) throws IOException, GeneralSecurityException {
        if (exists()) throw new IOException("The Vault already exists");
        if (!dir().isDirectory() && !dir().mkdirs()) throw new IOException("Cannot create the Vault");
        byte[] made = random(32);
        master = made;
        save(made, new ArrayList<>());
        seal(made, password);
    }

    private static void seal(byte[] key, char[] password) throws IOException, GeneralSecurityException {
        byte[] salt = random(16), iv = random(12);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write(KEY_MAGIC);
        out.writeInt(ROUNDS);
        out.write(salt);
        out.write(iv);
        out.write(cipher(Cipher.ENCRYPT_MODE, stretch(password, salt, ROUNDS), iv, KEY_MAGIC).doFinal(key));
        replace(keyFile(), bytes.toByteArray());
    }

    private static byte[] unseal(char[] password) throws IOException, GeneralSecurityException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(keyFile().toPath())));
        byte[] magic = new byte[KEY_MAGIC.length], salt = new byte[16], iv = new byte[12];
        in.readFully(magic);
        if (!Arrays.equals(magic, KEY_MAGIC)) throw new IOException("This is not an Aura Vault");
        int rounds = in.readInt();
        in.readFully(salt);
        in.readFully(iv);
        byte[] sealed = new byte[in.available()];
        in.readFully(sealed);
        return cipher(Cipher.DECRYPT_MODE, stretch(password, salt, rounds), iv, KEY_MAGIC).doFinal(sealed);
    }

    /** False when the password is wrong. */
    static synchronized boolean unlock(char[] password) throws IOException, GeneralSecurityException {
        try {
            master = unseal(password);
            return true;
        } catch (javax.crypto.AEADBadTagException wrong) {
            return false;
        }
    }

    /** Opens with a key kept by the fingerprint reader; false when it belongs to another Vault. */
    static synchronized boolean unlockWith(byte[] key) {
        try {
            read(key);
            master = key;
            return true;
        } catch (IOException | GeneralSecurityException other) {
            return false;
        }
    }

    static synchronized boolean changePassword(char[] old, char[] next) throws IOException, GeneralSecurityException {
        byte[] key;
        try {
            key = unseal(old);
        } catch (javax.crypto.AEADBadTagException wrong) {
            return false;
        }
        seal(key, next);
        return true;
    }

    static synchronized List<Entry> list() throws IOException, GeneralSecurityException { return read(key()); }

    private static List<Entry> read(byte[] key) throws IOException, GeneralSecurityException {
        byte[] all = Files.readAllBytes(indexFile().toPath());
        byte[] plain = cipher(Cipher.DECRYPT_MODE, key, Arrays.copyOf(all, 12), "index".getBytes(StandardCharsets.US_ASCII))
                .doFinal(all, 12, all.length - 12);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain));
        List<Entry> out = new ArrayList<>();
        for (int i = in.readInt(); i > 0; i--)
            out.add(new Entry(in.readUTF(), in.readUTF(), in.readUTF(), in.readLong(), in.readLong(), in.readLong()));
        return out;
    }

    private static void save(byte[] key, List<Entry> entries) throws IOException, GeneralSecurityException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(entries.size());
        for (Entry e : entries) {
            out.writeUTF(e.id);
            out.writeUTF(e.name);
            out.writeUTF(e.from);
            out.writeLong(e.size);
            out.writeLong(e.added);
            out.writeLong(e.modified);
        }
        byte[] iv = random(12);
        byte[] sealed = cipher(Cipher.ENCRYPT_MODE, key, iv, "index".getBytes(StandardCharsets.US_ASCII)).doFinal(bytes.toByteArray());
        byte[] all = Arrays.copyOf(iv, 12 + sealed.length);
        System.arraycopy(sealed, 0, all, 12, sealed.length);
        replace(indexFile(), all);
    }

    private static void replace(File file, byte[] data) throws IOException {
        File next = new File(file.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(next)) {
            out.write(data);
            out.getFD().sync();
        }
        Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Encrypts a file into the Vault and reads it back to make sure. Only when this returns may the
     * caller remove the original.
     */
    static Entry add(byte[] key, File file, AtomicBoolean cancel, LongConsumer progress)
            throws IOException, GeneralSecurityException {
        String id = new java.math.BigInteger(1, random(16)).toString(16);
        File part = new File(dir(), id + ".part");
        byte[] fileKey = fileKey(key, id);
        MessageDigest written = MessageDigest.getInstance("SHA-256");
        boolean done = false;
        try {
            long size = 0;
            try (InputStream in = new BufferedInputStream(new FileInputStream(file));
                 FileOutputStream raw = new FileOutputStream(part)) {
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(raw, 1 << 16));
                byte[] piece = new byte[PIECE];
                int number = 0, n = fill(in, piece);
                byte[] next = new byte[PIECE];
                while (true) {
                    if (cancel.get()) throw new IOException("Cancelled");
                    // Reading one ahead tells which piece is the last, so a shortened file is noticed.
                    int ahead = n == PIECE ? fill(in, next) : 0;
                    boolean last = ahead == 0;
                    byte[] sealed = cipher(Cipher.ENCRYPT_MODE, fileKey, nonce(number++), flag(last)).doFinal(piece, 0, n);
                    out.writeBoolean(last);
                    out.writeInt(sealed.length);
                    out.write(sealed);
                    written.update(piece, 0, n);
                    size += n;
                    progress.accept(n);
                    if (last) break;
                    byte[] swap = piece;
                    piece = next;
                    next = swap;
                    n = ahead;
                }
                out.flush();
                raw.getFD().sync();
            }
            MessageDigest readBack = MessageDigest.getInstance("SHA-256");
            decrypt(fileKey, part, new OutputStream() {
                @Override public void write(int b) { readBack.update((byte) b); }
                @Override public void write(byte[] b, int off, int len) { readBack.update(b, off, len); }
            }, cancel, x -> { });
            if (!MessageDigest.isEqual(written.digest(), readBack.digest())) throw new IOException("The file changed while it was being locked away");
            Entry e = new Entry(id, file.getName(), file.getParent(), size, System.currentTimeMillis(), file.lastModified());
            synchronized (Vault.class) {
                if (!part.renameTo(blob(id))) throw new IOException("Cannot save into the Vault");
                List<Entry> all = read(key);
                all.add(e);
                save(key, all);
            }
            done = true;
            return e;
        } finally {
            if (!done) part.delete();
        }
    }

    private static int fill(InputStream in, byte[] into) throws IOException {
        int have = 0, n;
        while (have < into.length && (n = in.read(into, have, into.length - have)) > 0) have += n;
        return have;
    }

    private static void decrypt(byte[] fileKey, File source, OutputStream out, AtomicBoolean cancel, LongConsumer progress)
            throws IOException, GeneralSecurityException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(source), 1 << 16))) {
            int number = 0;
            boolean last;
            do {
                if (cancel.get()) throw new IOException("Cancelled");
                try {
                    last = in.readBoolean();
                    int length = in.readInt();
                    if (length < 16 || length > PIECE + 16) throw new IOException("This file in the Vault is damaged");
                    byte[] sealed = new byte[length];
                    in.readFully(sealed);
                    byte[] plain = cipher(Cipher.DECRYPT_MODE, fileKey, nonce(number++), flag(last)).doFinal(sealed);
                    out.write(plain);
                    progress.accept(plain.length);
                } catch (EOFException cut) {
                    throw new IOException("This file in the Vault is damaged");
                }
            } while (!last);
        }
    }

    /** Writes a readable copy into a folder, under the original name or one like it. */
    static File export(byte[] key, Entry e, File folder, AtomicBoolean cancel, LongConsumer progress)
            throws IOException, GeneralSecurityException {
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create folder " + folder.getName());
        File part = FileOps.unique(new File(folder, ".aura-part-" + e.id));
        boolean done = false;
        try {
            try (FileOutputStream out = new FileOutputStream(part)) {
                decrypt(fileKey(key, e.id), blob(e.id), out, cancel, progress);
                // The caller may take it out of the Vault next, so it has to be on the disk first.
                out.getFD().sync();
            }
            if (part.length() != e.size) throw new IOException("This file in the Vault is damaged");
            File target = FileOps.unique(new File(folder, e.name));
            if (!part.renameTo(target)) throw new IOException("Could not save the file");
            target.setLastModified(e.modified);
            done = true;
            return target;
        } finally {
            if (!done) part.delete();
        }
    }

    /** Takes an entry out of the Vault for good. */
    static synchronized void remove(byte[] key, Entry gone) throws IOException, GeneralSecurityException {
        List<Entry> all = read(key);
        all.removeIf(e -> e.id.equals(gone.id));
        save(key, all);
        blob(gone.id).delete();
    }

    private static byte[] fileKey(byte[] key, String id) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(("file " + id).getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * PBKDF2-HMAC-SHA256, one block. Written out over the native HMAC: Android's own PBKDF2 runs in
     * Java and takes many times longer for the same protection.
     */
    static byte[] stretch(char[] password, byte[] salt, int rounds) throws GeneralSecurityException {
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(password));
        byte[] secret = new byte[encoded.remaining()];
        encoded.get(secret);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        Arrays.fill(secret, (byte) 0);
        mac.update(salt);
        byte[] last = mac.doFinal(new byte[]{0, 0, 0, 1});
        byte[] out = last.clone();
        for (int i = 1; i < rounds; i++) {
            mac.update(last);
            mac.doFinal(last, 0);
            for (int j = 0; j < out.length; j++) out[j] ^= last[j];
        }
        return out;
    }

    private static Cipher cipher(int mode, byte[] key, byte[] iv, byte[] about) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(about);
        return c;
    }

    private static byte[] nonce(int number) { return ByteBuffer.allocate(12).putInt(8, number).array(); }

    private static byte[] flag(boolean last) { return new byte[]{(byte) (last ? 1 : 0)}; }

    private static byte[] random(int length) {
        byte[] out = new byte[length];
        new SecureRandom().nextBytes(out);
        return out;
    }
}
