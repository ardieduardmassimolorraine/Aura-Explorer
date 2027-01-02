package com.atlascompany.aura;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sends files to the person's own Dropbox or Google Drive, with the app key they create there.
 * Aura has no server of its own, and it only adds files: nothing in the cloud is replaced or removed.
 */
final class Cloud {
    static String dropboxApi = "https://api.dropboxapi.com", dropboxContent = "https://content.dropboxapi.com";
    static String googleAuth = "https://oauth2.googleapis.com", googleApi = "https://www.googleapis.com";

    static final int PIECE = 8 * 1024 * 1024;

    /** A random secret for one sign-in with Dropbox. */
    static String verifier() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String dropboxPage(String appKey, String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return "https://www.dropbox.com/oauth2/authorize?client_id=" + enc(appKey)
                    + "&response_type=code&token_access_type=offline&code_challenge_method=S256&code_challenge="
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Trades the code the person copied for a token that lasts. */
    static String dropboxSignIn(String appKey, String code, String verifier) throws IOException {
        return need(form(dropboxApi + "/oauth2/token", "grant_type=authorization_code&code=" + enc(code.trim())
                + "&client_id=" + enc(appKey) + "&code_verifier=" + enc(verifier)), "refresh_token");
    }

    static void dropboxSend(String appKey, String refresh, File file) throws IOException {
        String token = need(form(dropboxApi + "/oauth2/token", "grant_type=refresh_token&refresh_token=" + enc(refresh)
                + "&client_id=" + enc(appKey)), "access_token");
        String base = dropboxContent + "/2/files/upload_session/";
        long size = file.length();
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] piece = read(in, size);
            String session = need(content(base + "start", token, "{\"close\":false}", piece), "session_id");
            long at = piece.length;
            while (at < size) {
                piece = read(in, size - at);
                content(base + "append_v2", token, "{\"cursor\":{\"session_id\":" + quote(session) + ",\"offset\":" + at
                        + "},\"close\":false}", piece);
                at += piece.length;
            }
            String done = content(base + "finish", token, "{\"cursor\":{\"session_id\":" + quote(session) + ",\"offset\":" + at
                    + "},\"commit\":{\"path\":" + quote("/" + file.getName()) + ",\"mode\":\"add\",\"autorename\":true}}", new byte[0]);
            if (number(done, "size") != size) throw new IOException("Dropbox received a different size");
        }
    }

    private static byte[] read(RandomAccessFile in, long left) throws IOException {
        byte[] piece = new byte[(int) Math.min(PIECE, left)];
        in.readFully(piece);
        return piece;
    }

    private static String content(String url, String token, String argument, byte[] body) throws IOException {
        HttpURLConnection c = open(url, "POST");
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Dropbox-API-Arg", argument);
        c.setRequestProperty("Content-Type", "application/octet-stream");
        return send(c, body);
    }

    /** What to show the person so that they allow Aura on any browser. */
    static final class Code {
        String device, user, page;
        int every;
    }

    static Code googleStart(String clientId) throws IOException {
        String answer = form(googleAuth + "/device/code", "client_id=" + enc(clientId)
                + "&scope=" + enc("https://www.googleapis.com/auth/drive.file"));
        Code code = new Code();
        code.device = need(answer, "device_code");
        code.user = need(answer, "user_code");
        code.page = need(answer, "verification_url");
        code.every = (int) Math.max(5, number(answer, "interval"));
        return code;
    }

    /** The lasting token once the person has allowed it; null while they have not yet. */
    static String googlePoll(String clientId, String secret, Code code) throws IOException {
        try {
            return need(form(googleAuth + "/token", "client_id=" + enc(clientId) + "&client_secret=" + enc(secret)
                    + "&device_code=" + enc(code.device) + "&grant_type=" + enc("urn:ietf:params:oauth:grant-type:device_code")),
                    "refresh_token");
        } catch (IOException e) {
            String why = String.valueOf(e.getMessage());
            if (why.contains("authorization_pending") || why.contains("slow_down")) return null;
            throw e;
        }
    }

    static void driveSend(String clientId, String secret, String refresh, File file) throws IOException {
        String token = need(form(googleAuth + "/token", "grant_type=refresh_token&refresh_token=" + enc(refresh)
                + "&client_id=" + enc(clientId) + "&client_secret=" + enc(secret)), "access_token");
        long size = file.length();
        HttpURLConnection c = open(googleApi + "/upload/drive/v3/files?uploadType=resumable&fields=size", "POST");
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        c.setRequestProperty("X-Upload-Content-Length", String.valueOf(size));
        send(c, ("{\"name\":" + quote(file.getName()) + "}").getBytes(StandardCharsets.UTF_8));
        String where = c.getHeaderField("Location");
        if (where == null) throw new IOException("Google Drive did not open an upload");
        HttpURLConnection up = open(where, "PUT");
        up.setRequestProperty("Authorization", "Bearer " + token);
        up.setRequestProperty("Content-Type", "application/octet-stream");
        up.setDoOutput(true);
        up.setFixedLengthStreamingMode(size);
        try (OutputStream out = up.getOutputStream(); RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        if (number(answer(up), "size") != size) throw new IOException("Google Drive received a different size");
    }

    private static HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        return c;
    }

    private static String form(String url, String body) throws IOException {
        HttpURLConnection c = open(url, "POST");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        return send(c, body.getBytes(StandardCharsets.UTF_8));
    }

    private static String send(HttpURLConnection c, byte[] body) throws IOException {
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(body.length);
        try (OutputStream out = c.getOutputStream()) {
            out.write(body);
        }
        return answer(c);
    }

    private static String answer(HttpURLConnection c) throws IOException {
        int status = c.getResponseCode();
        InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        if (in != null) try (InputStream close = in) {
            byte[] buf = new byte[8192];
            for (int n; (n = close.read(buf)) > 0 && all.size() < 1 << 20; ) all.write(buf, 0, n);
        }
        String text = new String(all.toByteArray(), StandardCharsets.UTF_8);
        if (status >= 400) throw new IOException("The cloud said no (" + status + "): "
                + (text.length() > 200 ? text.substring(0, 200) : text));
        return text;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** JSON text that is also safe in a web header, which takes plain ASCII only. */
    static String quote(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') out.append('\\').append(ch);
            else if (ch < 32 || ch > 126) out.append(String.format("\\u%04x", (int) ch));
            else out.append(ch);
        }
        return out.append('"').toString();
    }

    private static String need(String json, String field) throws IOException {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) throw new IOException("Unexpected answer from the cloud");
        return m.group(1).replace("\\/", "/").replace("\\u003d", "=");
    }

    private static long number(String json, String field) throws IOException {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"?(\\d+)").matcher(json);
        if (!m.find()) throw new IOException("Unexpected answer from the cloud");
        return Long.parseLong(m.group(1));
    }
}
