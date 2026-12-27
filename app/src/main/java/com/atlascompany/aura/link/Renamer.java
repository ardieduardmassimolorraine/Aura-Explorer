package com.atlascompany.aura.link;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Renames many files at once, on the phone and on the computer. */
public final class Renamer {
    public static final class Rules {
        /** A whole new name, such as "Trip {n}"; empty keeps the old one. */
        public String pattern = "";
        public String find = "", replace = "", prefix = "", suffix = "";
        public boolean regex, matchCase;
        /** What find and replace and the letter case touch: 0 the name, 1 the extension, 2 both. */
        public int scope;
        /** 0 as is, 1 lower, 2 UPPER, 3 Title. */
        public int letters;
        public int start = 1, digits = 1;
    }

    /** What the rules need to know about something being renamed, wherever it is. */
    public static final class Source {
        final String name;
        final boolean folder;
        final long modified;

        public Source(String name, boolean folder, long modified) {
            this.name = name;
            this.folder = folder;
            this.modified = modified;
        }
    }

    /** The names the rules would give. Throws IllegalArgumentException for a broken expression. */
    public static List<String> preview(List<File> files, Rules r) {
        List<Source> sources = new ArrayList<>();
        for (File f : files) sources.add(new Source(f.getName(), f.isDirectory(), f.lastModified()));
        return names(sources, r);
    }

    /** The same, for files that are on the other device. */
    public static List<String> names(List<Source> files, Rules r) {
        Pattern wanted = r.find.isEmpty() ? null : Pattern.compile(r.regex ? r.find : Pattern.quote(r.find),
                r.matchCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        List<String> out = new ArrayList<>();
        int number = r.start;
        for (Source f : files) {
            String full = f.name;
            int dot = f.folder ? -1 : full.lastIndexOf('.');
            String base = dot > 0 ? full.substring(0, dot) : full, ext = dot > 0 ? full.substring(dot + 1) : "";
            String n = String.format(Locale.ROOT, "%0" + Math.max(1, Math.min(8, r.digits)) + "d", number++);
            String date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(f.modified));
            if (!r.pattern.isEmpty()) base = expand(r.pattern, base, n, date);
            if (wanted != null) {
                String with = expand(r.replace, base, n, date);
                if (!r.regex) with = Matcher.quoteReplacement(with);
                try {
                    if (r.scope == 2) {
                        String whole = wanted.matcher(join(base, ext)).replaceAll(with);
                        int at = ext.isEmpty() ? -1 : whole.lastIndexOf('.');
                        base = at > 0 ? whole.substring(0, at) : whole;
                        ext = at > 0 ? whole.substring(at + 1) : "";
                    } else if (r.scope == 1) ext = wanted.matcher(ext).replaceAll(with);
                    else base = wanted.matcher(base).replaceAll(with);
                } catch (IndexOutOfBoundsException e) {
                    throw new IllegalArgumentException("Bad replacement");
                }
            }
            if (r.scope != 1) base = letters(base, r.letters);
            if (r.scope != 0) ext = letters(ext, r.letters == 3 ? 0 : r.letters);
            base = expand(r.prefix, full, n, date) + base + expand(r.suffix, full, n, date);
            out.add(join(base, ext));
        }
        return out;
    }

    private static String join(String base, String ext) { return ext.isEmpty() ? base : base + "." + ext; }

    private static String expand(String text, String name, String n, String date) {
        return text.replace("{n}", n).replace("{date}", date).replace("{name}", name);
    }

    private static String letters(String s, int how) {
        if (how == 1) return s.toLowerCase(Locale.ROOT);
        if (how == 2) return s.toUpperCase(Locale.ROOT);
        if (how != 3) return s;
        StringBuilder b = new StringBuilder(s.toLowerCase(Locale.ROOT));
        boolean start = true;
        for (int i = 0; i < b.length(); i++) {
            if (start) b.setCharAt(i, Character.toUpperCase(b.charAt(i)));
            start = !Character.isLetterOrDigit(b.charAt(i)) && b.charAt(i) != '\'';
        }
        return b.toString();
    }

    /** Which of the new names cannot be used: invalid, repeated, or already taken by another file. */
    public static boolean[] problems(List<File> files, List<String> names) {
        boolean[] bad = new boolean[files.size()];
        Set<String> leaving = new HashSet<>();
        for (int i = 0; i < files.size(); i++)
            if (!files.get(i).getName().equals(names.get(i))) leaving.add(key(files.get(i)));
        Map<String, Integer> taken = new HashMap<>();
        for (int i = 0; i < files.size(); i++) {
            String name = names.get(i);
            if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")) {
                bad[i] = true;
                continue;
            }
            File to = new File(files.get(i).getParentFile(), name);
            Integer other = taken.put(key(to), i);
            if (other != null) bad[i] = bad[other] = true;
            if (!name.equals(files.get(i).getName()) && to.exists()
                    && !key(to).equals(key(files.get(i))) && !leaving.contains(key(to))) bad[i] = true;
        }
        return bad;
    }

    private static String key(File f) { return f.getAbsolutePath().toLowerCase(Locale.ROOT); }

    /** Renames all or nothing, going through temporary names so files can swap. Returns the new files. */
    public static List<File> apply(List<File> files, List<String> names) throws IOException {
        for (boolean bad : problems(files, names)) if (bad) throw new IOException("Some names cannot be used");
        List<File> now = new ArrayList<>(files);
        long stamp = System.nanoTime();
        try {
            for (int i = 0; i < files.size(); i++)
                if (!files.get(i).getName().equals(names.get(i)))
                    move(now, i, new File(files.get(i).getParentFile(), ".aura-rename-" + stamp + "-" + i));
            for (int i = 0; i < files.size(); i++)
                if (!files.get(i).getName().equals(names.get(i))) {
                    File to = new File(files.get(i).getParentFile(), names.get(i));
                    if (to.exists()) throw new IOException("That name already exists");
                    move(now, i, to);
                }
        } catch (IOException failed) {
            // Put everything back, first out of the way and then home.
            for (int i = 0; i < files.size(); i++)
                if (!now.get(i).equals(files.get(i))) {
                    File aside = new File(files.get(i).getParentFile(), ".aura-back-" + stamp + "-" + i);
                    if (now.get(i).renameTo(aside)) now.set(i, aside);
                }
            for (int i = 0; i < files.size(); i++)
                if (!now.get(i).equals(files.get(i))) now.get(i).renameTo(files.get(i));
            throw failed;
        }
        return now;
    }

    private static void move(List<File> now, int i, File to) throws IOException {
        if (!now.get(i).renameTo(to)) throw new IOException("Could not rename " + now.get(i).getName());
        now.set(i, to);
    }
}
