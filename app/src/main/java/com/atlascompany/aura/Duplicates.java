package com.atlascompany.aura;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Finds files with identical contents. Two files are copies only if every byte agrees. */
final class Duplicates {
    private static final int FIRST_LOOK = 64 * 1024;

    /** The groups of copies, the ones wasting the most room first. */
    static List<List<File>> find(Map<Long, List<File>> bySize, AtomicBoolean stop) {
        List<List<File>> out = new ArrayList<>();
        for (List<File> same : bySize.values()) {
            if (same.size() < 2 || stop.get()) continue;
            // A look at the beginning rules out most files without reading them whole.
            for (List<File> alike : split(same, FIRST_LOOK, stop))
                out.addAll(same.get(0).length() <= FIRST_LOOK ? java.util.Collections.singletonList(alike)
                        : split(alike, Long.MAX_VALUE, stop));
        }
        out.sort((a, b) -> Long.compare(b.get(0).length() * (b.size() - 1), a.get(0).length() * (a.size() - 1)));
        return out;
    }

    private static List<List<File>> split(List<File> files, long limit, AtomicBoolean stop) {
        Map<String, List<File>> groups = new LinkedHashMap<>();
        for (File f : new ArrayList<>(files)) {
            String key = digest(f, limit, stop);
            if (key != null) groups.computeIfAbsent(key, k -> new ArrayList<>()).add(f);
        }
        List<List<File>> out = new ArrayList<>();
        for (List<File> group : groups.values()) if (group.size() > 1) out.add(group);
        return out;
    }

    /**
     * A fingerprint that means the same on this phone and on another device, to set a file here
     * against one over there. Null when it cannot be read.
     */
    static String stretches(File f, AtomicBoolean stop) {
        if (Remote.is(f)) return there(Remote.of(f), Long.MAX_VALUE, stop);
        final long stretch = 16L << 20;
        try (InputStream in = new FileInputStream(f)) {
            StringBuilder all = new StringBuilder();
            byte[] buffer = new byte[64 * 1024];
            long end = f.length();
            for (long at = 0; at < end; at += stretch) {
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                long left = Math.min(stretch, end - at);
                int n;
                while (left > 0 && (n = in.read(buffer, 0, (int) Math.min(buffer.length, left))) > 0) {
                    if (stop.get()) return null;
                    hash.update(buffer, 0, n);
                    left -= n;
                }
                all.append(new java.math.BigInteger(1, hash.digest()).toString(16)).append(' ');
            }
            return all.toString();
        } catch (IOException | NoSuchAlgorithmException unreadable) {
            return null;
        }
    }

    /** Another device works its own fingerprints out, a stretch at a time so no answer takes too long. */
    private static String there(Remote f, long limit, AtomicBoolean stop) {
        final long stretch = 16L << 20;
        try {
            com.atlascompany.aura.link.Requester other = Devices.requester(f.device);
            long end = Math.min(limit, f.length());
            StringBuilder all = new StringBuilder();
            for (long at = 0; at < end; at += stretch) {
                if (stop.get()) return null;
                all.append(other.hash(f.rel, at, Math.min(stretch, end - at))).append(' ');
            }
            return all.toString();
        } catch (IOException gone) {
            return null;
        }
    }

    private static String digest(File f, long limit, AtomicBoolean stop) {
        if (Remote.is(f)) return there(Remote.of(f), limit, stop);
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            long left = limit;
            int n;
            while (left > 0 && (n = in.read(buffer, 0, (int) Math.min(buffer.length, left))) > 0) {
                if (stop.get()) return null;
                hash.update(buffer, 0, n);
                left -= n;
            }
            return new java.math.BigInteger(1, hash.digest()).toString(16);
        } catch (IOException | NoSuchAlgorithmException unreadable) {
            return null;
        }
    }
}
