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
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Shows what is taking up space, largest first. */
public class AnalyzerActivity extends Activity {
    private static final class Entry {
        final File file; final long size;
        Entry(File f, long s) { file = f; size = s; }
    }

    private Map<String, Long> sizes = new ConcurrentHashMap<>();
    /** Every file grouped by its exact size: only files of equal size can be copies. */
    private Map<Long, List<File>> bySize = new ConcurrentHashMap<>();
    private List<List<File>> copies;
    private boolean unable;
    private static final int FOLDERS = 0, LARGEST = 1, DUPLICATES = 2, MAP = 3;
    private Treemap map;
    private int mode;
    private PriorityQueue<Entry> biggest = queue();
    private Map<String, File[]> listings = new ConcurrentHashMap<>();
    private long free = -1;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    /** Every folder is its own piece of work, so one huge folder is shared among all the hands. */
    private final ForkJoinPool scanners = new ForkJoinPool(8);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stop = new AtomicBoolean();
    private final List<Entry> rows = new ArrayList<>();
    private File root, dir;
    private boolean ready;
    private long total;
    private TextView header;
    private final TextView[] chips = new TextView[4];
    private ProgressBar spinner;

    /** One reading of the storage. The last one is kept so that coming back shows it at once. */
    private static final class Scan {
        final File root;
        final Map<String, Long> sizes = new ConcurrentHashMap<>();
        final Map<Long, List<File>> bySize = new ConcurrentHashMap<>();
        final PriorityQueue<Entry> biggest = queue();
        /** What each folder on another device holds; it cannot be asked again while drawing. */
        final Map<String, File[]> listings = new ConcurrentHashMap<>();
        volatile long free = -1;
        /** Running totals of the first folders, to show them growing while the rest is read. */
        final Map<File, AtomicLong> top = new ConcurrentHashMap<>();
        final AtomicInteger seen = new AtomicInteger();
        final AtomicLong found = new AtomicLong();
        final AtomicBoolean cancel = new AtomicBoolean();
        final String trash = Places.trash().getPath();

        Scan(File root) { this.root = root; }
    }

    private static Scan last;
    private Scan running;

