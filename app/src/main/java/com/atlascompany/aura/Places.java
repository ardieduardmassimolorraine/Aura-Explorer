package com.atlascompany.aura;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** The user's places and the files pinned to the top of their folders. */
final class Places {
    static File home() { return Environment.getExternalStorageDirectory(); }

    static File trash() { return new File(home(), ".AuraTrash"); }

    static List<String> pins(Context c) {
        String s = Ui.prefs(c).getString("pins", null);
        if (s == null) { // bring over version 1 bookmarks
            List<String> old = new ArrayList<>(Ui.prefs(c).getStringSet("bookmarks", new HashSet<>()));
            save(c, old);
            return old;
        }
        List<String> out = new ArrayList<>();
        for (String line : s.split("\n")) if (!line.isEmpty()) out.add(line);
        return out;
    }

    static void save(Context c, List<String> pins) {
        Ui.prefs(c).edit().putString("pins", String.join("\n", pins)).apply();
    }

    static boolean isPinned(Context c, File f) { return pins(c).contains(f.getPath()); }

    static void toggle(Context c, File f) {
        List<String> p = pins(c);
        if (!p.remove(f.getPath())) p.add(f.getPath());
        save(c, p);
    }

    /** A folder or file the user keeps at hand, under whatever name they like. */
    static final class Place {
        final File file;
        final String name;

        Place(File file, String name) { this.file = file; this.name = name; }
    }

    /** Everything in Places, in the user's order. It starts with the usual folders. */
    static List<Place> list(Context c) {
        String saved = Ui.prefs(c).getString("places", null);
        if (saved == null) return defaults();
        List<Place> out = new ArrayList<>();
        for (String line : saved.split("\n")) {
            int tab = line.indexOf('\t');
            if (line.isEmpty()) continue;
            File f = new File(tab < 0 ? line : line.substring(0, tab));
            out.add(new Place(f, tab < 0 ? name(f) : line.substring(tab + 1)));
        }
        return out;
    }

    private static List<Place> defaults() {
        List<Place> out = new ArrayList<>();
        for (String folder : Arrays.asList("Download", "DCIM", "Pictures", "Music", "Movies", "Documents")) {
            File f = new File(home(), folder);
            if (f.isDirectory()) out.add(new Place(f, folder));
        }
        return out;
    }

    private static void store(Context c, List<Place> places) {
        StringBuilder out = new StringBuilder();
        for (Place p : places) out.append(p.file.getPath()).append('\t').append(p.name).append('\n');
        Ui.prefs(c).edit().putString("places", out.toString()).apply();
    }

    private static int indexOf(List<Place> places, File f) {
        for (int i = 0; i < places.size(); i++) if (places.get(i).file.equals(f)) return i;
        return -1;
    }

    static boolean has(Context c, File f) { return indexOf(list(c), f) >= 0; }

    static void add(Context c, File f) {
        List<Place> all = list(c);
        if (indexOf(all, f) >= 0) return;
        all.add(new Place(f, name(f)));
        store(c, all);
    }

    static void remove(Context c, File f) {
        List<Place> all = list(c);
        int i = indexOf(all, f);
        if (i < 0) return;
        all.remove(i);
        store(c, all);
    }

    static void rename(Context c, File f, String to) {
        List<Place> all = list(c);
        int i = indexOf(all, f);
        String clean = to.replace('\t', ' ').replace('\n', ' ').trim();
        if (i < 0 || clean.isEmpty()) return;
        all.set(i, new Place(f, clean));
        store(c, all);
    }

    static void shift(Context c, File f, int by) {
        List<Place> all = list(c);
        int i = indexOf(all, f), j = i + by;
        if (i < 0 || j < 0 || j >= all.size()) return;
        java.util.Collections.swap(all, i, j);
        store(c, all);
    }

    /** A renamed or moved folder keeps its place. */
    static void moved(Context c, File from, File to) {
        FileTags.moved(from, to);
        List<Place> all = list(c);
        int i = indexOf(all, from);
        if (i < 0) return;
        Place p = all.get(i);
        all.set(i, new Place(to, p.name.equals(name(from)) ? name(to) : p.name));
        store(c, all);
    }

    static void restore(Context c) { Ui.prefs(c).edit().remove("places").apply(); }

    /** SD cards and USB drives. */
    static List<File> volumes(Context c) {
        List<File> out = new ArrayList<>();
        for (File f : c.getExternalFilesDirs(null)) {
            if (f == null) continue;
            int i = f.getPath().indexOf("/Android/");
            if (i < 0) continue;
            File volume = new File(f.getPath().substring(0, i));
            if (!volume.equals(home())) out.add(volume);
        }
        return out;
    }

    static String name(File f) {
        if (f.equals(home())) return L.t("Internal storage");
        if (f.equals(trash())) return L.t("Trash");
        return f.getName().isEmpty() ? "/" : f.getName();
    }
}
