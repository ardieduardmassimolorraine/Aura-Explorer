package com.atlascompany.aura;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** A tray that keeps files gathered from anywhere, to do one thing with all of them later. */
final class DropZone {
    /** The folder for files handed to Aura by other apps or devices. */
    static final String FOLDER = "Aura Drop";

    static List<File> list(Context c) {
        List<File> out = new ArrayList<>();
        for (String path : Ui.prefs(c).getString("drop_zone", "").split("\n")) {
            if (path.isEmpty()) continue;
            File f = Remote.is(new File(path)) ? null : new File(path);
            // What was moved or deleted since simply leaves the tray.
            if (f != null && f.exists()) out.add(f);
        }
        return out;
    }

    private static void save(Context c, List<File> files) {
        StringBuilder all = new StringBuilder();
        for (File f : files) all.append(f.getPath()).append('\n');
        Ui.prefs(c).edit().putString("drop_zone", all.toString()).apply();
    }

    static void add(Context c, List<File> files) {
        List<File> all = list(c);
        for (File f : files) if (!Remote.is(f) && !all.contains(f)) all.add(f);
        save(c, all);
    }

    static void remove(Context c, File file) {
        List<File> all = list(c);
        all.remove(file);
        save(c, all);
    }

    static void clear(Context c) { save(c, new ArrayList<>()); }
}
