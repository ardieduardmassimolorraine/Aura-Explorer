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
    /** Every file grouped by its exact size: only files of equal size can be copies. */
    private final Map<Long, List<File>> bySize = new ConcurrentHashMap<>();
    private List<List<File>> copies;
    private static final int FOLDERS = 0, LARGEST = 1, DUPLICATES = 2;
    private int mode;
    private final PriorityQueue<Entry> biggest = new PriorityQueue<>((a, b) -> Long.compare(a.size, b.size));
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService scanners = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stop = new AtomicBoolean();
    private final AtomicInteger seen = new AtomicInteger();
    private final AtomicLong found = new AtomicLong();
    private final List<Entry> rows = new ArrayList<>();
    private File root, dir;
    private boolean ready;
    private long total;
    private TextView header;
    private final TextView[] chips = new TextView[3];
    private ProgressBar spinner;
    private SpaceMap map;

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
            line.addView(Ui.label(a, Ui.size(e.size) + (mode == DUPLICATES ? "" : "  " + percent + "%"), 12, Ui.subtext));
            box.addView(line);
            ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(ColorStateList.valueOf(Ui.colorFor(e.file, folder)));
            bar.setMax(1000);
            bar.setProgress(total == 0 ? 0 : (int) (e.size * 1000 / total));
            if (mode == DUPLICATES) {
                // Where each copy lives is what tells them apart.
                TextView where = Ui.label(a, shorten(e.file.getParentFile()), 11.5f, Ui.subtext);
                where.setSingleLine();
                where.setEllipsize(TextUtils.TruncateAt.START);
                box.addView(where);
            } else box.addView(bar);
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
        // The header is part of the list, so it scrolls away and leaves the room to the files.
        LinearLayout top = Ui.column(this);
        LinearLayout bar = Ui.header(this, L.t("STORAGE"));
        bar.addView(Ui.iconButton(this, R.drawable.ic_folder, "Open in panel", v ->
                Opener.goTo(this, "goto", mode == FOLDERS ? dir : root)));
        top.addView(bar);
        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        String[] names = {"By folder", "Largest files", "Duplicates"};
        for (int i = 0; i < names.length; i++) {
            final int choice = i;
            chips[i] = Ui.chip(this, L.t(names[i]), i == FOLDERS);
            chips[i].setOnClickListener(v -> pick(choice));
            tabs.addView(chips[i]);
        }
        top.addView(tabs);
        header = Ui.label(this, "", 12, Ui.subtext);
        header.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        top.addView(header);
        map = new SpaceMap(this);
        map.setVisibility(View.GONE);
        map.onOpen(f -> {
            if (!ready) return;
            if (f.isDirectory()) { dir = f; show(); }
            else Opener.goTo(this, "reveal", f);
        });
        LinearLayout.LayoutParams mapped = new LinearLayout.LayoutParams(-1, Ui.dp(this, 210));
        mapped.setMargins(Ui.dp(this, 13), 0, Ui.dp(this, 13), Ui.dp(this, 8));
        top.addView(map, mapped);
        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        spinner.setIndeterminate(true);
        top.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        ListView list = new ListView(this);
        list.addHeaderView(top, null, false);
        list.addFooterView(Ui.footer(this), null, false);
        list.setFooterDividersEnabled(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((a, v, i, id) -> {
            int at = i - list.getHeaderViewsCount();
            if (!ready || at < 0 || at >= rows.size()) return;
            Entry e = rows.get(at);
            if (e.file.isDirectory()) { dir = e.file; show(); }
            else if (Ui.isArchive(e.file)) Opener.goTo(this, "extract", e.file);
            else Opener.open(this, e.file);
        });
        list.setOnItemLongClickListener((a, v, i, id) -> {
            int at = i - list.getHeaderViewsCount();
            if (at >= 0 && at < rows.size()) options(rows.get(at));
            return true;
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, -1));
        setContentView(page);
        scan();
    }

    private void pick(int choice) {
        mode = choice;
        for (int i = 0; i < chips.length; i++) style(i);
        if (!ready) return; // the scan shows the chosen view when it ends
        if (mode == DUPLICATES && copies == null) findCopies();
        else show();
    }

    private static String shorten(File f) {
        return f.getPath().replace(Places.home().getPath(), L.t("Internal"));
    }

    /** Compares contents, but only among files that have exactly the same size. */
    private void findCopies() {
        ready = false;
        map.setVisibility(View.GONE);
        rows.clear();
        adapter.notifyDataSetChanged();
        spinner.setVisibility(View.VISIBLE);
        header.setText(L.t("Comparing files…"));
        for (int i = 0; i < chips.length; i++) style(i);
        worker.execute(() -> {
            List<List<File>> result = Duplicates.find(bySize, stop);
            main.post(() -> {
                if (isDestroyed()) return;
                copies = result;
                ready = true;
                spinner.setVisibility(View.GONE);
                show();
            });
        });
    }

    private void style(int i) {
        boolean on = i == mode;
        chips[i].setTextColor(on ? Ui.accent : Ui.subtext);
        chips[i].setBackground(Ui.round(this, on ? Ui.alpha(Ui.accent, 0x22) : 0, on ? Ui.alpha(Ui.accent, 0x88) : Ui.line, 8));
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
                for (List<File> same : bySize.values()) same.removeIf(x -> x.equals(e.file) || x.getPath().startsWith(prefix));
                if (copies != null) {
                    for (List<File> group : copies) group.removeIf(x -> x.equals(e.file) || x.getPath().startsWith(prefix));
                    copies.removeIf(group -> group.size() < 2);
                }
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
        copies = null;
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
            bySize.clear();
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
                if (mode == DUPLICATES) findCopies();
                else show();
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
            if (sum > 0 && !f.getPath().startsWith(Places.trash().getPath()))
                bySize.computeIfAbsent(sum, k -> Collections.synchronizedList(new ArrayList<>())).add(f);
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
        total = sizes.getOrDefault(mode == FOLDERS ? dir.getPath() : root.getPath(), 0L);
        for (int i = 0; i < chips.length; i++) style(i);
        if (mode == DUPLICATES) {
            long spare = 0;
            for (List<File> group : copies) {
                long size = group.get(0).length();
                spare += size * (group.size() - 1);
                for (File f : group) rows.add(new Entry(f, size));
            }
            header.setText(copies.isEmpty() ? L.t("No duplicate files")
                    : L.f("%s can be freed", Ui.size(spare)) + "\n" + L.t("Copies are listed together. Keep one of each."));
        } else {
            if (mode == LARGEST) {
                rows.addAll(biggest);
            } else {
                File[] children = dir.listFiles();
                if (children != null) for (File c : children)
                    rows.add(new Entry(c, c.isDirectory() ? sizes.getOrDefault(c.getPath(), 0L) : c.length()));
            }
            Collections.sort(rows, (a, b) -> Long.compare(b.size, a.size));
            File shown = mode == LARGEST ? root : dir;
            header.setText(shorten(shown) + "  ·  " + L.f("%s used", Ui.size(total))
                    + "  ·  " + L.f("%s free", Ui.size(root.getFreeSpace())) + "\n" + L.t("Tap to enter. Hold for options."));
        }
        if (mode == FOLDERS) {
            List<File> files = new ArrayList<>();
            List<Long> heavy = new ArrayList<>();
            for (Entry e : rows) { files.add(e.file); heavy.add(e.size); }
            map.set(files, heavy);
        } else map.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    @Override public void onBackPressed() {
        if (mode != FOLDERS && ready) { mode = FOLDERS; show(); }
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
