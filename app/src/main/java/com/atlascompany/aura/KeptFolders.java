package com.atlascompany.aura;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Handler;
import android.os.Looper;

import com.atlascompany.aura.link.FileServer;
import com.atlascompany.aura.link.FolderSync;
import com.atlascompany.aura.link.LinkCode;
import com.atlascompany.aura.link.PhoneBrowser;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Folders of the computer that also live on this phone. They open with the computer off; while it is
 * connected both sides are compared every few seconds.
 */
final class KeptFolders {
    static final class Folder {
        String pc, computer, remote, local;

        String id() { return Integer.toHexString((pc + "/" + remote).toLowerCase(java.util.Locale.ROOT).hashCode()); }
    }

    private static final long EVERY = 15_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object PAUSE = new Object();
    private static final Map<String, String> STATUS = new ConcurrentHashMap<>();
    /** Called on the main thread when a status changes. */
    static Runnable watcher;

    private static Thread worker;
    private static volatile boolean now;
    private static volatile AtomicBoolean current = new AtomicBoolean();
    private static volatile String running = "";

    static synchronized List<Folder> list(Context c) {
        List<Folder> out = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(Ui.prefs(c).getString("kept", "[]"));
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                Folder f = new Folder();
                f.pc = o.getString("pc");
                f.computer = o.getString("computer");
                f.remote = o.getString("remote");
                f.local = o.getString("local");
                out.add(f);
            }
        } catch (JSONException broken) {
            // Nothing kept; the copies themselves are untouched.
        }
        return out;
    }

    private static synchronized void store(Context c, List<Folder> all) {
        JSONArray out = new JSONArray();
        try {
            for (Folder f : all)
                out.put(new JSONObject().put("pc", f.pc).put("computer", f.computer).put("remote", f.remote).put("local", f.local));
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        Ui.prefs(c).edit().putString("kept", out.toString()).apply();
    }

    /** Which computer a code belongs to, without keeping its key anywhere else. */
    private static String pc(LinkCode code) { return code == null ? "" : Integer.toHexString(java.util.Arrays.hashCode(code.key)); }

    private static boolean within(String a, String b) {
        return (a + "/").toLowerCase(java.util.Locale.ROOT).startsWith((b + "/").toLowerCase(java.util.Locale.ROOT));
    }

    /** Starts keeping a folder of the connected computer. Returns what is wrong, or null. */
    static synchronized String add(Context c, String remote) {
        LinkCode code = LinkSession.paired(c);
        if (code == null || remote.isEmpty()) return "Choose a folder";
        List<Folder> all = list(c);
        for (Folder f : all)
            if (f.pc.equals(pc(code)) && (within(remote, f.remote) || within(f.remote, remote)))
                return "That folder is already kept";
        Folder f = new Folder();
        f.pc = pc(code);
        f.computer = LinkSession.computer;
        f.remote = remote;
        File room = new File(Places.home(), "Aura Sync/" + f.computer.replaceAll("[^\\p{L}\\p{N} ._-]", "_"));
        f.local = FileServer.unused(room, remote.substring(remote.lastIndexOf('/') + 1)).getPath();
        all.add(f);
        store(c, all);
        new File(c.getFilesDir(), "kept-" + f.id()).delete();
        wake(c);
        return null;
    }

    /** Stops comparing; the copies stay on the phone. */
    static synchronized void remove(Context c, Folder gone) {
        List<Folder> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id().equals(gone.id())) all.remove(i);
        store(c, all);
        if (running.equals(gone.id())) current.set(true);
        STATUS.remove(gone.id());
        tell();
    }

    static String status(Folder f) {
        String s = STATUS.get(f.id());
        if (s != null && LinkSession.state == LinkSession.CONNECTED) return s;
        return L.t("On this phone. It updates when the computer is connected.");
    }

    /** Compares now, starting the work if it is not running. */
    static synchronized void wake(Context context) {
        Context c = context.getApplicationContext();
        now = true;
        synchronized (PAUSE) { PAUSE.notifyAll(); }
        if (worker != null || list(c).isEmpty()) return;
        worker = new Thread(() -> work(c));
        worker.setDaemon(true);
        worker.start();
    }

    private static void work(Context c) {
        PhoneBrowser line = null;
        while (true) {
            synchronized (KeptFolders.class) {
                if (LinkSession.state != LinkSession.CONNECTED || list(c).isEmpty()) {
                    worker = null;
                    break;
                }
            }
            now = false;
            String here = pc(LinkSession.paired(c));
            for (Folder f : list(c)) {
                if (!f.pc.equals(here)) continue;
                try {
                    if (line == null || !line.connected()) line = LinkSession.another();
                    one(c, line, f);
                } catch (Exception e) {
                    STATUS.put(f.id(), L.t("Could not update:") + " " + e.getMessage());
                    tell();
                }
            }
            synchronized (PAUSE) {
                try {
                    if (!now) PAUSE.wait(EVERY);
                } catch (InterruptedException stop) {
                    synchronized (KeptFolders.class) { worker = null; }
                    break;
                }
            }
        }
        if (line != null) line.close();
        tell();
    }

    private static void one(Context c, PhoneBrowser line, Folder f) throws IOException {
        current = new AtomicBoolean();
        running = f.id();
        if (!STATUS.containsKey(f.id())) {
            STATUS.put(f.id(), L.t("Copying…"));
            tell();
        }
        File home = Places.home();
        File trash = new File(home, ".AuraTrash");
        List<String> changed = new ArrayList<>();
        try {
            // Comparing fingerprints of long files takes the other side a while.
            line.patience(120_000);
            FolderSync.Result r = new FolderSync(line, f.remote, new File(f.local), new File(c.getFilesDir(), "kept-" + f.id()),
                    old -> {
                        if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create the Trash");
                        if (!old.renameTo(FileServer.unused(trash, old.getName()))) throw new IOException("Could not keep the old file");
                    }, file -> changed.add(file.getPath()), current).run();
            String time = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(new java.util.Date());
            STATUS.put(f.id(), r.problems.isEmpty() ? L.f("Up to date at %s", time)
                    : L.f("Up to date at %s, except %d:", time, r.problems.size()) + " " + r.problems.get(0));
            if (r.fetched + r.sent > 0)
                History.add(c, L.f("Kept folder %s", new File(f.local).getName()),
                        L.f("Received %d, sent %d", r.fetched, r.sent), "");
        } finally {
            running = "";
            if (!changed.isEmpty()) MediaScannerConnection.scanFile(c, changed.toArray(new String[0]), null, null);
            tell();
        }
    }

    private static void tell() { MAIN.post(() -> { if (watcher != null) watcher.run(); }); }
}
