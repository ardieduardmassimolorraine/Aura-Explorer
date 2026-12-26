package com.atlascompany.aura.link;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

/** The computer's end of the link: waits for the phone and asks it about its files. */
public final class ComputerSide implements Closeable {
    public interface Listener {
        /** The phone's name when it connects, null when it goes. */
        void phone(String name);
    }

    public static final class Item {
        public final String name;
        public final boolean folder;
        public final long size, modified;

        public Item(String name, boolean folder, long size, long modified) {
            this.name = name;
            this.folder = folder;
            this.size = size;
            this.modified = modified;
        }
    }

    public static final class Listing {
        public final List<Item> items = new ArrayList<>();
        public long free;
    }

    private interface Body { void write(DataOutputStream out) throws IOException; }

    private final byte[] key = Wire.random(32);
    private final ServerSocket server;
    private final String name;
    private final Listener listener;
    private volatile Wire wire;
    private volatile boolean closed;

    public ComputerSide(String name, Listener listener) throws IOException {
        this.name = name;
        this.listener = listener;
        ServerSocket s = null;
        // A steady port means the firewall only has to be asked once.
        for (int port = 47800; s == null && port < 47808; port++) {
            try {
                s = new ServerSocket(port);
            } catch (IOException taken) {
                s = null;
            }
        }
        server = s != null ? s : new ServerSocket(0);
        start(this::accept);
        start(this::keepAlive);
    }

    public LinkCode code(List<String> hosts) { return new LinkCode(hosts, server.getLocalPort(), key, name); }

    public boolean connected() { return wire != null; }

    private static void start(Runnable r) {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.start();
    }

    private void accept() {
        while (!closed) {
            try {
                Socket socket = server.accept();
                start(() -> greet(socket));
            } catch (IOException e) {
                if (closed) return;
            }
        }
    }

    private void greet(Socket socket) {
        try {
            socket.setSoTimeout(8000);
            Wire w = Wire.computer(socket, key);
            // Only someone who scanned the code can produce a message that opens.
            String phone = new String(w.receive(), StandardCharsets.UTF_8);
            w.send(name.getBytes(StandardCharsets.UTF_8));
            socket.setSoTimeout(20000);
            synchronized (this) {
                if (wire != null) wire.close();
                wire = w;
            }
            listener.phone(phone);
        } catch (IOException | GeneralSecurityException stranger) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void keepAlive() {
        while (!closed) {
            try {
                Thread.sleep(4000);
                if (wire != null) call(Request.PING, out -> { });
            } catch (InterruptedException e) {
                return;
            } catch (IOException gone) {
                // call() has already reported it.
            }
        }
    }

    public void disconnect() {
        Wire w;
        synchronized (this) {
            w = wire;
            wire = null;
        }
        if (w == null) return;
        w.close();
        listener.phone(null);
    }

    @Override public void close() {
        closed = true;
        disconnect();
        try {
            server.close();
        } catch (IOException ignored) {
        }
    }

    private synchronized DataInputStream call(int what, Body body) throws IOException {
        Wire w = wire;
        if (w == null) throw new IOException("The phone is not connected");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(what);
        body.write(out);
        DataInputStream answer;
        try {
            w.send(bytes.toByteArray());
            answer = new DataInputStream(new ByteArrayInputStream(w.receive()));
        } catch (IOException | GeneralSecurityException e) {
            disconnect();
            throw new IOException("The phone disconnected");
        }
        if (answer.readByte() != Request.OK) throw new IOException(answer.readUTF());
        return answer;
    }

    /** Paths are relative to the phone's storage; "" is the top. */
    public Listing list(String path) throws IOException {
        DataInputStream in = call(Request.LIST, out -> out.writeUTF(path));
        Listing listing = new Listing();
        listing.free = in.readLong();
        for (int i = in.readInt(); i > 0; i--)
            listing.items.add(new Item(in.readUTF(), in.readBoolean(), in.readLong(), in.readLong()));
        return listing;
    }

    /** Fetches one file into the given place. */
    public void download(String path, File target, AtomicBoolean cancel, LongConsumer progress) throws IOException {
        File part = new File(target.getPath() + ".part");
        boolean done = false;
        try (OutputStream out = new FileOutputStream(part)) {
            long at = 0, size;
            do {
                if (cancel.get()) throw new IOException("Cancelled");
                final long from = at;
                DataInputStream in = call(Request.READ, o -> {
                    o.writeUTF(path);
                    o.writeLong(from);
                });
                size = in.readLong();
                byte[] piece = new byte[in.readInt()];
                in.readFully(piece);
                out.write(piece);
                at += piece.length;
                progress.accept(piece.length);
                if (piece.length == 0 && at < size) throw new IOException("The file changed while copying");
            } while (at < size);
            done = true;
        } finally {
            if (!done) part.delete();
        }
        if (!part.renameTo(target)) {
            part.delete();
            throw new IOException("Could not save the file");
        }
    }

    /** Sends one file into a folder on the phone and returns the name it got there. */
    public String upload(File source, String folder, AtomicBoolean cancel, LongConsumer progress) throws IOException {
        final int id = call(Request.CREATE, o -> {
            o.writeUTF(folder);
            o.writeUTF(source.getName());
        }).readInt();
        boolean done = false;
        try (InputStream in = new FileInputStream(source)) {
            byte[] piece = new byte[Wire.CHUNK];
            int n;
            while ((n = in.read(piece)) > 0) {
                if (cancel.get()) throw new IOException("Cancelled");
                final int length = n;
                call(Request.WRITE, o -> {
                    o.writeInt(id);
                    o.writeInt(length);
                    o.write(piece, 0, length);
                });
                progress.accept(n);
            }
            String saved = call(Request.FINISH, o -> {
                o.writeInt(id);
                o.writeLong(source.lastModified());
            }).readUTF();
            done = true;
            return saved;
        } finally {
            if (!done && connected()) {
                try {
                    call(Request.ABORT, o -> o.writeInt(id));
                } catch (IOException ignored) {
                }
            }
        }
    }

    public String mkdir(String folder, String name) throws IOException {
        return call(Request.MKDIR, o -> {
            o.writeUTF(folder);
            o.writeUTF(name);
        }).readUTF();
    }

    public void rename(String path, String name) throws IOException {
        call(Request.RENAME, o -> {
            o.writeUTF(path);
            o.writeUTF(name);
        });
    }

    /** Moves to the phone's Trash. */
    public void delete(String path) throws IOException {
        call(Request.DELETE, o -> o.writeUTF(path));
    }
}
