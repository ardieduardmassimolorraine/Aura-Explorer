package com.atlascompany.aura;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Sets of empty folders to start a project with, such as the ones for a song or a course. */
final class Templates {
    static final class Template {
        final String name;
        final List<String> folders;
        /** Made by the person, so it can be deleted. */
        final boolean own;

        Template(String name, List<String> folders, boolean own) {
            this.name = name;
            this.folders = folders;
            this.own = own;
        }
    }

    private static Template ready(String name, String... folders) {
        List<String> all = new ArrayList<>();
        for (String f : folders) all.add(L.t(f));
        return new Template(L.t(name), all, false);
    }

    static List<Template> list(Context c) {
        List<Template> out = new ArrayList<>();
        out.add(ready("Music project", "Samples", "Projects", "Exports", "Cover art"));
        out.add(ready("Video project", "Footage", "Audio", "Edits", "Exports"));
        out.add(ready("Study", "Notes", "Readings", "Tasks", "Exams"));
        out.add(ready("Work", "Documents", "Design", "Delivery", "Archive"));
        try {
            JSONObject saved = new JSONObject(Ui.prefs(c).getString("templates", "{}"));
            for (java.util.Iterator<String> names = saved.keys(); names.hasNext(); ) {
                String name = names.next();
                JSONArray a = saved.getJSONArray(name);
                List<String> folders = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) folders.add(a.getString(i));
                out.add(new Template(name, folders, true));
            }
        } catch (JSONException damaged) {
            // The ready ones are still offered.
        }
        return out;
    }

    /** Remembers the folders inside a folder, not its files. */
    static boolean save(Context c, String name, File folder) {
        String clean = name.trim();
        List<String> found = new ArrayList<>();
        collect(folder, "", 0, found);
        if (clean.isEmpty() || found.isEmpty()) return false;
        try {
            JSONObject saved = new JSONObject(Ui.prefs(c).getString("templates", "{}"));
            saved.put(clean, new JSONArray(found));
            Ui.prefs(c).edit().putString("templates", saved.toString()).apply();
            return true;
        } catch (JSONException damaged) {
            return false;
        }
    }

    private static void collect(File folder, String under, int depth, List<String> out) {
        File[] all = folder.listFiles();
        if (all == null || depth > 5) return;
        java.util.Arrays.sort(all);
        for (File f : all) {
            if (!f.isDirectory() || f.getName().startsWith(".") || out.size() >= 300) continue;
            out.add(under + f.getName());
            collect(f, under + f.getName() + "/", depth + 1, out);
        }
    }

    static void remove(Context c, String name) {
        try {
            JSONObject saved = new JSONObject(Ui.prefs(c).getString("templates", "{}"));
            saved.remove(name);
            Ui.prefs(c).edit().putString("templates", saved.toString()).apply();
        } catch (JSONException damaged) {
            // Nothing to take away.
        }
    }

    /** Only into a folder that does not exist yet, and never outside it. */
    static boolean create(Template t, File folder) {
        if (folder.exists() || !folder.mkdir()) return false;
        boolean ok = true;
        for (String path : t.folders) {
            if (path.startsWith("/") || ("/" + path + "/").contains("/../")) continue;
            File f = new File(folder, path);
            ok &= f.isDirectory() || f.mkdirs();
        }
        return ok;
    }
}
