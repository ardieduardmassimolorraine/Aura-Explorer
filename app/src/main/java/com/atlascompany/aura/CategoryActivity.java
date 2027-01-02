package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** All files of one kind from every folder. Pictures and videos show as a gallery. */
public class CategoryActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Index.Entry> rows = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private int category, sort;
    private boolean gallery;
    private TextView summary, empty;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        category = getIntent().getIntExtra("category", Ui.IMAGE);
        gallery = getIntent().getStringExtra("tag") == null && (category == Ui.IMAGE || category == Ui.VIDEO);
        sort = 0;

        LinearLayout root = Ui.column(this);
        Ui.page(root);
        String tag = getIntent().getStringExtra("tag");
        LinearLayout bar = Ui.header(this, (tag != null ? tag : L.t(getIntent().getStringExtra("title"))).toUpperCase());
        bar.addView(Ui.iconButton(this, R.drawable.ic_sort, "Sort by", v -> {
            String[] names = {"Newest", "Largest", "Name"};
            Sheet s = new Sheet(this, L.t("Sort by"));
            for (int i = 0; i < names.length; i++) {
                final int mode = i;
                s.choice(L.t(names[i]), sort == i, () -> { sort = mode; sortRows(); });
            }
            s.show();
        }));
        root.addView(bar);
        summary = Ui.label(this, "…", 12, Ui.subtext);
        summary.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 8));
        root.addView(summary);
        root.addView(Ui.divider(this));

        FrameLayout frame = new FrameLayout(this);
        RecyclerView list = new RecyclerView(this);
        int columns = Math.max(3, getResources().getConfiguration().screenWidthDp / 120);
        list.setLayoutManager(gallery ? new GridLayoutManager(this, columns) : new LinearLayoutManager(this));
        list.setAdapter(adapter);
        frame.addView(list);
        empty = Ui.label(this, "", 14, Ui.subtext);
        empty.setGravity(Gravity.CENTER);
        frame.addView(empty);
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        String tag = getIntent().getStringExtra("tag");
        if (tag != null) {
            rows.clear();
            for (File f : FileTags.with(tag)) rows.add(new Index.Entry(f, f.isDirectory() ? 0 : f.length(), f.lastModified()));
            sortRows();
            return;
        }
        io.execute(() -> {
            show(Index.quick(this));
            List<Index.Entry> scanned = Index.scan(this);
            if (scanned != null) show(scanned);
        });
    }

    private void show(List<Index.Entry> all) {
        List<Index.Entry> found = Index.of(all, category);
        main.post(() -> {
            rows.clear();
            rows.addAll(found);
            sortRows();
        });
    }

    private void sortRows() {
        if (sort == 0) Collections.sort(rows, (a, b) -> Long.compare(b.modified, a.modified));
        else if (sort == 1) Collections.sort(rows, (a, b) -> Long.compare(b.size, a.size));
        else Collections.sort(rows, (a, b) -> a.file.getName().compareToIgnoreCase(b.file.getName()));
        long size = 0;
        for (Index.Entry e : rows) size += e.size;
        summary.setText(Ui.items(rows.size()) + "  ·  " + Ui.size(size));
        empty.setText(rows.isEmpty() ? L.t("Nothing found") : "");
        adapter.notifyDataSetChanged();
    }

    private void options(File f) {
        new Sheet(this, f.getName())
                .message(f.getParent().replace(Places.home().getPath(), L.t("Internal")))
                .item(R.drawable.ic_folder, L.t("Show in folder"), () -> Opener.goTo(this, "reveal", f))
                .item(R.drawable.ic_file, L.t("Open with…"), () -> Opener.external(this, f))
                .item(R.drawable.ic_share, L.t("Share"), () -> Opener.share(this, Collections.singletonList(f)))
                .item(R.drawable.ic_star, L.t(Places.isPinned(this, f) ? "Unpin" : "Pin to top"), () -> Places.toggle(this, f))
                .item(R.drawable.ic_delete, L.t("To Trash"), () -> io.execute(() -> {
                    try {
                        File trash = Places.trash();
                        trash.mkdirs();
                        FileOps.transfer(f, trash, true, FileOps.KEEP_BOTH, new AtomicBoolean(), n -> { });
                    } catch (Exception ignored) { }
                    main.post(this::load);
                }))
                .show();
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout row = gallery ? Ui.column(CategoryActivity.this) : Ui.row(CategoryActivity.this);
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            int p = Ui.dp(CategoryActivity.this, gallery ? 3 : 9);
            row.setPadding(gallery ? p : Ui.dp(CategoryActivity.this, 14), p, gallery ? p : Ui.dp(CategoryActivity.this, 14), p);
            Ui.ripple(row, false);
            ImageView icon = new ImageView(CategoryActivity.this);
            int columns = Math.max(3, getResources().getConfiguration().screenWidthDp / 120);
            int cell = getResources().getDisplayMetrics().widthPixels / columns - 2 * p;
            int size = gallery ? cell : Ui.dp(CategoryActivity.this, 44);
            row.addView(icon, new LinearLayout.LayoutParams(gallery ? -1 : size, size));
            if (!gallery) {
                LinearLayout texts = Ui.column(CategoryActivity.this);
                texts.setPadding(Ui.dp(CategoryActivity.this, 14), 0, 0, 0);
                TextView name = Ui.label(CategoryActivity.this, "", 15, Ui.text);
                name.setSingleLine();
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                texts.addView(name);
                texts.addView(Ui.label(CategoryActivity.this, "", 11.5f, Ui.subtext));
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            }
            return new RecyclerView.ViewHolder(row) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) {
            Index.Entry e = rows.get(position);
            LinearLayout row = (LinearLayout) h.itemView;
            Thumbs.bind((ImageView) row.getChildAt(0), e.file, false, e.modified, false);
            row.setContentDescription(e.file.getName());
            if (!gallery) {
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                ((TextView) texts.getChildAt(0)).setText(e.file.getName());
                ((TextView) texts.getChildAt(1)).setText(Ui.size(e.size) + "  ·  " + Ui.date(CategoryActivity.this, e.modified));
            }
            row.setOnClickListener(v -> {
                if (e.file.isDirectory()) Opener.goTo(CategoryActivity.this, "goto", e.file);
                else if (Ui.isArchive(e.file)) Opener.goTo(CategoryActivity.this, "extract", e.file);
                else Opener.open(CategoryActivity.this, e.file);
            });
            row.setOnLongClickListener(v -> { options(e.file); return true; });
        }

        @Override public int getItemCount() { return rows.size(); }
    }

    @Override protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }
}
