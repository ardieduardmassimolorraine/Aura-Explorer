package com.atlascompany.aura;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Small local-network server so a computer browser can browse, download and upload.
 * Every API call needs a session obtained with the PIN shown on the phone.
 * Pure Java (no Android classes) so it can be tested on a desktop.
 */
final class WebServer {
    private static final int MAX_ATTEMPTS = 5;

    final String pin;
    private final String token;
    private final File root;
    private final byte[] page;
    private final ServerSocket socket;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private int failures;

    WebServer(File root, byte[] page, int port) throws IOException {
        this.root = root.getCanonicalFile();
        this.page = page;
        SecureRandom r = new SecureRandom();
        pin = String.format(Locale.ROOT, "%06d", r.nextInt(1_000_000));
        byte[] t = new byte[24];
        r.nextBytes(t);
        StringBuilder s = new StringBuilder();
        for (byte b : t) s.append(String.format("%02x", b & 0xff));
        token = s.toString();
        socket = new ServerSocket(port);
        Thread accept = new Thread(() -> {
            while (!socket.isClosed()) {
                try {
                    Socket c = socket.accept();
                    pool.execute(() -> handle(c));
                } catch (Exception ignored) { }
            }
        });
        accept.setDaemon(true);
        accept.start();
    }

    int port() { return socket.getLocalPort(); }

    void stop() {
        try { socket.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    private void handle(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(30_000);
            InputStream in = new BufferedInputStream(c.getInputStream());
            OutputStream out = c.getOutputStream();
            String first = readLine(in);
            if (first == null) return;
            String[] req = first.split(" ");
            if (req.length < 2) return;
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int i = line.indexOf(':');
                if (i > 0) headers.put(line.substring(0, i).trim().toLowerCase(Locale.ROOT), line.substring(i + 1).trim());
                if (headers.size() > 80) return;
            }
            try {
                route(req[0], req[1], headers, in, out);
            } catch (Exception e) {
                reply(out, "400 Bad Request", "text/plain", "Request failed", "");
            }
            out.flush();
        } catch (IOException ignored) { }
    }

    private void route(String method, String target, Map<String, String> headers, InputStream in, OutputStream out) throws IOException {
        String path = target;
        Map<String, String> query = new HashMap<>();
        int q = target.indexOf('?');
        if (q >= 0) {
            path = target.substring(0, q);
            for (String pair : target.substring(q + 1).split("&")) {
                int i = pair.indexOf('=');
                if (i > 0) query.put(pair.substring(0, i), URLDecoder.decode(pair.substring(i + 1), "UTF-8"));
            }
        }
        if (method.equals("GET") && path.equals("/")) {
            head(out, "200 OK", "text/html; charset=utf-8", page.length, "");
            out.write(page);
            return;
        }
        // A custom header cannot be sent cross-site without permission, which blocks forged requests.
        boolean ours = "1".equals(headers.get("x-aura"));
        if (method.equals("POST") && path.equals("/api/login") && ours) {
            login(query.get("pin"), out);
            return;
        }
        String cookie = headers.getOrDefault("cookie", "");
        if (!cookie.contains("aura=" + token)) {
            reply(out, "401 Unauthorized", "text/plain", "Enter the PIN", "");
            return;
        }
        File f = resolve(query.getOrDefault("path", ""));
        if (method.equals("GET") && path.equals("/api/list")) {
            reply(out, "200 OK", "application/json", list(f), "");
        } else if (method.equals("GET") && path.equals("/api/download") && f.isFile()) {
            String name = URLEncoder.encode(f.getName(), "UTF-8").replace("+", "%20");
            head(out, "200 OK", "application/octet-stream", f.length(), "Content-Disposition: attachment; filename*=UTF-8''" + name + "\r\n");
            try (InputStream file = new FileInputStream(f)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = file.read(buf)) > 0) out.write(buf, 0, n);
            }
        } else if (method.equals("PUT") && path.equals("/api/upload") && ours && f.isDirectory()) {
            upload(f, query.get("name"), Long.parseLong(headers.get("content-length")), in);
            reply(out, "200 OK", "text/plain", "ok", "");
        } else if (method.equals("POST") && path.equals("/api/mkdir") && ours && f.isDirectory()) {
            boolean ok = child(f, query.get("name")).mkdir();
            reply(out, ok ? "200 OK" : "409 Conflict", "text/plain", ok ? "ok" : "exists", "");
        } else {
            reply(out, "404 Not Found", "text/plain", "Not found", "");
        }
    }

    private synchronized void login(String given, OutputStream out) throws IOException {
        if (failures >= MAX_ATTEMPTS) {
            reply(out, "429 Too Many Requests", "text/plain", "Locked. Reopen PC link on the phone.", "");
        } else if (given != null && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), pin.getBytes(StandardCharsets.UTF_8))) {
            failures = 0;
            reply(out, "200 OK", "text/plain", "ok", "Set-Cookie: aura=" + token + "; HttpOnly; SameSite=Strict; Path=/\r\n");
        } else {
            failures++;
            reply(out, "401 Unauthorized", "text/plain", "Wrong PIN", "");
        }
    }

    private File resolve(String relative) throws IOException {
        File f = new File(root, relative).getCanonicalFile();
        if (!FileOps.isInside(f, root)) throw new IOException("outside root");
        return f;
    }

    private static File child(File dir, String name) throws IOException {
        if (name == null || name.isEmpty() || name.contains("/") || name.equals(".") || name.equals("..")) throw new IOException("bad name");
        return new File(dir, name);
    }

    private void upload(File dir, String name, long length, InputStream in) throws IOException {
        File target = child(dir, name);
        File part = new File(dir, ".aura-upload-" + System.nanoTime());
        boolean done = false;
        try {
            try (OutputStream file = new FileOutputStream(part)) {
                byte[] buf = new byte[1 << 16];
                long left = length;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) throw new IOException("interrupted");
                    file.write(buf, 0, n);
                    left -= n;
                }
            }
            synchronized (this) { done = part.renameTo(FileOps.unique(target)); }
            if (!done) throw new IOException("cannot save");
        } finally {
            if (!done) part.delete();
        }
    }

    private static String list(File dir) {
        StringBuilder s = new StringBuilder("[");
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (s.length() > 1) s.append(',');
            s.append("{\"name\":").append(json(f.getName())).append(",\"dir\":").append(f.isDirectory())
                    .append(",\"size\":").append(f.isDirectory() ? 0 : f.length()).append(",\"time\":").append(f.lastModified()).append('}');
        }
        return s.append(']').toString();
    }

    private static String json(String v) {
        StringBuilder s = new StringBuilder("\"");
        for (char c : v.toCharArray()) {
            if (c == '"' || c == '\\') s.append('\\').append(c);
            else if (c < 0x20) s.append(String.format("\\u%04x", (int) c));
            else s.append(c);
        }
        return s.append('"').toString();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') {
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("line too long");
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private static void head(OutputStream out, String status, String type, long length, String extra) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + length
                + "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n"
                + extra + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static void reply(OutputStream out, String status, String type, String body, String extra) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        head(out, status, type, b.length, extra);
        out.write(b);
    }
}
