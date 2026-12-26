package com.atlascompany.aura.link;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/** What the QR code says: where the computer is, and the key for talking to it. */
public final class LinkCode {
    private static final String START = "aura://link?";

    public final List<String> hosts;
    public final int port;
    public final byte[] key;
    public final String name;

    public LinkCode(List<String> hosts, int port, byte[] key, String name) {
        this.hosts = hosts;
        this.port = port;
        this.key = key;
        this.name = name;
    }

    @Override public String toString() {
        return START + "h=" + String.join(",", hosts) + "&p=" + port
                + "&k=" + Base64.getUrlEncoder().withoutPadding().encodeToString(key) + "&n=" + encode(name);
    }

    /** Null when the text is not one of these codes. */
    public static LinkCode parse(String text) {
        if (text == null || !text.trim().startsWith(START)) return null;
        List<String> hosts = new ArrayList<>();
        int port = 0;
        byte[] key = null;
        String name = "";
        try {
            for (String part : text.trim().substring(START.length()).split("&")) {
                int eq = part.indexOf('=');
                if (eq < 0) continue;
                String id = part.substring(0, eq), value = part.substring(eq + 1);
                if (id.equals("h")) hosts.addAll(Arrays.asList(value.split(",")));
                else if (id.equals("p")) port = Integer.parseInt(value);
                else if (id.equals("k")) key = Base64.getUrlDecoder().decode(value);
                else if (id.equals("n")) name = URLDecoder.decode(value, "UTF-8");
            }
        } catch (IllegalArgumentException | UnsupportedEncodingException broken) {
            return null;
        }
        if (hosts.isEmpty() || port <= 0 || port > 65535 || key == null || key.length != 32) return null;
        return new LinkCode(hosts, port, key, name);
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
