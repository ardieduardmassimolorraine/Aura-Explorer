package com.atlascompany.aura;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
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
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Small local-network server so a computer can browse and manage the phone's files.
 * Every API call needs a session obtained with the PIN shown on the phone.
 * Pure Java (no Android classes) so it can be tested on a desktop. See docs/PC-LINK-API.md.
 */
final class WebServer {
    private static final int MAX_ATTEMPTS = 5;

    final String pin;
    volatile boolean allowChanges = true;
    private final String token, version;
    private final File root;
    private final byte[] page;
    private final ServerSocket socket;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private int failures;

    WebServer(File root, byte[] page, int port, String version) throws IOException {
        this.root = root.getCanonicalFile();
        this.page = page;
        this.version = version;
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
            OutputStream out = new BufferedOutputStream(c.getOutputStream(), 1 << 16);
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
        boolean get = method.equals("GET");
        if (get && path.equals("/api/info")) {
            reply(out, "200 OK", "application/json", "{\"app\":\"Aura Explorer\",\"version\":" + json(version) + ",\"api\":1,\"free\":"
                    + root.getFreeSpace() + ",\"total\":" + root.getTotalSpace() + ",\"changes\":" + allowChanges + "}", "");
        } else if (get && path.equals("/api/list")) {
            reply(out, "200 OK", "application/json", list(f), "");
        } else if (get && path.equals("/api/search") && f.isDirectory()) {
            StringBuilder s = new StringBuilder("[");
            search(f, query.getOrDefault("q", "").toLowerCase(Locale.ROOT), s, new int[1]);
            reply(out, "200 OK", "application/json", s.append(']').toString(), "");
        } else if (get && path.equals("/api/download") && f.isFile()) {
            sendFile(out, f, "application/octet-stream", "Content-Disposition: attachment; filename*=UTF-8''" + encode(f.getName()) + "\r\n");
        } else if (get && path.equals("/api/view") && f.isFile() && imageType(f.getName()) != null) {
            sendFile(out, f, imageType(f.getName()), "");
        } else if (get && path.equals("/api/zip") && f.isDirectory()) {
            // Length is unknown while zipping, so the end of the connection marks the end of the file.
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nConnection: close\r\nContent-Disposition: attachment; filename*=UTF-8''"
                    + encode(f.equals(root) ? "Phone" : f.getName()) + ".zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            ZipOutputStream zip = new ZipOutputStream(out);
            zip(zip, f, "");
            zip.finish();
        } else if (!ours) {
            reply(out, "404 Not Found", "text/plain", "Not found", "");
        } else if (!allowChanges) {
            reply(out, "403 Forbidden", "text/plain", "Changes are turned off on the phone", "");
        } else if (method.equals("PUT") && path.equals("/api/upload") && f.isDirectory()) {
            upload(f, query.get("name"), Long.parseLong(headers.get("content-length")), in);
            reply(out, "200 OK", "text/plain", "ok", "");
        } else if (method.equals("POST") && path.equals("/api/mkdir") && f.isDirectory()) {
            result(out, child(f, query.get("name")).mkdir());
        } else if (method.equals("POST") && path.equals("/api/rename") && !f.equals(root) && f.exists()) {
            File to = child(f.getParentFile(), query.get("name"));
            result(out, !to.exists() && f.renameTo(to));
        } else if (method.equals("POST") && path.equals("/api/trash") && !f.equals(root) && f.exists()) {
            File trash = new File(root, ".AuraTrash");
            trash.mkdirs();
            if (f.equals(trash)) throw new IOException("trash");
            synchronized (this) { result(out, f.renameTo(FileOps.unique(new File(trash, f.getName())))); }
        } else {
            reply(out, "404 Not Found", "text/plain", "Not found", "");
        }
    }

    private static void result(OutputStream out, boolean ok) throws IOException {
        reply(out, ok ? "200 OK" : "409 Conflict", "text/plain", ok ? "ok" : "That did not work. Does the name already exist?", "");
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

    private static void sendFile(OutputStream out, File f, String type, String extra) throws IOException {
        head(out, "200 OK", type, f.length(), extra);
        try (InputStream in = new FileInputStream(f)) {
            copy(in, out);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private static void zip(ZipOutputStream zip, File dir, String prefix) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath())) continue;
            if (f.isDirectory()) zip(zip, f, prefix + f.getName() + "/");
            else {
                zip.putNextEntry(new ZipEntry(prefix + f.getName()));
                try (InputStream in = new FileInputStream(f)) { copy(in, zip); }
                zip.closeEntry();
            }
        }
    }

    private static String imageType(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        return null;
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

    private static void entry(StringBuilder s, File f, String path) {
        if (s.length() > 1) s.append(',');
        s.append("{\"name\":").append(json(f.getName())).append(",\"dir\":").append(f.isDirectory())
                .append(",\"size\":").append(f.isDirectory() ? 0 : f.length()).append(",\"time\":").append(f.lastModified());
        if (path != null) s.append(",\"path\":").append(json(path));
        s.append('}');
    }

    private static String list(File dir) {
        StringBuilder s = new StringBuilder("[");
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (!f.getName().startsWith(".")) entry(s, f, null);
        return s.append(']').toString();
    }

    private void search(File dir, String q, StringBuilder s, int[] count) {
        File[] files = dir.listFiles();
        if (files == null || q.isEmpty()) return;
        for (File f : files) {
            if (count[0] >= 300) return;
            if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath())) continue;
            if (f.getName().toLowerCase(Locale.ROOT).contains(q)) {
                entry(s, f, f.getPath().substring(root.getPath().length() + 1));
                count[0]++;
            }
            if (f.isDirectory()) search(f, q, s, count);
        }
    }

    private static String encode(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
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
