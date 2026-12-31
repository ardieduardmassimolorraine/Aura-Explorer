package com.atlascompany.aura.link;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Finds an already paired device again after the router gave it a new address. The question carries
 * nothing secret, and only a holder of the pairing key can write an answer that is believed.
 */
public final class Beacon implements Closeable {
    public static final int PORT = 47810;
    private static final byte[] ASK = "AURA?".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TELL = "AURA!".getBytes(StandardCharsets.US_ASCII);

    private final DatagramSocket socket;

    public Beacon(byte[] key, int port) throws IOException {
        socket = new DatagramSocket(null);
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(PORT));
        Thread t = new Thread(() -> {
            byte[] room = new byte[64];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(room, room.length);
                    socket.receive(p);
                    if (p.getLength() != ASK.length + 16 || !Arrays.equals(Arrays.copyOf(room, ASK.length), ASK)) continue;
                    byte[] nonce = Arrays.copyOfRange(room, ASK.length, p.getLength());
                    byte[] answer = ByteBuffer.allocate(TELL.length + 4 + 32).put(TELL).putInt(port)
                            .put(proof(key, nonce, port)).array();
                    socket.send(new DatagramPacket(answer, answer.length, p.getSocketAddress()));
                } catch (IOException | GeneralSecurityException e) {
                    // One lost question does not matter; it is asked again.
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static byte[] proof(byte[] key, byte[] nonce, int port) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        mac.update("beacon".getBytes(StandardCharsets.US_ASCII));
        mac.update(nonce);
        mac.update(ByteBuffer.allocate(4).putInt(port).array());
        return mac.doFinal();
    }

    /** Asks the local network where the holder of this key is now; null when nobody answers. */
    public static InetSocketAddress find(byte[] key, int waitMillis) {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            byte[] nonce = Wire.random(16);
            byte[] question = ByteBuffer.allocate(ASK.length + 16).put(ASK).put(nonce).array();
            Set<InetAddress> everyone = new LinkedHashSet<>();
            everyone.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                if (n.isUp() && !n.isLoopback())
                    for (InterfaceAddress a : n.getInterfaceAddresses())
                        if (a.getBroadcast() != null) everyone.add(a.getBroadcast());
            for (InetAddress to : everyone) {
                try {
                    s.send(new DatagramPacket(question, question.length, to, PORT));
                } catch (IOException unreachable) {
                    // Other networks may still carry it.
                }
            }
            long end = System.currentTimeMillis() + waitMillis;
            byte[] room = new byte[64];
            while (System.currentTimeMillis() < end) {
                s.setSoTimeout((int) Math.max(1, end - System.currentTimeMillis()));
                DatagramPacket p = new DatagramPacket(room, room.length);
                s.receive(p);
                if (p.getLength() != TELL.length + 4 + 32 || !Arrays.equals(Arrays.copyOf(room, TELL.length), TELL)) continue;
                int port = ByteBuffer.wrap(room, TELL.length, 4).getInt();
                if (MessageDigest.isEqual(proof(key, nonce, port), Arrays.copyOfRange(room, TELL.length + 4, p.getLength())))
                    return new InetSocketAddress(p.getAddress(), port);
            }
        } catch (IOException | GeneralSecurityException none) {
            // Not found.
        }
        return null;
    }

    @Override public void close() { socket.close(); }
}
