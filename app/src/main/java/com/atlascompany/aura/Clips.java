package com.atlascompany.aura;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Text shared between paired devices. Android lets an app read the clipboard only while it is on screen,
 * so text is sent by the side that has it; the other receives it even in the background.
 */
final class Clips {
    static final int LONGEST = 100_000;
    private static final int KEPT = 40;

    static final class Clip {
        final long when;
        final String from, text;

        Clip(long when, String from, String text) { this.when = when; this.from = from; this.text = text; }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Called on the main thread when the list changes. */
    static Runnable watcher;

    static synchronized List<Clip> list(Context c) {
        List<Clip> out = new ArrayList<>();
        for (String line : Ui.prefs(c).getString("clips", "").split("\n")) {
            String[] p = line.split(" ");
            if (p.length != 3) continue;
            out.add(new Clip(Long.parseLong(p[0]), decode(p[1]), decode(p[2])));
        }
        return out;
    }

    private static String decode(String s) { return new String(Base64.decode(s, Base64.NO_WRAP), StandardCharsets.UTF_8); }

    private static String encode(String s) { return Base64.encodeToString(s.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP); }

    private static void save(Context c, List<Clip> clips) {
        StringBuilder all = new StringBuilder();
        for (Clip x : clips) all.append(x.when).append(' ').append(encode(x.from)).append(' ').append(encode(x.text)).append('\n');
        Ui.prefs(c).edit().putString("clips", all.toString()).apply();
        MAIN.post(() -> { if (watcher != null) watcher.run(); });
    }

    /** Newest first, each text once. */
    static synchronized void add(Context c, String from, String text) {
        if (text.isEmpty()) return;
        List<Clip> all = list(c);
        all.removeIf(x -> x.text.equals(text));
        all.add(0, new Clip(System.currentTimeMillis(), from.isEmpty() ? "?" : from, text));
        while (all.size() > KEPT) all.remove(all.size() - 1);
        save(c, all);
    }

    static synchronized void remove(Context c, String text) {
        List<Clip> all = list(c);
        all.removeIf(x -> x.text.equals(text));
        save(c, all);
    }

    static synchronized void clear(Context c) { save(c, new ArrayList<>()); }

    static void copy(Context c, String text) {
        ((ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Aura", text));
    }

    /** Text arrived from the other device: it is ready to paste at once. */
    static void receive(Context c, String from, String text) {
        add(c, from, text);
        MAIN.post(() -> {
            try {
                copy(c, text);
                Toast.makeText(c, L.f("Text from %s is ready to paste", from), Toast.LENGTH_SHORT).show();
            } catch (RuntimeException refused) {
                // It stays in the list.
            }
        });
    }

    /** Whatever is on this phone's clipboard now, or "". Only answers while the app is on screen. */
    static String current(Context c) {
        ClipData data = ((ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        if (data == null || data.getItemCount() == 0) return "";
        CharSequence text = data.getItemAt(0).coerceToText(c);
        return text == null ? "" : text.toString();
    }

    static void send(Context context, String device, String text) {
        Context c = context.getApplicationContext();
        String cut = text.length() > LONGEST ? text.substring(0, LONGEST) : text;
        new Thread(() -> {
            String said;
            try {
                Devices.requester(device).clip(android.os.Build.MODEL, cut);
                said = L.f("Sent to %s", Devices.name(device));
            } catch (Exception e) {
                said = L.f("Could not send to %s", Devices.name(device));
            }
            String words = said;
            MAIN.post(() -> Toast.makeText(c, words, Toast.LENGTH_SHORT).show());
        }).start();
        add(c, L.t("This phone"), cut);
    }
}
