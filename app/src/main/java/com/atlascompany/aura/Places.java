package com.atlascompany.aura;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The user's pinned folders and files, plus the standard places. */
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

    static void shift(Context c, String path, int by) {
        List<String> p = pins(c);
        int i = p.indexOf(path), j = i + by;
        if (i < 0 || j < 0 || j >= p.size()) return;
        p.set(i, p.get(j));
        p.set(j, path);
        save(c, p);
    }

    static List<File> standard(Context c) {
        Set<String> hidden = Ui.prefs(c).getStringSet("hidden_places", new HashSet<>());
        List<File> out = new ArrayList<>();
        for (String name : Arrays.asList("Download", "DCIM", "Pictures", "Music", "Movies", "Documents")) {
            File f = new File(home(), name);
            if (f.isDirectory() && !hidden.contains(f.getPath())) out.add(f);
        }
        return out;
    }

    static void hide(Context c, File f) {
        Set<String> hidden = new HashSet<>(Ui.prefs(c).getStringSet("hidden_places", new HashSet<>()));
        hidden.add(f.getPath());
        Ui.prefs(c).edit().putStringSet("hidden_places", hidden).apply();
    }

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
