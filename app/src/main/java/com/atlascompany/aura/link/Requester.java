package com.atlascompany.aura.link;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

/** Asks the other device about its files. Paths are relative to its shared folder; "" is the top. */
public abstract class Requester {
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

    /** Part of a file, with the size of the whole of it. */
    public static final class Piece {
        public final long size;
        public final byte[] bytes;

        Piece(long size, byte[] bytes) {
            this.size = size;
            this.bytes = bytes;
        }
    }

    /** The other device answered, and the answer was no. */
    public static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;

        Refused(String why) { super(why); }
    }

    protected interface Body { void write(DataOutputStream out) throws IOException; }

    /** Sends one request and returns the answer, throwing if the other side refused. */
    protected abstract DataInputStream call(int what, Body body) throws IOException;

    public abstract boolean connected();

    public Listing list(String path) throws IOException {
        DataInputStream in = call(Request.LIST, out -> out.writeUTF(path));
        Listing listing = new Listing();
        listing.free = in.readLong();
        for (int i = in.readInt(); i > 0; i--)
            listing.items.add(new Item(in.readUTF(), in.readBoolean(), in.readLong(), in.readLong()));
        return listing;
    }

    /** Reads from any place in a file, as much as fits in one message. */
    public Piece read(String path, long from) throws IOException {
        DataInputStream in = call(Request.READ, out -> {
            out.writeUTF(path);
            out.writeLong(from);
        });
        long size = in.readLong();
        byte[] bytes = new byte[in.readInt()];
        in.readFully(bytes);
        return new Piece(size, bytes);
    }

    /** Where the other device can be reached, so that it is found again from another network. */
    public List<String> addresses() throws IOException {
        DataInputStream in = call(Request.ADDRESSES, out -> { });
        List<String> all = new ArrayList<>();
        for (int i = in.readInt(); i > 0; i--) all.add(in.readUTF());
        return all;
    }

    /** A fingerprint of part of a file, worked out over there so nothing has to be fetched. */
    public String hash(String path, long from, long length) throws IOException {
        return call(Request.HASH, out -> {
            out.writeUTF(path);
            out.writeLong(from);
            out.writeLong(length);
        }).readUTF();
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

    /** Sends one file into a folder over there and returns the name it got. */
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

    /** Puts text on the other device's clipboard. */
    public void clip(String from, String text) throws IOException {
        byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        call(Request.CLIP, o -> {
            o.writeUTF(from);
            o.writeInt(bytes.length);
            o.write(bytes);
        });
    }

    /** Moves into another folder of the other device. */
    public void move(String path, String folder) throws IOException {
        call(Request.MOVE, o -> {
            o.writeUTF(path);
            o.writeUTF(folder);
        });
    }

    /** Moves to the other device's trash. */
    public void delete(String path) throws IOException {
        call(Request.DELETE, o -> o.writeUTF(path));
    }
}
