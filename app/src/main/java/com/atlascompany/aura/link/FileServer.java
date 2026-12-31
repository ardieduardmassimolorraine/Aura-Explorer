package com.atlascompany.aura.link;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Answers what the other device asks about one shared folder; the phone and the computer both use it.
 * Nothing outside that folder or hidden in it can be reached, nothing is overwritten
 * and deleted things go to the trash.
 */
public final class FileServer {
    public interface Listener {
        /** A file or folder appeared, changed or left. */
        void changed(File file);
    }

    public interface Trash {
        void discard(File file) throws IOException;
    }

    public interface Clipboard {
        void received(String from, String text);
    }

    /** Where text sent by the other device goes; null when this program takes none. */
    public static volatile Clipboard clipboard;

    private static final class Incoming {
        File part, target;
        FileOutputStream out;
    }

    private final File root;
    private final String rootPath;
    private final Listener listener;
    private final Trash trash;
    private final UnaryOperator<String> safeName;
    private final Map<Integer, Incoming> incoming = new ConcurrentHashMap<>();
    private volatile boolean allowChanges = true;
    private int nextId = 1;

    public FileServer(File root, Listener listener, Trash trash, UnaryOperator<String> safeName) throws IOException {
        this.root = root.getCanonicalFile();
        this.rootPath = this.root.getPath();
        this.listener = listener;
        this.trash = trash;
        this.safeName = safeName;
    }

    public void allowChanges(boolean allow) { allowChanges = allow; }

