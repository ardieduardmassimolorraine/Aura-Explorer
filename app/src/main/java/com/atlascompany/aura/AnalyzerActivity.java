package com.atlascompany.aura;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shows what is taking up space, largest first. */
public class AnalyzerActivity extends Activity {
    private static final class Entry {
        final File file; final long size;
        Entry(File f, long s) { file = f; size = s; }
    }

    private final Map<String, Long> sizes = new HashMap<>();
    private final PriorityQueue<Entry> biggest = new PriorityQueue<>((a, b) -> Long.compare(a.size, b.size));
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stop = new AtomicBoolean();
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
            Entry e = rows.get(position);
            LinearLayout box = Ui.column(AnalyzerActivity.this);
            int p = Ui.dp(AnalyzerActivity.this, 14);
            box.setPadding(p, p / 2, p, p / 2);
            LinearLayout line = Ui.row(AnalyzerActivity.this);
            TextView name = Ui.label(AnalyzerActivity.this, e.file.getName() + (e.file.isDirectory() ? "/" : ""), 14, Ui.text);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            int percent = total == 0 ? 0 : (int) (e.size * 100 / total);
            line.addView(Ui.label(AnalyzerActivity.this, Ui.size(e.size) + "  " + percent + "%", 12, Ui.subtext));
            box.addView(line);
            ProgressBar bar = new ProgressBar(AnalyzerActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress(total == 0 ? 0 : (int) (e.size * 1000 / total));
            box.addView(bar);
            return box;
        }
    };

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        root = dir = new File(getIntent().getStringExtra("path"));

        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, R.drawable.ic_up, "Back", v -> onBackPressed()));
        TextView title = Ui.title(this, "STORAGE");
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = Ui.label(this, "Largest files", 13, Ui.accent);
        toggle.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        toggle.setOnClickListener(v -> { if (ready) { showingFiles = !showingFiles; show(); } });
        bar.addView(toggle);
        page.addView(bar);
        header = Ui.label(this, "Scanning…", 12, Ui.subtext);
        header.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        page.addView(header);
        page.addView(Ui.divider(this));
        spinner = new ProgressBar(this);
        page.addView(spinner);
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((a, v, i, id) -> {
            if (!ready) return;
            Entry e = rows.get(i);
            if (e.file.isDirectory()) { dir = e.file; show(); }
            else Toast.makeText(this, e.file.getPath(), Toast.LENGTH_LONG).show();
        });
        list.setOnItemLongClickListener((a, v, i, id) -> { if (ready) confirmDelete(rows.get(i)); return true; });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(Ui.footer(this));
        setContentView(page);
        scan();
    }

    private void scan() {
        ready = false;
        spinner.setVisibility(View.VISIBLE);
        rows.clear();
        adapter.notifyDataSetChanged();
        header.setText("Scanning…");
        worker.execute(() -> {
            sizes.clear();
            biggest.clear();
            walk(root);
            main.post(() -> {
                if (isDestroyed()) return;
                ready = true;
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
            biggest.add(new Entry(f, sum));
            if (biggest.size() > 100) biggest.poll();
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
        toggle.setText(showingFiles ? "By folder" : "Largest files");
        header.setText((showingFiles ? "Top 100 files in " + root.getPath() : dir.getPath()) + "  ·  " + Ui.size(total)
                + "\nFree on this storage: " + Ui.size(root.getFreeSpace()) + "  ·  Hold an item to delete it");
        adapter.notifyDataSetChanged();
    }

    private void confirmDelete(Entry e) {
        new AlertDialog.Builder(this).setTitle("Delete forever?")
                .setMessage(e.file.getPath() + "\n\n" + Ui.size(e.size) + ". This cannot be undone.")
                .setPositiveButton("Delete", (d, w) -> {
                    ready = false;
                    spinner.setVisibility(View.VISIBLE);
                    worker.execute(() -> {
                        String error = null;
                        try { FileOps.delete(e.file, stop, n -> { }); } catch (Exception x) { error = x.getMessage(); }
                        String message = error;
                        main.post(() -> {
                            if (isDestroyed()) return;
                            if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                            if (!dir.isDirectory()) dir = root;
                            scan();
                        });
                    });
                })
                .setNegativeButton("Cancel", null).show();
    }

    @Override public void onBackPressed() {
        if (showingFiles) { showingFiles = false; show(); }
        else if (ready && !dir.equals(root)) { dir = dir.getParentFile(); show(); }
        else finish();
    }

    @Override protected void onDestroy() {
        stop.set(true);
        worker.shutdown();
        super.onDestroy();
    }
}
