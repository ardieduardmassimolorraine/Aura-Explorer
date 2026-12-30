package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Two folders set side by side: what only one has, what differs, and what is the same. */
public class CompareActivity extends Activity {
    private static final int ONLY_A = 0, ONLY_B = 1, DIFFERENT = 2, SAME = 3;
    private static final int FULL = 4000;

    /** One name; a is null when only the second folder has it, b when only the first does. */
    private static final class Entry {
        final String rel;
        final File a, b;

        Entry(String rel, File a, File b) {
            this.rel = rel;
            this.a = a;
            this.b = b;
        }

        File shown() { return a != null ? a : b; }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<List<Entry>> found = new ArrayList<>();
    private final TextView[] chips = new TextView[4];
    private AtomicBoolean stop = new AtomicBoolean();
    private volatile boolean cut;
    private File a, b;
    private int tab = ONLY_A;
    private TextView note, copy;
    private ProgressBar spinner;
    private boolean ready;

    private final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return ready ? found.get(tab).size() : 0; }
        public Object getItem(int i) { return found.get(tab).get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int position, View old, ViewGroup parent) {
            CompareActivity c = CompareActivity.this;
            Entry e = found.get(tab).get(position);
            File f = e.shown();
            boolean folder = f.isDirectory();
            LinearLayout row = Ui.row(c);
            row.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
            ImageView icon = new ImageView(c);
            Thumbs.bind(icon, f, folder, f.lastModified(), false);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)));
            LinearLayout box = Ui.column(c);
            box.setPadding(Ui.dp(c, 12), 0, 0, 0);
            TextView name = Ui.label(c, f.getName(), 14.5f, Ui.text);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            box.addView(name);
            String under = e.rel.isEmpty() ? "" : e.rel + "/  ·  ";
            if (folder) under += L.t("Folder");
            else if (tab == DIFFERENT && e.a.isFile() && e.b.isFile()) under += "A " + Ui.size(e.a.length()) + "  ·  B " + Ui.size(e.b.length());
            else under += Ui.size(f.length());
            TextView more = Ui.label(c, under, 12, Ui.subtext);
            more.setSingleLine();
            more.setEllipsize(TextUtils.TruncateAt.START);
            box.addView(more);
            row.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
            return row;
        }
    };

    private static File folder(String path) { return Remote.is(new File(path)) ? Remote.folder(path) : new File(path); }

    private static String where(File f) {
        if (Remote.is(f)) {
            Remote r = Remote.of(f);
            return Devices.name(r.device) + (r.rel.isEmpty() ? "" : "/" + r.rel);
        }
        return f.getPath().replace(Places.home().getPath(), L.t("Internal"));
    }

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        a = folder(getIntent().getStringExtra("a"));
        b = folder(getIntent().getStringExtra("b"));
        if (state != null) tab = state.getInt("tab");

        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.header(this, L.t("COMPARE"));
        bar.addView(Ui.iconButton(this, R.drawable.ic_refresh, "Refresh", v -> scan()));
        page.addView(bar);
        int side = Ui.dp(this, 16);
        for (String line : new String[]{"A   " + where(a), "B   " + where(b)}) {
            TextView t = Ui.medium(this, line, 13, Ui.text);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            t.setPadding(side, Ui.dp(this, 2), side, Ui.dp(this, 2));
            page.addView(t);
        }
        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 6));
        for (int i = 0; i < chips.length; i++) {
            final int choice = i;
            chips[i] = Ui.chip(this, "", false);
            chips[i].setOnClickListener(v -> { tab = choice; show(); });
            tabs.addView(chips[i]);
        }
        HorizontalScrollView across = new HorizontalScrollView(this);
        across.setHorizontalScrollBarEnabled(false);
        across.addView(tabs);
        page.addView(across);
        note = Ui.label(this, "", 12.5f, Ui.subtext);
        note.setPadding(side, 0, side, Ui.dp(this, 6));
        page.addView(note);
        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        spinner.setIndeterminate(true);
        page.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> options(found.get(tab).get(i)));
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        copy = Ui.medium(this, "", 15, Ui.on(Ui.accent));
        copy.setGravity(android.view.Gravity.CENTER);
        copy.setPadding(side, Ui.dp(this, 14), side, Ui.dp(this, 14));
        copy.setBackground(Ui.round(this, Ui.accent, 0, 12));
        copy.setOnClickListener(v -> copyMissing());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(side, Ui.dp(this, 8), side, Ui.dp(this, 10));
        page.addView(copy, lp);
        setContentView(page);
        scan();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    private void scan() {
        stop.set(true);
        AtomicBoolean mine = stop = new AtomicBoolean();
        ready = false;
        cut = false;
        adapter.notifyDataSetChanged();
        copy.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        note.setVisibility(View.VISIBLE);
        note.setText(L.t("Comparing…"));
        for (TextView chip : chips) chip.setVisibility(View.GONE);
        if (a.equals(b)) {
            spinner.setVisibility(View.GONE);
            note.setText(L.t("These are the same folder"));
            return;
        }
        worker.execute(() -> {
            List<List<Entry>> out = new ArrayList<>();
            for (int i = 0; i < 4; i++) out.add(new ArrayList<>());
            String error = null;
            try {
                walk("", a, b, out, mine);
            } catch (IOException e) {
                error = e.getMessage();
            }
            String message = error;
            main.post(() -> {
                if (isDestroyed() || mine.get()) return;
                spinner.setVisibility(View.GONE);
                if (message != null) {
                    note.setText(message);
                    return;
                }
                found.clear();
                found.addAll(out);
                ready = true;
                show();
            });
        });
    }

    /** What a folder holds by name, hidden things and links aside. */
    private Map<String, File> inside(File folder) throws IOException {
        File[] all = folder.listFiles();
        if (all == null) throw new IOException(L.t(Remote.is(folder) ? "The other device is not connected"
                : "Android does not allow access to this folder"));
        if (Remote.is(folder) && all.length >= FULL) cut = true;
        Map<String, File> out = new LinkedHashMap<>();
        TreeMap<String, File> sorted = new TreeMap<>(String.CASE_INSENSITIVE_ORDER.thenComparing(x -> x));
        for (File f : all)
            if (!f.getName().startsWith(".") && (Remote.is(f) || !Files.isSymbolicLink(f.toPath()))) sorted.put(f.getName(), f);
        out.putAll(sorted);
        return out;
    }

    private void walk(String rel, File one, File two, List<List<Entry>> out, AtomicBoolean stop) throws IOException {
        if (stop.get()) return;
        Map<String, File> left = inside(one), right = inside(two);
        for (Map.Entry<String, File> x : left.entrySet()) {
            if (stop.get()) return;
            File f = x.getValue(), g = right.remove(x.getKey());
            Entry e = new Entry(rel, f, g);
            if (g == null) out.get(ONLY_A).add(e);
            else if (f.isDirectory() && g.isDirectory()) walk(Remote.join(rel, x.getKey()), f, g, out, stop);
            else out.get(f.isDirectory() || g.isDirectory() || !alike(f, g, stop) ? DIFFERENT : SAME).add(e);
        }
        for (File g : right.values()) out.get(ONLY_B).add(new Entry(rel, null, g));
    }

    /** The same size and time is taken as the same; otherwise the contents decide. */
    private static boolean alike(File f, File g, AtomicBoolean stop) {
        if (f.length() != g.length()) return false;
        if (Math.abs(f.lastModified() - g.lastModified()) < 2000) return true;
        String one = Duplicates.stretches(f, stop);
        return one != null && one.equals(Duplicates.stretches(g, stop));
    }

    private void show() {
        if (!ready) return;
        String[] titles = {L.f("Only in %s (%s)", "A", found.get(ONLY_A).size()), L.f("Only in %s (%s)", "B", found.get(ONLY_B).size()),
                L.f("Different (%s)", found.get(DIFFERENT).size()), L.f("Same (%s)", found.get(SAME).size())};
        for (int i = 0; i < chips.length; i++) {
            boolean on = i == tab;
            chips[i].setVisibility(View.VISIBLE);
            chips[i].setText(titles[i]);
            chips[i].setTextColor(on ? Ui.accent : Ui.subtext);
            chips[i].setBackground(Ui.round(this, on ? Ui.alpha(Ui.accent, 0x22) : 0, on ? Ui.alpha(Ui.accent, 0x88) : Ui.line, 8));
        }
        String empty = found.get(tab).isEmpty() ? L.t("Nothing here") : "";
        if (cut) empty = L.t("Very large folders were cut short; some results may be missing");
        note.setText(empty);
        note.setVisibility(empty.isEmpty() ? View.GONE : View.VISIBLE);
        int n = found.get(tab).size();
        boolean missing = (tab == ONLY_A || tab == ONLY_B) && n > 0;
        copy.setVisibility(missing ? View.VISIBLE : View.GONE);
        if (missing) copy.setText(L.f("Copy %s item(s) to %s", n, tab == ONLY_A ? "B" : "A"));
        adapter.notifyDataSetChanged();
    }

    private void options(Entry e) {
        Sheet s = new Sheet(this, e.shown().getName());
        if (e.a != null) s.item(R.drawable.ic_folder, "A  ·  " + L.t("Show in panel"), () -> Opener.goTo(this, "reveal", e.a));
        if (e.b != null) s.item(R.drawable.ic_folder, "B  ·  " + L.t("Show in panel"), () -> Opener.goTo(this, "reveal", e.b));
        s.show();
    }

    private static File below(File root, String rel) {
        if (rel.isEmpty()) return root;
        if (!Remote.is(root)) return new File(root, rel);
        Remote at = Remote.of(root);
        for (String part : rel.split("/")) at = at.child(part, true);
        return at;
    }

    /** Puts what one side lacks where it belongs, folder by folder. Nothing is overwritten. */
    private void copyMissing() {
        if (!ready || (tab != ONLY_A && tab != ONLY_B)) return;
        File to = tab == ONLY_A ? b : a;
        Map<File, List<File>> moves = new LinkedHashMap<>();
        for (Entry e : found.get(tab)) moves.computeIfAbsent(below(to, e.rel), k -> new ArrayList<>()).add(e.shown());
        File cache = getCacheDir();
        ready = false;
        adapter.notifyDataSetChanged();
        copy.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        Tasks.Task t = Tasks.add(this, L.f("Copy %s item(s) to %s", found.get(tab).size(), where(to)), where(to), (cancel, p) -> {
            for (Map.Entry<File, List<File>> m : moves.entrySet()) {
                boolean far = Remote.is(m.getKey());
                for (File f : m.getValue()) far |= Remote.is(f);
                if (far) RemoteOps.transfer(cache, m.getValue(), m.getKey(), false, FileOps.KEEP_BOTH, cancel, p, new ArrayList<>());
                else for (File f : m.getValue()) FileOps.transfer(f, m.getKey(), false, FileOps.KEEP_BOTH, cancel, p);
            }
        });
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (isDestroyed()) return;
                if (t.finished()) scan();
                else {
                    note.setVisibility(View.VISIBLE);
                    note.setText(t.file);
                    main.postDelayed(this, 300);
                }
            }
        }, 300);
    }

    @Override protected void onDestroy() {
        stop.set(true);
        worker.shutdown();
        super.onDestroy();
    }
}
