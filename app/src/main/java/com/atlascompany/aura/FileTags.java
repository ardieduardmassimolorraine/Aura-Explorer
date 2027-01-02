package com.atlascompany.aura;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Labels the person puts on files and folders. They follow renames and moves made in Aura. */
final class FileTags {
    private static Context app;
    private static TreeMap<String, List<String>> all;
    private static String read;

    static synchronized void start(Context c) { app = c.getApplicationContext(); }

    /** Read again whenever the stored text is another one, such as after restoring a backup. */
    private static TreeMap<String, List<String>> all() {
        String stored = app == null ? "{}" : Ui.prefs(app).getString("tags", "{}");
        if (all != null && stored.equals(read)) return all;
        read = stored;
        all = new TreeMap<>();
        try {
            JSONObject o = new JSONObject(stored);
            for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) {
                String path = i.next();
                JSONArray names = o.getJSONArray(path);
                List<String> tags = new ArrayList<>();
                for (int n = 0; n < names.length(); n++) tags.add(names.getString(n));
                all.put(path, tags);
            }
        } catch (JSONException broken) {
            all.clear();
        }
        return all;
    }

    private static void store() {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, List<String>> e : all.entrySet()) o.put(e.getKey(), new JSONArray(e.getValue()));
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        read = o.toString();
        Ui.prefs(app).edit().putString("tags", read).apply();
    }

    static synchronized List<String> of(File f) {
        List<String> tags = all().get(f.getPath());
        return tags == null ? Collections.<String>emptyList() : new ArrayList<>(tags);
    }

    static synchronized void set(Context c, File f, List<String> tags) {
        start(c);
        all();
        if (tags.isEmpty()) all.remove(f.getPath());
        else all.put(f.getPath(), new ArrayList<>(tags));
        store();
    }

    /** Every tag in use, with how many things carry it. */
    static synchronized TreeMap<String, Integer> counts() {
        TreeMap<String, Integer> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, List<String>> e : all().entrySet()) {
            if (!new File(e.getKey()).exists()) continue;
            for (String tag : e.getValue()) out.put(tag, out.containsKey(tag) ? out.get(tag) + 1 : 1);
        }
        return out;
    }

    static synchronized List<File> with(String tag) {
        List<File> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : all().entrySet())
            if (e.getValue().contains(tag) && new File(e.getKey()).exists()) out.add(new File(e.getKey()));
        return out;
    }

    /** A file or a whole folder changed its place; its tags and those inside go along. */
    static synchronized void moved(File from, File to) {
        all();
        String old = from.getPath(), inside = old + "/";
        TreeMap<String, List<String>> carried = new TreeMap<>();
        for (java.util.Iterator<Map.Entry<String, List<String>>> i = all.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<String, List<String>> e = i.next();
            if (!e.getKey().equals(old) && !e.getKey().startsWith(inside)) continue;
            carried.put(to.getPath() + e.getKey().substring(old.length()), e.getValue());
            i.remove();
        }
        if (carried.isEmpty()) return;
        all.putAll(carried);
        store();
    }
}
