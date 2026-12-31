package com.atlascompany.aura.link;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/** A second line from the phone to the computer, on which the phone asks and the computer answers. */
public final class PhoneBrowser extends Requester implements Closeable {
    /** A first message starting with this asks to browse instead of to be browsed. */
    static final char BROWSE = '\u0001';

    private final Wire wire;
    private Socket line;
    private volatile boolean open = true;

    public PhoneBrowser(LinkCode code, String host, String myName) throws IOException, GeneralSecurityException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, code.port), 4000);
            socket.setSoTimeout(30000);
            wire = Wire.phone(socket, code.key);
            wire.send((BROWSE + myName).getBytes(StandardCharsets.UTF_8));
            wire.receive();
            line = socket;
        } catch (IOException | GeneralSecurityException e) {
            socket.close();
            throw e;
        }
    }

    @Override public boolean connected() { return open; }

    /** How long one answer is waited for before the line is given up. */
    public void patience(int millis) throws IOException { line.setSoTimeout(millis); }

    @Override protected synchronized DataInputStream call(int what, Body body) throws IOException {
        if (!open) throw new IOException("The computer is not connected");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(what);
        body.write(out);
        DataInputStream answer;
        try {
            wire.send(bytes.toByteArray());
            answer = new DataInputStream(new ByteArrayInputStream(wire.receive()));
        } catch (IOException | GeneralSecurityException e) {
            close();
            throw new IOException("The computer disconnected");
        }
        if (answer.readByte() != Request.OK) throw new Refused(answer.readUTF());
        return answer;
    }

    @Override public void close() {
        open = false;
        wire.close();
    }
}
