package com.atlascompany.aura.link;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The encrypted line between the phone and the computer. Both know a random 256-bit key that travelled
 * only inside the QR code, so it never crosses the network. Each connection derives fresh keys from it
 * (one per direction) and every message is sealed with AES-GCM and numbered: nobody on the Wi-Fi can
 * read it, change it, repeat it, or pretend to be either side.
 */
public final class Wire implements Closeable {
    /** Files travel in pieces of this size. */
    public static final int CHUNK = 512 * 1024;
    private static final int LARGEST = CHUNK + 64 * 1024;
    private static final byte[] MAGIC = "AURA1".getBytes(StandardCharsets.US_ASCII);

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private SecretKeySpec sending, receiving;
    private long sent, received;

    private Wire(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 1 << 16));
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 1 << 16));
    }

    /** The phone speaks first. */
    public static Wire phone(Socket socket, byte[] key) throws IOException, GeneralSecurityException {
        Wire w = new Wire(socket);
        byte[] mine = random(16), theirs = new byte[16];
        w.out.write(MAGIC);
        w.out.write(mine);
        w.out.flush();
        w.in.readFully(theirs);
        w.sending = derive(key, "phone", mine, theirs);
        w.receiving = derive(key, "computer", mine, theirs);
        return w;
    }

    public static Wire computer(Socket socket, byte[] key) throws IOException, GeneralSecurityException {
        Wire w = new Wire(socket);
        byte[] magic = new byte[MAGIC.length], theirs = new byte[16], mine = random(16);
        w.in.readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("Not Aura Explorer");
        w.in.readFully(theirs);
        w.out.write(mine);
        w.out.flush();
        w.sending = derive(key, "computer", theirs, mine);
        w.receiving = derive(key, "phone", theirs, mine);
        return w;
    }

    public static byte[] random(int length) {
        byte[] out = new byte[length];
        new SecureRandom().nextBytes(out);
        return out;
    }

    private static SecretKeySpec derive(byte[] key, String side, byte[] phone, byte[] computer) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        mac.update(side.getBytes(StandardCharsets.US_ASCII));
        mac.update(phone);
        mac.update(computer);
        return new SecretKeySpec(mac.doFinal(), "AES");
    }

    private static byte[] seal(int mode, SecretKeySpec key, long number, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(number).array()));
        return cipher.doFinal(data);
    }

    public void send(byte[] message) throws IOException, GeneralSecurityException {
        byte[] sealed = seal(Cipher.ENCRYPT_MODE, sending, sent++, message);
        out.writeInt(sealed.length);
        out.write(sealed);
        out.flush();
    }

    public byte[] receive() throws IOException, GeneralSecurityException {
        int length = in.readInt();
        if (length < 16 || length > LARGEST) throw new IOException("Bad message");
        byte[] sealed = new byte[length];
        in.readFully(sealed);
        return seal(Cipher.DECRYPT_MODE, receiving, received++, sealed);
    }

    @Override public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
