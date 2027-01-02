package com.atlascompany.aura;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

/**
 * Settings and personal touches in one small file. Passwords, paired devices and the Vault are
 * never part of it, since the file sits where other apps can read it.
 */
final class Backup {
    private static final java.util.Set<String> KEPT = new HashSet<>(Arrays.asList(
            "look", "lang", "zoom", "columns", "panels", "start", "drop", "ask_transfer", "hidden", "folder_sizes",
            "thumbs", "builtin", "anim", "pins", "places", "workspaces", "rules", "templates", "wrap", "note_size",
            "text_size", "sort", "tags"));

    private static boolean kept(String key) { return KEPT.contains(key) || key.startsWith("sort:"); }

    static File folder() { return new File(Places.home(), "Download/Aura backups"); }

    /** Writes today's file; an earlier one of the same minute is not replaced. */
    static File save(Context c) throws IOException {
        JSONObject all = new JSONObject();
        try {
            JSONObject values = new JSONObject();
            for (Map.Entry<String, ?> e : Ui.prefs(c).getAll().entrySet()) {
                if (!kept(e.getKey())) continue;
                Object v = e.getValue();
                String type = v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Float ? "f"
                        : v instanceof Long ? "l" : v instanceof String ? "s" : null;
                if (type != null) values.put(e.getKey(), new JSONArray().put(type).put(v));
            }
            all.put("aura", 1).put("settings", values);
        } catch (JSONException e) {
            throw new IOException("Could not make the backup", e);
        }
        File folder = folder();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not make the backup");
        File out = FileOps.unique(new File(folder, "Aura settings " + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(new Date()) + ".json"));
        try (FileOutputStream stream = new FileOutputStream(out)) {
            stream.write(all.toString().getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        }
        return out;
    }

    /** Applies a saved file over the current settings; returns how many values it brought. */
    static int restore(Context c, String text) throws IOException {
        try {
            JSONObject all = new JSONObject(text);
            if (all.getInt("aura") != 1) throw new IOException("This is not an Aura backup");
            JSONObject values = all.getJSONObject("settings");
            SharedPreferences.Editor edit = Ui.prefs(c).edit();
            int n = 0;
            for (java.util.Iterator<String> keys = values.keys(); keys.hasNext(); ) {
                String key = keys.next();
                if (!kept(key)) continue;
                JSONArray v = values.getJSONArray(key);
                String type = v.getString(0);
                if (type.equals("b")) edit.putBoolean(key, v.getBoolean(1));
                else if (type.equals("i")) edit.putInt(key, v.getInt(1));
                else if (type.equals("f")) edit.putFloat(key, (float) v.getDouble(1));
                else if (type.equals("l")) edit.putLong(key, v.getLong(1));
                else edit.putString(key, key.equals("rules") ? asleep(v.getString(1)) : v.getString(1));
                n++;
            }
            edit.apply();
            Automations.schedule(c);
            return n;
        } catch (JSONException damaged) {
            throw new IOException("This is not an Aura backup", damaged);
        }
    }

    /** Rules come back switched off: nothing may start moving files just because a file was opened. */
    private static String asleep(String rules) throws JSONException {
        JSONArray all = new JSONArray(rules);
        for (int i = 0; i < all.length(); i++) all.getJSONObject(i).put("auto", false);
        return all.toString();
    }
}
