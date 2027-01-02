package com.atlascompany.aura.link;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

/** The computer's end of the link: waits for the phone and asks it about its files. */
public final class ComputerSide extends Requester implements Closeable {
    public interface Listener {
        /** The phone's name when it connects, null when it goes. */
        void phone(String name);
    }

    /** Every address this device has right now; null when it does not tell. */
    public volatile java.util.function.Supplier<List<String>> addresses;

    private final byte[] key;
    private Beacon beacon;
    private final ServerSocket server;
    private final String name;
    private final Listener listener;
    private final List<Wire> browsing = new ArrayList<>();
    private volatile Wire wire;
    private volatile boolean closed;
    private volatile FileServer shared;
    private final Thread accepting;

    public ComputerSide(String name, Listener listener) throws IOException {
        this(name, listener, null);
    }

    /** With the key of an earlier pairing, a phone that knows it comes back without scanning again. */
    public ComputerSide(String name, Listener listener, byte[] pairing) throws IOException {
        key = pairing != null && pairing.length == 32 ? pairing.clone() : Wire.random(32);
        this.name = name;
        this.listener = listener;
        ServerSocket s = null;
        // A steady port means the firewall only has to be asked once.
        for (int port = 47800; s == null && port < 47808; port++) {
            ServerSocket candidate = null;
            try {
                candidate = new ServerSocket();
                // Right after a restart the old port may still be settling; it is wanted back.
                candidate.setReuseAddress(true);
                candidate.bind(new InetSocketAddress(port));
                s = candidate;
            } catch (IOException taken) {
                if (candidate != null) candidate.close();
                s = null;
            }
        }
        server = s != null ? s : new ServerSocket(0);
        try {
            beacon = new Beacon(key, server.getLocalPort());
        } catch (IOException busy) {
            beacon = null; // another window already answers; the stored address still works
        }
        accepting = start(this::accept);
        start(this::keepAlive);
    }

    /** To be stored privately and handed back next time. */
    public byte[] key() { return key.clone(); }

    public LinkCode code(List<String> hosts) { return new LinkCode(hosts, server.getLocalPort(), key, name); }

    @Override public boolean connected() { return wire != null; }

    /** What a connected phone may browse on this computer; null for nothing. */
    public void share(FileServer files) {
        shared = files;
        if (files == null) closeBrowsing();
    }

    private static Thread start(Runnable r) {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.start();
        return t;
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
            if (!phone.isEmpty() && phone.charAt(0) == PhoneBrowser.BROWSE) {
                browse(socket, w);
                return;
            }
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

    /** Answers the connected phone's second line until it goes. */
    private void browse(Socket socket, Wire w) throws IOException, GeneralSecurityException {
        FileServer files = shared;
        synchronized (this) {
            if (files == null || wire == null) throw new IOException("Browsing is off");
            browsing.add(w);
        }
        try {
            socket.setSoTimeout(0);
            w.send(name.getBytes(StandardCharsets.UTF_8));
            while (!closed) {
                byte[] request = w.receive();
                w.send(request.length == 1 && request[0] == Request.ADDRESSES && addresses != null ? where() : files.answer(request));
            }
        } finally {
            w.close();
            synchronized (this) {
                browsing.remove(w);
                // A film closing its line must not throw away a copy still running on another.
                if (browsing.isEmpty()) files.drop();
            }
        }
    }

    private byte[] where() throws IOException {
        List<String> all = addresses.get();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(Request.OK);
        out.writeInt(all.size());
        for (String one : all) out.writeUTF(one);
        return bytes.toByteArray();
    }

    private synchronized void closeBrowsing() {
        for (Wire w : browsing) w.close();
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
        closeBrowsing();
        listener.phone(null);
    }

    @Override public void close() {
        closed = true;
        disconnect();
        if (beacon != null) beacon.close();
        try {
            server.close();
            // The port is only free once the waiting thread has let go, and it is wanted again.
            accepting.join(500);
        } catch (IOException ignored) {
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override protected synchronized DataInputStream call(int what, Body body) throws IOException {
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
        if (answer.readByte() != Request.OK) throw new Refused(answer.readUTF());
        return answer;
    }
}
