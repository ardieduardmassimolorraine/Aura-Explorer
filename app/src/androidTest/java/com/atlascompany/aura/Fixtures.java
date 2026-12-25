package com.atlascompany.aura;

import androidx.test.platform.app.InstrumentationRegistry;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Test files packaged by ci/fixtures.sh. */
final class Fixtures {

    static boolean exists(String name) {
        try {
            return Arrays.asList(InstrumentationRegistry.getInstrumentation().getContext().getAssets().list("fixtures")).contains(name);
        } catch (IOException e) {
            return false;
        }
    }

    static File copy(String name, File folder) throws IOException {
        folder.mkdirs();
        File out = new File(folder, name);
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("fixtures/" + (name.equals("tree.tar.gz") ? "targz.bin" : name));
             OutputStream os = new FileOutputStream(out)) {
            pipe(in, os);
        }
        return out;
    }

    private static void pipe(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    static Map<String, String> manifest() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("fixtures/manifest.sha256")) {
            pipe(in, bytes);
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : bytes.toString("UTF-8").split("\n"))
            if (line.length() > 66) out.put(line.substring(66), line.substring(0, 64));
        return out;
    }

    static String sha256(File f) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) digest.update(buf, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte b : digest.digest()) s.append(String.format("%02x", b & 0xFF));
        return s.toString();
    }

    static void wipe(File f) throws IOException {
        if (f.exists()) FileOps.delete(f, new AtomicBoolean(), x -> { });
    }
}