    /** One request in, one answer out. Anything that goes wrong becomes an answer too. */
    public byte[] answer(byte[] request) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(Request.OK);
        try {
            handle(new DataInputStream(new ByteArrayInputStream(request)), out);
        } catch (IOException | RuntimeException e) {
            bytes.reset();
            out.writeByte(Request.FAILED);
            out.writeUTF(e.getMessage() == null ? "Failed" : e.getMessage());
        }
        return bytes.toByteArray();
    }

    /** Throws away half-received files when the line drops. */
    public void drop() {
        for (Incoming i : incoming.values()) discard(i);
        incoming.clear();
    }

    private static void discard(Incoming i) {
        try {
            i.out.close();
        } catch (IOException ignored) {
        }
        i.part.delete();
    }

    private void handle(DataInputStream in, DataOutputStream out) throws IOException {
        int what = in.readByte();
        if (what == Request.PING) return;
        if (what == Request.LIST) {
            File folder = resolve(in.readUTF());
            File[] files = folder.listFiles();
            if (files == null) throw new IOException("Cannot open this folder");
            out.writeLong(root.getFreeSpace());
            int count = 0;
            for (File f : files) if (visible(f)) count++;
            // A folder with more than this would not fit in one message.
            count = Math.min(count, 4000);
            out.writeInt(count);
            for (File f : files) {
                if (!visible(f)) continue;
                if (count-- == 0) break;
                out.writeUTF(f.getName());
                out.writeBoolean(f.isDirectory());
                out.writeLong(f.isDirectory() ? 0 : f.length());
                out.writeLong(f.lastModified());
            }
        } else if (what == Request.READ) {
            File file = resolve(in.readUTF());
            long at = in.readLong();
            try (RandomAccessFile source = new RandomAccessFile(file, "r")) {
                byte[] piece = new byte[(int) Math.max(0, Math.min(Wire.CHUNK, source.length() - at))];
                source.seek(at);
                source.readFully(piece);
                out.writeLong(source.length());
                out.writeInt(piece.length);
                out.write(piece);
            }
        } else if (what == Request.CLIP) {
            String from = in.readUTF();
            int length = in.readInt();
            Clipboard to = clipboard;
            if (to == null) throw new IOException("This device takes no text");
            if (length < 0 || length > 400_000) throw new IOException("Too much text");
            byte[] bytes = new byte[length];
            in.readFully(bytes);
            to.received(from, new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
        } else if (what == Request.HASH) {
            File file = resolve(in.readUTF());
            long from = in.readLong(), left = in.readLong();
            try (RandomAccessFile source = new RandomAccessFile(file, "r")) {
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                byte[] piece = new byte[1 << 17];
                source.seek(from);
                int n;
                while (left > 0 && (n = source.read(piece, 0, (int) Math.min(piece.length, left))) > 0) {
                    hash.update(piece, 0, n);
                    left -= n;
                }
                out.writeUTF(new java.math.BigInteger(1, hash.digest()).toString(16));
            } catch (java.security.NoSuchAlgorithmException impossible) {
                throw new IOException("Cannot compare files here");
            }
        } else if (what == Request.CREATE) {
            changes();
            File folder = resolve(in.readUTF());
            String name = checked(in.readUTF());
            Incoming i = new Incoming();
            i.target = unused(folder, name);
            i.part = File.createTempFile(".aura-", ".part", folder);
            i.out = new FileOutputStream(i.part);
            incoming.put(nextId, i);
            out.writeInt(nextId++);
        } else if (what == Request.WRITE) {
            Incoming i = incoming(in.readInt());
            byte[] piece = new byte[in.readInt()];
            in.readFully(piece);
            i.out.write(piece);
        } else if (what == Request.FINISH) {
            int id = in.readInt();
            long modified = in.readLong();
            Incoming i = incoming(id);
            incoming.remove(id);
            i.out.close();
            File target = unused(i.target.getParentFile(), i.target.getName());
            if (!i.part.renameTo(target)) {
                i.part.delete();
                throw new IOException("Could not save the file");
            }
            if (modified > 0) target.setLastModified(modified);
            listener.changed(target);
            out.writeUTF(target.getName());
        } else if (what == Request.ABORT) {
            Incoming i = incoming.remove(in.readInt());
            if (i != null) discard(i);
        } else if (what == Request.MKDIR) {
            changes();
            File folder = unused(resolve(in.readUTF()), checked(in.readUTF()));
            if (!folder.mkdir()) throw new IOException("Could not create the folder");
            listener.changed(folder);
            out.writeUTF(folder.getName());
        } else if (what == Request.RENAME) {
            changes();
            File file = inside(resolve(in.readUTF()));
            String name = checked(in.readUTF());
            File to = new File(file.getParentFile(), name);
            if (to.exists() && !name.equalsIgnoreCase(file.getName())) throw new IOException("That name already exists");
            if (!file.renameTo(to)) throw new IOException("Could not rename");
            listener.changed(file);
            listener.changed(to);
        } else if (what == Request.MOVE) {
            changes();
            File file = inside(resolve(in.readUTF()));
            File folder = resolve(in.readUTF());
            if (!folder.isDirectory()) throw new IOException("Not found");
            if ((folder.getPath() + File.separator).startsWith(file.getPath() + File.separator))
                throw new IOException("Cannot put a folder inside itself");
            if (folder.equals(file.getParentFile())) return;
            File to = unused(folder, file.getName());
            if (!file.renameTo(to)) throw new IOException("Could not move");
            listener.changed(file);
            listener.changed(to);
        } else if (what == Request.DELETE) {
            changes();
            File file = inside(resolve(in.readUTF()));
            trash.discard(file);
            listener.changed(file);
        } else throw new IOException("Unknown request: update the app and the computer program");
    }

    private Incoming incoming(int id) throws IOException {
        Incoming i = incoming.get(id);
        if (i == null) throw new IOException("That transfer is no longer open");
        return i;
    }

    private void changes() throws IOException {
        if (!allowChanges) throw new IOException("Changes are turned off on the other device");
    }

    private static boolean visible(File f) { return !f.getName().startsWith(".") && !f.isHidden(); }

    /** A path relative to the shared folder, refused if it leads anywhere else or into something hidden. */
    private File resolve(String path) throws IOException {
        for (String part : path.split("[/\\\\]")) if (part.startsWith(".")) throw new IOException("Not allowed");
        File f = new File(root, path).getCanonicalFile();
        String prefix = rootPath.endsWith(File.separator) ? rootPath : rootPath + File.separator;
        if (!f.equals(root) && !f.getPath().startsWith(prefix)) throw new IOException("Not allowed");
        return f;
    }

    /** Something inside the shared folder, not the folder itself. */
    private File inside(File f) throws IOException {
        if (f.equals(root) || !f.exists()) throw new IOException("Not found");
        return f;
    }

    private String checked(String name) throws IOException {
        if (name.isEmpty() || name.contains("/") || name.contains("\\") || name.startsWith("."))
            throw new IOException("Invalid name");
        return safeName.apply(name);
    }

    /** The same name, or "name (2)" and so on if it is taken. */
    public static File unused(File folder, String name) {
        File f = new File(folder, name);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; f.exists(); i++) f = new File(folder, base + " (" + i + ")" + extension);
        return f;
    }
}
