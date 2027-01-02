package com.atlascompany.aura.link;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

/** The phone's end of the link: connects to the computer and answers what it asks about the files. */
public final class PhoneSide implements Closeable {
    private final FileServer files;
    private volatile boolean closed;
    private volatile String host = "";
    private Wire wire;
    private String computer = "";

    public PhoneSide(File root, FileServer.Listener listener) throws IOException {
        File trash = new File(root.getCanonicalFile(), ".AuraTrash");
        files = new FileServer(root, listener, file -> {
            if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create the Trash");
            if (!file.renameTo(FileServer.unused(trash, file.getName()))) throw new IOException("Could not delete");
        }, name -> name);
    }

    public void allowChanges(boolean allow) { files.allowChanges(allow); }

    public String computer() { return computer; }

    /** The address that answered, for opening a second line to the same computer. */
    public String host() { return host; }

    /** Nobody answered; says what happened at each address. */
    public static final class Unreachable extends IOException {
        private static final long serialVersionUID = 1L;
        public static final int SILENT = 0, REFUSED = 1, OTHER_CODE = 2, FAILED = 3;
        public final List<String> hosts = new ArrayList<>();
        public final List<Integer> why = new ArrayList<>();

        Unreachable() { super("No address answered"); }
    }

    /** Tries each address in the code until one answers, then proves both sides know the key. */
    public void connect(LinkCode code, String myName) throws IOException, GeneralSecurityException {
        Unreachable nobody = new Unreachable();
        for (String address : code.hosts) {
            Socket socket = new Socket();
            boolean reached = false;
            try {
                socket.connect(new InetSocketAddress(address, code.port), 3500);
                reached = true;
                socket.setSoTimeout(8000);
                Wire w = Wire.phone(socket, code.key);
                w.send(myName.getBytes(StandardCharsets.UTF_8));
                computer = new String(w.receive(), StandardCharsets.UTF_8);
                // The computer pings every few seconds, so silence this long means it is gone.
                socket.setSoTimeout(20000);
                synchronized (this) {
                    if (closed) {
                        w.close();
                        throw new IOException("Cancelled");
                    }
                    wire = w;
                }
                host = address;
                return;
            } catch (IOException e) {
                socket.close();
                if (closed) throw e;
                nobody.hosts.add(address);
                // Reached but hung up at the proof: something else listens there, or the code is old.
                nobody.why.add(reached ? e instanceof java.net.SocketTimeoutException ? Unreachable.FAILED : Unreachable.OTHER_CODE
                        : e instanceof java.net.SocketTimeoutException ? Unreachable.SILENT
                        : e instanceof java.net.ConnectException ? Unreachable.REFUSED : Unreachable.FAILED);
            }
        }
        throw nobody;
    }

    /** Answers until the line drops or close() is called. */
    public void serve() throws IOException, GeneralSecurityException {
        try {
            while (!closed) wire.send(files.answer(wire.receive()));
        } finally {
            files.drop();
            close();
        }
    }

    @Override public synchronized void close() {
        closed = true;
        if (wire != null) wire.close();
    }
}
