package com.atlascompany.aura.link;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.Map;

/**
 * The phone's end of the link: connects to the computer and answers what it asks about the files.
 * Nothing outside the shared folder can be reached, nothing is overwritten and deleted things go to the Trash.
 */
public final class PhoneSide implements Closeable {
    public interface Listener {
        /** A file or folder appeared, changed or left. */
        void changed(File file);
    }

    private static final class Incoming {
        File part, target;
        FileOutputStream out;
    }

    private final File root;
    private final String rootPath;
    private final Listener listener;
    private final Map<Integer, Incoming> incoming = new HashMap<>();
    private volatile boolean allowChanges = true;
    private volatile boolean closed;
    private Wire wire;
    private String computer = "";
    private int nextId = 1;

    public PhoneSide(File root, Listener listener) throws IOException {
        this.root = root.getCanonicalFile();
        this.rootPath = this.root.getPath();
        this.listener = listener;
    }

    public void allowChanges(boolean allow) { allowChanges = allow; }

    public String computer() { return computer; }

    /** Tries each address in the code until one answers, then proves both sides know the key. */
    public void connect(LinkCode code, String myName) throws IOException, GeneralSecurityException {
        IOException last = new IOException("No address");
        for (String host : code.hosts) {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(host, code.port), 3500);
                socket.setSoTimeout(8000);
                Wire w = Wire.phone(socket, code.key);
                w.send(myName.getBytes(StandardCharsets.UTF_8));
                computer = new String(w.receive(), StandardCharsets.UTF_8);
                // The computer pings every few seconds, so silence this long means it is gone.
                socket.setSoTimeout(30000);
                synchronized (this) {
                    if (closed) {
                        w.close();
                        throw new IOException("Cancelled");
                    }
                    wire = w;
                }
                return;
            } catch (IOException e) {
                socket.close();
                last = e;
            }
        }
        throw last;
    }

    /** Answers until the line drops or close() is called. */
    public void serve() throws IOException, GeneralSecurityException {
        try {
            while (!closed) wire.send(answer(wire.receive()));
        } finally {
            drop();
        }
    }

    @Override public synchronized void close() {
        closed = true;
        if (wire != null) wire.close();
    }

    private void drop() {
        for (Incoming i : incoming.values()) discard(i);
        incoming.clear();
        close();
    }

    private static void discard(Incoming i) {
        try {
            i.out.close();
        } catch (IOException ignored) {
        }
        i.part.delete();
    }

    /** One request in, one answer out. Anything that goes wrong becomes an answer too. */
    byte[] answer(byte[] request) throws IOException {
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

    private void handle(DataInputStream in, DataOutputStream out) throws IOException {
        int what = in.readByte();
        if (what == Request.PING) return;
        if (what == Request.LIST) {
            File folder = resolve(in.readUTF());
            File[] files = folder.listFiles();
            if (files == null) throw new IOException("Cannot open this folder");
            out.writeLong(root.getFreeSpace());
            int count = 0;
            for (File f : files) if (!f.getName().startsWith(".")) count++;
            // A folder with more than this would not fit in one message.
            count = Math.min(count, 4000);
            out.writeInt(count);
            for (File f : files) {
                if (f.getName().startsWith(".")) continue;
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
        } else if (what == Request.DELETE) {
            changes();
            File file = inside(resolve(in.readUTF()));
            File trash = new File(root, ".AuraTrash");
            if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create the Trash");
            if (!file.renameTo(unused(trash, file.getName()))) throw new IOException("Could not delete");
            listener.changed(file);
        } else throw new IOException("Unknown request: update the app and the computer program");
    }

    private Incoming incoming(int id) throws IOException {
        Incoming i = incoming.get(id);
        if (i == null) throw new IOException("That transfer is no longer open");
        return i;
    }

    private void changes() throws IOException {
        if (!allowChanges) throw new IOException("Changes are turned off on the phone");
    }

    /** A path relative to the shared folder, refused if it leads anywhere else. */
    private File resolve(String path) throws IOException {
        File f = new File(root, path).getCanonicalFile();
        if (!f.equals(root) && !f.getPath().startsWith(rootPath + File.separator)) throw new IOException("Not allowed");
        return f;
    }

    /** Something inside the shared folder, not the folder itself. */
    private File inside(File f) throws IOException {
        if (f.equals(root) || !f.exists()) throw new IOException("Not found");
        return f;
    }

    private static String checked(String name) throws IOException {
        if (name.isEmpty() || name.contains("/") || name.contains("\\") || name.equals(".") || name.equals(".."))
            throw new IOException("Invalid name");
        return name;
    }

    /** The same name, or "name (2)" and so on if it is taken. */
    private static File unused(File folder, String name) {
        File f = new File(folder, name);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; f.exists(); i++) f = new File(folder, base + " (" + i + ")" + extension);
        return f;
    }
}
