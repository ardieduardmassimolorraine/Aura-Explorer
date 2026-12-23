package com.atlascompany.aura;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** One of the two file panels. */
final class Panel {
    interface Host {
        void openFile(File f);
        void panelChanged(Panel p);
    }

    private static final class Item {
        File file; boolean dir; long size, modified; int count;
    }

    private static final ExecutorService THUMBS = Executors.newFixedThreadPool(2);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    final LinearLayout view;
    final Set<File> selected = new LinkedHashSet<>();
    File dir;
    boolean searching;

    private final Context ctx;
    private final Host host;
    private final TextView path, empty;
    private final RecyclerView list;
    private final LinearLayoutManager layout;
    private final Adapter adapter = new Adapter();
    private final List<Item> items = new ArrayList<>();
    private final Map<String, Integer> scroll = new HashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger();

    Panel(Context c, Host host, File start) {
        this.ctx = c;
        this.host = host;
        this.dir = start;
        view = Ui.column(c);
        path = Ui.label(c, "", 12, Ui.subtext);
        path.setSingleLine();
        path.setEllipsize(TextUtils.TruncateAt.START);
        path.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
        view.addView(path);
        view.addView(Ui.divider(c));

        FrameLayout frame = new FrameLayout(c);
        list = new RecyclerView(c);
        layout = new LinearLayoutManager(c);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
        list.setItemAnimator(null);
        list.setVerticalScrollBarEnabled(true);
        frame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        empty = Ui.label(c, "", 14, Ui.subtext);
        empty.setGravity(Gravity.CENTER);
        frame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        view.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    void open(File target) {
        scroll.put(dir.getPath(), layout.findFirstVisibleItemPosition());
        dir = target;
        selected.clear();
        refresh();
    }

    /** Returns false when there is nowhere left to go up to. */
    boolean up() {
        if (searching) { refresh(); return true; }
        File parent = dir.getParentFile();
        if (parent == null || !parent.canRead()) return false;
        open(parent);
        return true;
    }

    void refresh() {
        searching = false;
        final File target = dir;
        final int gen = generation.incrementAndGet();
        final boolean hidden = Ui.prefs(ctx).getBoolean("hidden", false);
        final int sort = Ui.prefs(ctx).getInt("sort", 0);
        path.setText(target.getPath());
        io.execute(() -> {
            File[] files = target.listFiles();
            List<Item> out = new ArrayList<>();
            if (files != null) for (File f : files) {
                if (!hidden && f.getName().startsWith(".")) continue;
                out.add(item(f));
            }
            sort(out, sort);
            main.post(() -> {
                if (gen != generation.get()) return;
                show(out, files == null ? "Android does not allow access to this folder" : "Empty folder");
                Integer pos = scroll.get(target.getPath());
                layout.scrollToPositionWithOffset(pos == null || pos < 0 ? 0 : pos, 0);
            });
        });
    }

    void search(String query) {
        searching = true;
        selected.clear();
        final String q = query.toLowerCase(Locale.ROOT);
        final File root = dir;
        final int gen = generation.incrementAndGet();
        path.setText("Results for \"" + query + "\" in " + root.getName());
        show(new ArrayList<>(), "Searching…");
        io.execute(() -> {
            List<Item> out = new ArrayList<>();
            find(root, q, out, gen);
            main.post(() -> { if (gen == generation.get()) show(out, "Nothing found"); });
        });
    }

    private void find(File d, String q, List<Item> out, int gen) {
        File[] files = d.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (gen != generation.get() || out.size() >= 500) return;
            if (f.getName().toLowerCase(Locale.ROOT).contains(q)) out.add(item(f));
            if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) find(f, q, out, gen);
        }
    }

    private static Item item(File f) {
        Item i = new Item();
        i.file = f;
        i.dir = f.isDirectory();
        i.modified = f.lastModified();
        if (i.dir) {
            String[] n = f.list();
            i.count = n == null ? 0 : n.length;
        } else i.size = f.length();
        return i;
    }

    private static void sort(List<Item> list, int mode) {
        Comparator<Item> byName = (a, b) -> a.file.getName().compareToIgnoreCase(b.file.getName());
        Comparator<Item> c = byName;
        if (mode == 1) c = (a, b) -> Long.compare(b.modified, a.modified);
        else if (mode == 2) c = (a, b) -> Long.compare(b.size, a.size);
        else if (mode == 3) c = Comparator.<Item, String>comparing(i -> Ui.ext(i.file)).thenComparing(byName);
        Comparator<Item> folders = (a, b) -> Boolean.compare(b.dir, a.dir);
        Collections.sort(list, folders.thenComparing(c));
    }

    private void show(List<Item> out, String emptyText) {
        items.clear();
        items.addAll(out);
        empty.setText(out.isEmpty() ? emptyText : "");
        adapter.notifyDataSetChanged();
        host.panelChanged(this);
    }

    void selectAll() {
        for (Item i : items) selected.add(i.file);
        adapter.notifyDataSetChanged();
        host.panelChanged(this);
    }

    void clearSelection() {
        selected.clear();
        adapter.notifyDataSetChanged();
        host.panelChanged(this);
    }

    private void toggle(File f, int position) {
        if (!selected.remove(f)) selected.add(f);
        adapter.notifyItemChanged(position);
        host.panelChanged(this);
    }

    private final class Holder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView name, info;

        Holder(LinearLayout row, ImageView icon, TextView name, TextView info) {
            super(row);
            this.icon = icon; this.name = name; this.info = info;
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout row = Ui.row(ctx);
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 9), Ui.dp(ctx, 14), Ui.dp(ctx, 9));
            TypedValue tv = new TypedValue();
            ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            row.setForeground(ctx.getDrawable(tv.resourceId));
            ImageView icon = new ImageView(ctx);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42)));
            LinearLayout texts = Ui.column(ctx);
            texts.setPadding(Ui.dp(ctx, 14), 0, 0, 0);
            TextView name = Ui.label(ctx, "", 15, Ui.text);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            TextView info = Ui.label(ctx, "", 11, Ui.subtext);
            texts.addView(name);
            texts.addView(info);
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            return new Holder(row, icon, name, info);
        }

        @Override public void onBindViewHolder(Holder h, int position) {
            Item i = items.get(position);
            boolean sel = selected.contains(i.file);
            h.name.setText(i.file.getName());
            String when = DateFormat.format("dd MMM yyyy  HH:mm", i.modified).toString();
            h.info.setText((i.dir ? i.count + (i.count == 1 ? " item" : " items") : Ui.size(i.size)) + "   ·   " + when);
            h.itemView.setBackgroundColor(sel ? Ui.alpha(Ui.accent, 0x33) : 0);
            icon(h.icon, i, sel);
            h.itemView.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p < 0) return;
                if (!selected.isEmpty()) toggle(i.file, p);
                else if (i.dir) open(i.file);
                else host.openFile(i.file);
            });
            h.itemView.setOnLongClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p >= 0) toggle(i.file, p);
                return true;
            });
            h.icon.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p >= 0) toggle(i.file, p);
            });
        }

        @Override public int getItemCount() { return items.size(); }
    }

    private void icon(ImageView v, Item i, boolean sel) {
        final String key = i.file.getPath() + i.modified;
        v.setTag(key);
        int tint = i.dir ? Ui.accent : Ui.subtext;
        v.setBackground(Ui.round(ctx, Ui.alpha(tint, 0x22), sel ? Ui.accent : 0, 12));
        v.setClipToOutline(true);
        Bitmap cached = sel ? null : CACHE.get(key);
        if (cached != null) {
            v.setPadding(0, 0, 0, 0);
            v.setColorFilter(null);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setImageBitmap(cached);
            return;
        }
        int p = Ui.dp(ctx, 9);
        v.setPadding(p, p, p, p);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageResource(sel ? R.drawable.ic_check : Ui.iconFor(i.file, i.dir));
        v.setColorFilter(sel ? Ui.accent : tint);
        if (sel || i.dir || !Ui.isImage(i.file)) return;
        THUMBS.execute(() -> {
            if (!key.equals(v.getTag())) return;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(i.file.getPath(), o);
            if (o.outWidth <= 0) return;
            o.inSampleSize = 1;
            while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 128) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeFile(i.file.getPath(), o);
            if (b == null) return;
            CACHE.put(key, b);
            main.post(() -> {
                if (!key.equals(v.getTag()) || selected.contains(i.file)) return;
                v.setPadding(0, 0, 0, 0);
                v.setColorFilter(null);
                v.setScaleType(ImageView.ScaleType.CENTER_CROP);
                v.setImageBitmap(b);
            });
        });
    }

    void close() { io.shutdownNow(); }
}
