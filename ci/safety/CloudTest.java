package com.atlascompany.aura;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

/** The uploads against a stand-in for Dropbox and Drive on this machine; no real account is used. */
public class CloudTest {
    static int checks;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
        System.out.println("ok  " + what);
    }

    static byte[] body(HttpExchange x) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        try (InputStream in = x.getRequestBody()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) all.write(buf, 0, n);
        }
        return all.toByteArray();
    }

    static void say(HttpExchange x, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(status, bytes.length);
        x.getResponseBody().write(bytes);
        x.close();
    }

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String here = "http://127.0.0.1:" + server.getAddress().getPort();
        ByteArrayOutputStream dropbox = new ByteArrayOutputStream(), drive = new ByteArrayOutputStream();
        String[] seen = new String[2];
        int[] polls = {0};
        server.createContext("/", x -> {
            String path = x.getRequestURI().getPath();
            byte[] got = body(x);
            String text = got.length < 2000 ? new String(got, StandardCharsets.UTF_8) : "";
            if (path.equals("/oauth2/token")) say(x, 200, "{\"access_token\": \"A\", \"refresh_token\": \"R\"}");
            else if (path.startsWith("/2/files/upload_session/")) {
                dropbox.write(got);
                if (path.endsWith("start")) say(x, 200, "{\"session_id\": \"s1\"}");
                else if (path.endsWith("finish")) {
                    seen[0] = x.getRequestHeaders().getFirst("Dropbox-API-Arg");
                    say(x, 200, "{\"size\": " + dropbox.size() + "}");
                } else say(x, 200, "null");
            } else if (path.equals("/device/code"))
                say(x, 200, "{\"device_code\":\"D\",\"user_code\":\"AB-CD\",\"verification_url\":\"https:\\/\\/google.com\\/device\",\"interval\":5}");
            else if (path.equals("/token")) {
                if (text.contains("device_code") && polls[0]++ == 0) say(x, 428, "{\"error\":\"authorization_pending\"}");
                else say(x, 200, "{\"access_token\": \"A\", \"refresh_token\": \"R\"}");
            } else if (path.equals("/upload/drive/v3/files")) {
                seen[1] = text;
                x.getResponseHeaders().add("Location", here + "/put");
                say(x, 200, "");
            } else if (path.equals("/put")) {
                drive.write(got);
                say(x, 200, "{\"size\": \"" + got.length + "\"}");
            } else say(x, 404, "no");
        });
        server.start();
        Cloud.dropboxApi = Cloud.dropboxContent = Cloud.googleAuth = Cloud.googleApi = here;

        byte[] data = new byte[Cloud.PIECE + 12345];
        new Random(5).nextBytes(data);
        File file = new File(Files.createTempDirectory("cloud").toFile(), "copia \"ñ\".zip");
        Files.write(file.toPath(), data);

        check(Cloud.dropboxPage("key", Cloud.verifier()).contains("code_challenge="), "the sign-in page asks with a challenge");
        check(Cloud.dropboxSignIn("key", " code ", "v").equals("R"), "the code becomes a lasting token");
        Cloud.dropboxSend("key", "R", file);
        check(Arrays.equals(dropbox.toByteArray(), data), "Dropbox gets every byte, in pieces");
        check(seen[0].contains("\\u00f1") && seen[0].contains("\\\"") && seen[0].contains("\"mode\":\"add\""),
                "odd names are written safely and nothing is replaced");
        Cloud.Code code = Cloud.googleStart("id");
        check(code.user.equals("AB-CD") && code.page.equals("https://google.com/device"), "Google's code is read");
        check(Cloud.googlePoll("id", "s", code) == null && "R".equals(Cloud.googlePoll("id", "s", code)), "waits until allowed");
        Cloud.driveSend("id", "s", "R", file);
        check(Arrays.equals(drive.toByteArray(), data), "Drive gets every byte");
        Cloud.googleApi = here + "/nothing";
        try {
            Cloud.driveSend("id", "s", "R", file);
            check(false, "failure");
        } catch (IOException expected) {
            check(expected.getMessage().contains("404"), "a refusal is reported");
        }
        server.stop(0);
        System.out.println("CloudTest: " + checks + " checks passed");
    }
}
