package com.atlascompany.aura;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Rules such as "screenshots older than a month go to the Trash", run by hand or by themselves. */
final class Automations {
    static final int MOVE = 0, COPY = 1, TRASH = 2, SORT = 3, BACKUP = 4;
    static final String[] ACTIONS = {"Move to a folder", "Copy to a folder", "Move to Trash", "Sort into folders by type", "Back up as ZIP"};
    /** 0 is any kind; the rest are the Ui kinds in the order of TYPE_NAMES. */
    static final int[] TYPES = {0, Ui.IMAGE, Ui.VIDEO, Ui.AUDIO, Ui.DOC, Ui.ARCHIVE, Ui.APK};
    static final String[] TYPE_NAMES = {"All", "Images", "Videos", "Audio", "Documents", "Archives", "Apps"};

    static final class Rule {
        long id;
        String name = "", folder = "", target = "", contains = "";
        int type, days, action;
        boolean auto;
        /** For a backup: how many days between copies, and when the last one was made. */
        int every = 30;
        long last;
    }

    static synchronized List<Rule> list(Context c) {
        List<Rule> out = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(Ui.prefs(c).getString("rules", "[]"));
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                Rule r = new Rule();
                r.id = o.getLong("id");
                r.name = o.getString("name");
                r.folder = o.getString("folder");
                r.target = o.optString("target");
                r.contains = o.optString("contains");
                r.type = o.optInt("type");
                r.days = o.optInt("days");
                r.action = o.optInt("action");
                r.auto = o.optBoolean("auto");
                r.every = o.optInt("every", 30);
                r.last = o.optLong("last");
                out.add(r);
            }
        } catch (JSONException damaged) {
            // What could be read is kept.
        }
        return out;
    }

    private static void store(Context c, List<Rule> rules) {
        JSONArray all = new JSONArray();
        try {
            for (Rule r : rules)
                all.put(new JSONObject().put("id", r.id).put("name", r.name).put("folder", r.folder).put("target", r.target)
                        .put("contains", r.contains).put("type", r.type).put("days", r.days).put("action", r.action)
                        .put("auto", r.auto).put("every", r.every).put("last", r.last));
        } catch (JSONException impossible) {
            return;
        }
        Ui.prefs(c).edit().putString("rules", all.toString()).apply();
        schedule(c);
    }

    static synchronized void save(Context c, Rule rule) {
        List<Rule> all = list(c);
        if (rule.id == 0) rule.id = System.currentTimeMillis();
        int at = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id == rule.id) at = i;
        if (at < 0) all.add(rule);
        else all.set(at, rule);
        store(c, all);
    }

    static synchronized void remove(Context c, long id) {
        List<Rule> all = list(c);
        all.removeIf(r -> r.id == id);
        store(c, all);
    }

    /** Why the rule cannot run, or null when it can. */
    static String problem(Rule r) {
        File folder = new File(r.folder);
        if (r.folder.isEmpty() || !folder.isDirectory()) return "Choose the folder to watch";
        if (protectedPlace(folder)) return "That folder cannot be automated";
        if (r.action == MOVE || r.action == COPY || r.action == BACKUP) {
            if (r.target.isEmpty()) return "Choose where the files go";
            File target = new File(r.target);
            if (target.equals(folder)) return "The two folders are the same";
            if (protectedPlace(target)) return "That folder cannot be automated";
            if (r.action == BACKUP && (target.getPath() + "/").startsWith(folder.getPath() + "/"))
                return "Keep the backups outside the folder";
        }
        if (r.action == BACKUP) return null;
        // A rule that takes everything from the top of the storage is never what was meant.
        if (folder.equals(Places.home()) && r.action != COPY && r.type == 0 && r.contains.isEmpty())
            return "For the whole storage, choose a type or a name";
        return null;
    }

    private static boolean protectedPlace(File f) {
        String path = f.getPath() + "/";
        String home = Places.home().getPath();
        return Remote.is(f) || path.startsWith(Vault.dir().getPath() + "/") || path.startsWith(Places.trash().getPath() + "/")
                || path.startsWith(home + "/Android/");
    }

    /** The files the rule would act on now. Folders, hidden files and unfinished downloads are left alone. */
    static List<File> matches(Rule r) {
        List<File> out = new ArrayList<>();
        // A backup takes the whole folder as one thing.
        if (r.action == BACKUP) {
            if (new File(r.folder).isDirectory()) out.add(new File(r.folder));
            return out;
        }
        File[] all = new File(r.folder).listFiles();
        if (all == null) return out;
        long now = System.currentTimeMillis();
        String wanted = r.contains.trim().toLowerCase();
        for (File f : all) {
            String name = f.getName().toLowerCase();
            if (!f.isFile() || name.startsWith(".") || name.endsWith(".part") || name.endsWith(".crdownload")
                    || name.endsWith(".tmp") || name.endsWith(".partial")) continue;
            if (r.type != 0 && Ui.kind(f) != r.type) continue;
            if (!wanted.isEmpty() && !name.contains(wanted)) continue;
            if (r.days > 0 && now - f.lastModified() < r.days * 86_400_000L) continue;
            if (r.action == SORT && sortFolder(f) == null) continue;
            // Already copied by an earlier run.
            if (r.action == COPY) {
                File there = new File(r.target, f.getName());
                if (there.length() == f.length() && there.lastModified() / 1000 == f.lastModified() / 1000) continue;
            }
            out.add(f);
        }
        return out;
    }

    static String sortFolder(File f) {
        int kind = Ui.kind(f);
        for (int i = 1; i < TYPES.length; i++) if (TYPES[i] == kind) return TYPE_NAMES[i];
        return null;
    }

    /** Does what the rule says and returns how many files it acted on. Nothing is ever overwritten or erased. */
    static int run(Context c, Rule r, AtomicBoolean cancel) throws IOException {
        String wrong = problem(r);
        if (wrong != null) throw new IOException(wrong);
        if (r.action == BACKUP) {
            CloudAccounts.sendBackups(c, backup(c, r, cancel));
            return 1;
        }
        int done = 0;
        List<String> touched = new ArrayList<>();
        try {
            for (File f : matches(r)) {
                FileOps.check(cancel);
                File to = r.action == TRASH ? Places.trash()
                        : r.action == SORT ? new File(r.folder, sortFolder(f)) : new File(r.target);
                if (!to.isDirectory() && !to.mkdirs()) throw new IOException("Cannot create folder " + to.getName());
                File arrived = FileOps.transfer(f, to, r.action != COPY, FileOps.KEEP_BOTH, cancel, NOTHING);
                if (arrived == null) continue;
                done++;
                touched.add(f.getPath());
                touched.add(arrived.getPath());
            }
        } finally {
            if (!touched.isEmpty()) {
                MediaScannerConnection.scanFile(c, touched.toArray(new String[0]), null, null);
                History.add(c, L.f("Automation %s", r.name), L.f("Files: %d", done), "");
            }
        }
        return done;
    }

    /** One dated ZIP of the folder. It is read back before it counts, and older ones are never removed. */
    static File backup(Context c, Rule r, AtomicBoolean cancel) throws IOException {
        File source = new File(r.folder), target = new File(r.target);
        if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Cannot create folder " + target.getName());
        File out = FileOps.unique(new File(target, source.getName() + " "
                + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".zip"));
        File part = new File(target, "." + out.getName() + ".part");
        try {
            Archives.zip(java.util.Collections.singletonList(source), part, null, cancel, NOTHING);
            // Every byte is read once more, which also checks it against the sums inside the ZIP.
            byte[] buf = new byte[1 << 16];
            try (java.util.zip.ZipFile made = new java.util.zip.ZipFile(part)) {
                for (java.util.Enumeration<? extends java.util.zip.ZipEntry> all = made.entries(); all.hasMoreElements(); ) {
                    java.util.zip.ZipEntry entry = all.nextElement();
                    java.util.zip.CRC32 sum = new java.util.zip.CRC32();
                    try (java.io.InputStream in = made.getInputStream(entry)) {
                        for (int n; (n = in.read(buf)) > 0; ) sum.update(buf, 0, n);
                    }
                    if (!entry.isDirectory() && entry.getCrc() >= 0 && sum.getValue() != entry.getCrc())
                        throw new IOException("The backup did not read back well");
                    FileOps.check(cancel);
                }
            }
            if (!part.renameTo(out)) throw new IOException("Could not make the backup");
        } finally {
            part.delete();
        }
        r.last = System.currentTimeMillis();
        remember(c, r);
        MediaScannerConnection.scanFile(c, new String[]{out.getPath()}, null, null);
        History.add(c, L.f("Automation %s", r.name), out.getName(), "");
        return out;
    }

    private static synchronized void remember(Context c, Rule done) {
        List<Rule> all = list(c);
        for (Rule r : all) if (r.id == done.id) {
            r.last = done.last;
            store(c, all);
            return;
        }
    }

    private static final FileOps.Progress NOTHING = n -> { };

    /** Every rule switched to run by itself. */
    static synchronized void runAutomatic(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) return;
        CloudAccounts.sendBackups(c, null);
        for (Rule r : list(c)) {
            if (!r.auto) continue;
            // A few minutes of slack, so "every day" does not slip later and later.
            if (r.action == BACKUP && System.currentTimeMillis() - r.last < r.every * 86_400_000L - 600_000L) continue;
            try {
                run(c, r, new AtomicBoolean());
            } catch (IOException e) {
                History.add(c, L.f("Automation %s", r.name), "", L.t(String.valueOf(e.getMessage())));
            }
        }
    }

    /** Android wakes the app about every quarter hour while there is something to do. */
    static void schedule(Context c) {
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        boolean wanted = false;
        for (Rule r : list(c)) wanted |= r.auto;
        if (!wanted) jobs.cancel(1);
        else if (jobs.getPendingJob(1) == null)
            jobs.schedule(new JobInfo.Builder(1, new ComponentName(c, AutoJob.class)).setPeriodic(15 * 60 * 1000).build());
    }
}
