package com.atlascompany.aura;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Shows what is taking up space, largest first. */
public class AnalyzerActivity extends Activity {
    private static final class Entry {
        final File file; final long size;
        Entry(File f, long s) { file = f; size = s; }
    }

    private final Map<String, Long> sizes = new ConcurrentHashMap<>();
    private final PriorityQueue<Entry> biggest = new PriorityQueue<>((a, b) -> Long.compare(a.size, b.size));
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService scanners = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stop = new AtomicBoolean();
    private final AtomicInteger seen = new AtomicInteger();
    private final AtomicLong found = new AtomicLong();
    private final List<Entry> rows = new ArrayList<>();
    private File root, dir;
    private boolean showingFiles, ready;
    private long total;
    private TextView header, toggle;
    private ProgressBar spinner;

    private final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int position, View old, ViewGroup parent) {
            AnalyzerActivity a = AnalyzerActivity.this;
            Entry e = rows.get(position);
            boolean folder = e.file.isDirectory();
            LinearLayout row = Ui.row(a);
            row.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), 0, Ui.dp(a, 8));
            ImageView icon = new ImageView(a);
            Thumbs.bind(icon, e.file, folder, e.file.lastModified(), false);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)));
            LinearLayout box = Ui.column(a);
            box.setPadding(Ui.dp(a, 12), 0, 0, 0);
            LinearLayout line = Ui.row(a);
            TextView name = Ui.label(a, e.file.getName() + (folder ? "  ›" : ""), 14, Ui.text);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            int percent = total == 0 ? 0 : (int) (e.size * 100 / total);
            line.addView(Ui.label(a, Ui.size(e.size) + "  " + percent + "%", 12, Ui.subtext));
            box.addView(line);
            ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(ColorStateList.valueOf(Ui.colorFor(e.file, folder)));
            bar.setMax(1000);
            bar.setProgress(total == 0 ? 0 : (int) (e.size * 1000 / total));
            box.addView(bar);
            row.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
            ImageView more = Ui.iconButton(a, R.drawable.ic_more, "More", v -> options(e));
            more.setFocusable(false);
            row.addView(more);
            return row;
        }
    };

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        root = dir = new File(getIntent().getStringExtra("path"));

        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.header(this, L.t("STORAGE"));
        bar.addView(Ui.iconButton(this, R.drawable.ic_folder, "Open in panel", v ->
                Opener.goTo(this, "goto", showingFiles ? root : dir)));
        page.addView(bar);
        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        toggle = Ui.chip(this, L.t("Largest files"), false);
        toggle.setOnClickListener(v -> { if (ready) { showingFiles = !showingFiles; show(); } });
        tabs.addView(toggle);
        page.addView(tabs);
        header = Ui.label(this, "", 12, Ui.subtext);
        header.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        page.addView(header);
        page.addView(Ui.divider(this));
        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        spinner.setIndeterminate(true);
        page.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((a, v, i, id) -> {
            if (!ready) return;
            Entry e = rows.get(i);
            if (e.file.isDirectory()) { dir = e.file; show(); }
            else if (Ui.isArchive(e.file)) Opener.goTo(this, "extract", e.file);
            else Opener.open(this, e.file);
        });
        list.setOnItemLongClickListener((a, v, i, id) -> { options(rows.get(i)); return true; });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(Ui.footer(this));
        setContentView(page);
        scan();
    }

    private void options(Entry e) {
        if (!ready) return;
        boolean folder = e.file.isDirectory();
        Sheet s = new Sheet(this, e.file.getName());
        s.message(e.file.getPath().replace(Places.home().getPath(), L.t("Internal")) + "\n" + Ui.size(e.size));
        s.item(R.drawable.ic_folder, L.t(folder ? "Open in panel" : "Show in folder"),
                () -> Opener.goTo(this, folder ? "goto" : "reveal", e.file));
        if (!folder) s.item(R.drawable.ic_file, L.t("Open"), () -> Opener.open(this, e.file));
        if (e.file.getPath().startsWith(Places.home().getPath() + "/") && !e.file.getPath().startsWith(Places.trash().getPath()))
            s.item(R.drawable.ic_delete, L.t("To Trash"), () -> remove(e, false));
        s.item(R.drawable.ic_close, L.t("Delete forever"), () -> new Sheet(this, L.t("Delete forever?"))
                .message(e.file.getName() + "\n" + Ui.size(e.size) + ". " + L.t("This cannot be undone."))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Delete"), true, () -> remove(e, true))
                .show());
        s.show();
    }

    /** Deletes and then corrects the totals in place, without scanning everything again. */
    private void remove(Entry e, boolean forever) {
        ready = false;
        spinner.setVisibility(View.VISIBLE);
        worker.execute(() -> {
            String error = null;
            try {
                if (forever) FileOps.delete(e.file, stop, n -> { });
                else {
                    File trash = Places.trash();
                    trash.mkdirs();
                    FileOps.transfer(e.file, trash, true, FileOps.KEEP_BOTH, stop, n -> { });
                }
            } catch (Exception x) {
                error = x.getMessage();
            }
            String message = error;
            main.post(() -> {
                if (isDestroyed()) return;
                if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                if (message != null) { scan(); return; }
                for (File f = e.file.getParentFile(); f != null; f = f.getParentFile()) {
                    Long s = sizes.get(f.getPath());
                    if (s != null) sizes.put(f.getPath(), Math.max(0, s - e.size));
                }
                String prefix = e.file.getPath() + "/";
                biggest.removeIf(x -> x.file.equals(e.file) || x.file.getPath().startsWith(prefix));
                Panel.FOLDER_SIZES.clear();
                ready = true;
                spinner.setVisibility(View.GONE);
                show();
            });
        });
    }

    private void scan() {
        ready = false;
        spinner.setVisibility(View.VISIBLE);
        rows.clear();
        adapter.notifyDataSetChanged();
        seen.set(0);
        found.set(0);
        Runnable progress = new Runnable() {
            @Override public void run() {
                if (ready || isDestroyed()) return;
                header.setText(L.f("Scanning… %s files, %s", seen.get(), Ui.size(found.get())));
                main.postDelayed(this, 150);
            }
        };
        main.post(progress);
        worker.execute(() -> {
            sizes.clear();
            synchronized (biggest) { biggest.clear(); }
            // Top level folders are measured side by side, which is much faster on phone storage.
            File[] top = root.listFiles();
            List<java.util.concurrent.Future<Long>> parts = new ArrayList<>();
            if (top != null) for (File f : top) parts.add(scanners.submit(() -> walk(f)));
            long sum = 0;
            for (java.util.concurrent.Future<Long> part : parts) {
                try { sum += part.get(); } catch (Exception ignored) { }
            }
            sizes.put(root.getPath(), sum);
            main.post(() -> {
                if (isDestroyed()) return;
                ready = true;
                main.removeCallbacks(progress);
                spinner.setVisibility(View.GONE);
                show();
            });
        });
    }

    private long walk(File f) {
        if (stop.get() || Files.isSymbolicLink(f.toPath())) return 0;
        long sum = 0;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) sum += walk(c);
            sizes.put(f.getPath(), sum);
        } else {
            sum = f.length();
            seen.incrementAndGet();
            found.addAndGet(sum);
            synchronized (biggest) {
                biggest.add(new Entry(f, sum));
                if (biggest.size() > 100) biggest.poll();
            }
        }
        return sum;
    }

    private void show() {
        rows.clear();
        total = sizes.getOrDefault(showingFiles ? root.getPath() : dir.getPath(), 0L);
        if (showingFiles) {
            rows.addAll(biggest);
        } else {
            File[] children = dir.listFiles();
            if (children != null) for (File c : children)
                rows.add(new Entry(c, c.isDirectory() ? sizes.getOrDefault(c.getPath(), 0L) : c.length()));
        }
        Collections.sort(rows, (a, b) -> Long.compare(b.size, a.size));
        toggle.setText(L.t(showingFiles ? "By folder" : "Largest files"));
        File shown = showingFiles ? root : dir;
        header.setText(shown.getPath().replace(Places.home().getPath(), L.t("Internal")) + "  ·  " + L.f("%s used", Ui.size(total))
                + "  ·  " + L.f("%s free", Ui.size(root.getFreeSpace())) + "\n" + L.t("Tap to enter. Hold for options."));
        adapter.notifyDataSetChanged();
    }

    @Override public void onBackPressed() {
        if (showingFiles) { showingFiles = false; show(); }
        else if (ready && !dir.equals(root)) { dir = dir.getParentFile(); show(); }
        else finish();
    }

    @Override protected void onDestroy() {
        stop.set(true);
        worker.shutdown();
        scanners.shutdown();
        super.onDestroy();
    }
}
