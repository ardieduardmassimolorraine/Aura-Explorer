package com.atlascompany.aura;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** What was done with files, kept on the phone so it can be looked up days later. */
final class History {
    private static final int KEPT = 3000;

    static final class Line {
        final long when;
        final String what, detail, outcome;

        Line(long when, String what, String detail, String outcome) {
            this.when = when;
            this.what = what;
            this.detail = detail;
            this.outcome = outcome;
        }
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "history.tsv"); }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    /** outcome is empty when it went well. */
    static synchronized void add(Context c, String what, String detail, String outcome) {
        List<String> lines = read(c);
        lines.add(System.currentTimeMillis() + "\t" + clean(what) + "\t" + clean(detail) + "\t" + clean(outcome));
        while (lines.size() > KEPT) lines.remove(0);
        try {
            Files.write(file(c).toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException full) {
            // A history that cannot be written must never stop the work itself.
        }
    }

    private static List<String> read(Context c) {
        try {
            return new ArrayList<>(Files.readAllLines(file(c).toPath(), StandardCharsets.UTF_8));
        } catch (IOException none) {
            return new ArrayList<>();
        }
    }

    /** Newest first. */
    static synchronized List<Line> list(Context c) {
        List<Line> out = new ArrayList<>();
        for (String raw : read(c)) {
            String[] p = raw.split("\t", -1);
            if (p.length < 4) continue;
            try {
                out.add(0, new Line(Long.parseLong(p[0]), p[1], p[2], p[3]));
            } catch (NumberFormatException damaged) {
                // Skipped.
            }
        }
        return out;
    }

    static synchronized void clear(Context c) { file(c).delete(); }
}