    private static PriorityQueue<Entry> queue() {
        return new PriorityQueue<>((a, b) -> Long.compare(a.size, b.size));
    }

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
        String path = getIntent().getStringExtra("path");
        root = dir = Remote.is(new File(path)) ? Remote.folder(path) : new File(path);

        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        // The header is part of the list, so it scrolls away and leaves the room to the files.
        LinearLayout top = Ui.column(this);
        LinearLayout bar = Ui.header(this, L.t("STORAGE"));
        bar.addView(Ui.iconButton(this, R.drawable.ic_folder, "Open in panel", v ->
                Opener.goTo(this, "goto", mode == FOLDERS || mode == MAP ? dir : root)));
        top.addView(bar);
        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        String[] names = {"By folder", "Largest files", "Duplicates", "Map"};
        for (int i = 0; i < names.length; i++) {
            final int choice = i;
            chips[i] = Ui.chip(this, L.t(names[i]), i == FOLDERS);
            chips[i].setOnClickListener(v -> pick(choice));
            tabs.addView(chips[i]);
        }
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.addView(tabs);
        top.addView(tabScroll);
        header = Ui.label(this, "", 12, Ui.subtext);
        header.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8));
        top.addView(header);
        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        spinner.setIndeterminate(true);
        top.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        map = new Treemap(this, b -> {
            if (!ready) return;
            if (b.folder) { dir = b.file; show(); }
            else options(new Entry(b.file, b.size));
        }, b -> options(new Entry(b.file, b.size)));
        map.setVisibility(View.GONE);
        LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1, getResources().getDisplayMetrics().heightPixels * 3 / 5);
        room.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        top.addView(map, room);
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
            else if (Remote.is(e.file)) Opener.goTo(this, "reveal", e.file);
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
        if (Remote.is(f)) {
            Remote r = Remote.of(f);
            return Devices.name(r.device) + (r.rel.isEmpty() ? "" : "/" + r.rel);
        }
        return f.getPath().replace(Places.home().getPath(), L.t("Internal"));
    }

    /** Compares contents, but only among files that have exactly the same size. */
    private void findCopies() {
        ready = false;
        rows.clear();
        adapter.notifyDataSetChanged();
        spinner.setVisibility(View.VISIBLE);
        header.setText(L.t("Comparing files…"));
        for (int i = 0; i < chips.length; i++) style(i);
        worker.execute(() -> {
            boolean able = !Remote.is(root) || canCompare();
            List<List<File>> result = able ? Duplicates.find(bySize, stop) : new ArrayList<>();
            main.post(() -> {
                if (isDestroyed()) return;
                unable = !able;
                copies = result;
                ready = true;
                spinner.setVisibility(View.GONE);
                show();
            });
        });
    }

    /** An older program on the other device cannot fingerprint files; say so rather than "no copies". */
    private boolean canCompare() {
        for (List<File> same : bySize.values()) {
            if (same.size() < 2) continue;
            try {
                Remote one = Remote.of(same.get(0));
                Devices.requester(one.device).hash(one.rel, 0, 1);
                return true;
            } catch (IOException older) {
                return false;
            }
        }
        return true;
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
        s.message(shorten(e.file) + "\n" + Ui.size(e.size));
        s.item(R.drawable.ic_folder, L.t(folder ? "Open in panel" : "Show in folder"),
                () -> Opener.goTo(this, folder ? "goto" : "reveal", e.file));
        if (Remote.is(e.file)) {
            // Over there things only go to that device's Trash.
            s.item(R.drawable.ic_delete, L.t("To Trash"), () -> remove(e, false)).show();
            return;
        }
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
        // A reading still under way would bring the deleted file back.
        if (running != null) {
            running.cancel.set(true);
            running = null;
        }
        ready = false;
        spinner.setVisibility(View.VISIBLE);
        worker.execute(() -> {
            String error = null;
            try {
                if (Remote.is(e.file)) {
                    Remote there = Remote.of(e.file);
                    Devices.requester(there.device).delete(there.rel);
                } else if (forever) FileOps.delete(e.file, stop, n -> { });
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
                File parent = e.file.getParentFile();
                File[] beside = parent == null ? null : listings.get(parent.getPath());
                if (beside != null) {
                    List<File> stay = new ArrayList<>(java.util.Arrays.asList(beside));
                    stay.remove(e.file);
                    listings.put(parent.getPath(), stay.toArray(new File[0]));
                }
                Panel.FOLDER_SIZES.clear();
                ready = true;
                spinner.setVisibility(View.GONE);
                show();
            });
        });
    }

    private void scan() {
        if (running != null) running.cancel.set(true);
        Scan scan = new Scan(root);
        running = scan;
        // What was found last time is on screen at once, and is brought up to date behind it.
        boolean known = last != null && last.root.equals(root);
        if (known) {
            adopt(last);
            ready = true;
            spinner.setVisibility(View.VISIBLE);
            show();
        } else {
            ready = false;
            copies = null;
            spinner.setVisibility(View.VISIBLE);
            rows.clear();
            adapter.notifyDataSetChanged();
        }
        Runnable progress = new Runnable() {
            @Override public void run() {
                if (running != scan || isDestroyed()) return;
                if (!known) {
                    header.setText(L.f("Scanning… %s files, %s", scan.seen.get(), Ui.size(scan.found.get())));
                    partial(scan);
                }
                main.postDelayed(this, 400);
            }
        };
        main.post(progress);
        worker.execute(() -> {
            long sum = 0;
            if (Remote.is(root)) {
                try {
                    Remote there = Remote.of(root);
                    scan.free = Devices.requester(there.device).list(there.rel).free;
                } catch (IOException gone) {
                    main.post(() -> {
                        if (isDestroyed() || running != scan) return;
                        running = null;
                        main.removeCallbacks(progress);
                        spinner.setVisibility(View.GONE);
                        header.setText(L.t("The other device is not connected"));
                    });
                    return;
                }
            }
            try { sum = scanners.invoke(new Walk(scan, root, null)); }
            catch (Exception stopped) { return; }
            if (scan.cancel.get() || stop.get()) return;
            scan.sizes.put(root.getPath(), sum);
            main.post(() -> {
                if (isDestroyed() || running != scan) return;
                running = null;
                last = scan;
                adopt(scan);
                ready = true;
                main.removeCallbacks(progress);
                spinner.setVisibility(View.GONE);
                if (!dir.isDirectory()) dir = root;
                if (mode == DUPLICATES && copies == null) findCopies();
                else show();
            });
        });
    }

    private void adopt(Scan scan) {
        sizes = scan.sizes;
        listings = scan.listings;
        free = scan.free;
        bySize = scan.bySize;
        biggest = scan.biggest;
    }

    /** The first folders with what has been counted so far, biggest on top. */
    private void partial(Scan scan) {
        if (mode != FOLDERS) return;
        rows.clear();
        total = scan.found.get();
        for (Map.Entry<File, AtomicLong> e : scan.top.entrySet()) rows.add(new Entry(e.getKey(), e.getValue().get()));
        Collections.sort(rows, (a, b) -> Long.compare(b.size, a.size));
        adapter.notifyDataSetChanged();
    }

    /** Reads one folder, asking the system only once about each thing in it. */
    private final class Walk extends RecursiveTask<Long> {
        private final Scan scan;
        private final File folder;
        /** The running total of the first-level folder this one is inside; null at the very top. */
        private final AtomicLong branch;

        Walk(Scan scan, File folder, AtomicLong branch) { this.scan = scan; this.folder = folder; this.branch = branch; }

        @Override protected Long compute() {
            if (scan.cancel.get() || stop.get()) return 0L;
            File[] children = folder.listFiles();
            long sum = 0;
            if (children == null) return sum;
            boolean far = Remote.is(folder);
            if (far) scan.listings.put(folder.getPath(), children);
            List<Walk> inner = new ArrayList<>();
            for (File child : children) {
                BasicFileAttributes about = null;
                if (!far) {
                    try {
                        about = Files.readAttributes(child.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    } catch (IOException unreadable) {
                        continue;
                    }
                    if (about.isSymbolicLink()) continue;
                }
                AtomicLong mine = branch;
                if (mine == null) {
                    mine = new AtomicLong();
                    scan.top.put(child, mine);
                }
                if (far ? child.isDirectory() : about.isDirectory()) {
                    Walk walk = new Walk(scan, child, mine);
                    walk.fork();
                    inner.add(walk);
                    continue;
                }
                long size = far ? child.length() : about.size();
                sum += size;
                mine.addAndGet(size);
                scan.seen.incrementAndGet();
                scan.found.addAndGet(size);
                if (size > 0 && !child.getPath().startsWith(scan.trash))
                    scan.bySize.computeIfAbsent(size, k -> Collections.synchronizedList(new ArrayList<>())).add(child);
                synchronized (scan.biggest) {
                    if (scan.biggest.size() < 100 || size > scan.biggest.peek().size) {
                        scan.biggest.add(new Entry(child, size));
                        if (scan.biggest.size() > 100) scan.biggest.poll();
                    }
                }
            }
            for (Walk walk : inner) sum += walk.join();
            scan.sizes.put(folder.getPath(), sum);
            return sum;
        }
    }

    private void show() {
        rows.clear();
        total = sizes.getOrDefault(mode == FOLDERS || mode == MAP ? dir.getPath() : root.getPath(), 0L);
        map.setVisibility(mode == MAP ? View.VISIBLE : View.GONE);
        for (int i = 0; i < chips.length; i++) style(i);
        if (mode == DUPLICATES) {
            long spare = 0;
            for (List<File> group : copies) {
                long size = group.get(0).length();
                spare += size * (group.size() - 1);
                for (File f : group) rows.add(new Entry(f, size));
            }
            header.setText(unable ? L.t("Update Aura Explorer on the other device to find copies")
                    : copies.isEmpty() ? L.t("No duplicate files")
                    : L.f("%s can be freed", Ui.size(spare)) + "\n" + L.t("Copies are listed together. Keep one of each."));
        } else {
            if (mode == LARGEST) {
                rows.addAll(biggest);
            } else {
                File[] children = Remote.is(dir) ? listings.get(dir.getPath()) : dir.listFiles();
                if (children != null) for (File c : children)
                    rows.add(new Entry(c, c.isDirectory() ? sizes.getOrDefault(c.getPath(), 0L) : c.length()));
            }
            Collections.sort(rows, (a, b) -> Long.compare(b.size, a.size));
            if (mode == MAP) {
                List<Treemap.Block> blocks = new ArrayList<>();
                for (Entry e : rows) blocks.add(new Treemap.Block(e.file, e.size, e.file.isDirectory()));
                rows.clear();
                map.show(blocks);
            }
            File shown = mode == LARGEST ? root : dir;
            header.setText(shorten(shown) + "  ·  " + L.f("%s used", Ui.size(total))
                    + (Remote.is(root) ? free < 0 ? "" : "  ·  " + L.f("%s free", Ui.size(free))
                    : "  ·  " + L.f("%s free", Ui.size(root.getFreeSpace()))) + "\n" + L.t("Tap to enter. Hold for options."));
        }
        adapter.notifyDataSetChanged();
    }

    @Override public void onBackPressed() {
        if (mode != FOLDERS && !(mode == MAP && !dir.equals(root)) && ready) { mode = FOLDERS; show(); }
        else if (ready && !dir.equals(root)) { dir = dir.getParentFile(); show(); }
        else finish();
    }

    @Override protected void onDestroy() {
        stop.set(true);
        worker.shutdown();
        if (running != null) running.cancel.set(true);
        scanners.shutdown();
        super.onDestroy();
    }
}
