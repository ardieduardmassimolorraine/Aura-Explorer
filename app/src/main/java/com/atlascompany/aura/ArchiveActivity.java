package com.atlascompany.aura;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** What is inside a ZIP, RAR or 7z: walk its folders, open single files, extract all or only the chosen. */
public class ArchiveActivity extends Activity {
    /** A file or folder inside the archive. */
    private static final class Node {
        final String name;
        final Node parent;
        final Map<String, Node> children = new LinkedHashMap<>();
        boolean folder, locked;
        long size;
        int index = -1;

        Node(String name, Node parent, boolean folder) { this.name = name; this.parent = parent; this.folder = folder; }

        /** The path inside the archive, ending in a slash for folders and empty for the top. */
        String path() { return parent == null ? "" : parent.path() + name + (folder ? "/" : ""); }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancel = new AtomicBoolean();
    private final List<Node> rows = new ArrayList<>();
    private final Set<Node> chosen = new LinkedHashSet<>();
    private File archive;
    private Node here;
    private String password = "";
    private boolean opening;
    /** True while even the list of names is waiting for the password. */
    private boolean needsNames;
    private TextView info, extractButton;
    private ListView list;
    private BaseAdapter adapter;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        String path = getIntent().getStringExtra("path");
        if (path == null) { finish(); return; }
        archive = new File(path);

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, archive.getName()));

        info = Ui.label(this, L.t("Reading…"), 12.5f, Ui.subtext);
        info.setSingleLine();
        info.setEllipsize(TextUtils.TruncateAt.START);
        info.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 10));
        root.addView(info);
        root.addView(Ui.divider(this));

        list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        adapter = rowsAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> click(rows.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> { toggle(rows.get(position)); return true; });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(Ui.divider(this));
        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 12));
        TextView other = button(L.t("Open with…"), false);
        other.setOnClickListener(v -> Opener.external(this, archive));
        bar.addView(other);
        extractButton = button(L.t("Extract all"), true);
        extractButton.setOnClickListener(v -> {
            if (needsNames) askNames();
            else askWhere();
        });
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginStart(Ui.dp(this, 10));
        bar.addView(extractButton, wide);
        root.addView(bar);
        setContentView(root);
        read();
    }

    private TextView button(String text, boolean primary) {
        TextView b = Ui.medium(this, text, 14.5f, primary ? Ui.on(Ui.accent) : Ui.text);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine();
        b.setPadding(Ui.dp(this, 18), Ui.dp(this, 13), Ui.dp(this, 18), Ui.dp(this, 13));
        b.setBackground(Ui.round(this, primary ? Ui.accent : Ui.surface, primary ? 0 : Ui.line, 12));
        Ui.ripple(b, false);
        return b;
    }

    @Override protected void onDestroy() {
        cancel.set(true);
        worker.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!chosen.isEmpty()) {
            chosen.clear();
            paint();
        } else if (here != null && here.parent != null) {
            show(here.parent);
        } else {
            super.onBackPressed();
        }
    }

    // ---------- reading ----------

    private void read() {
        String pass = password;
        worker.execute(() -> {
            try {
                Node top = tree(Archives.list(archive, pass));
                main.post(() -> { if (!isDestroyed()) show(top); });
            } catch (Archives.Locked e) {
                main.post(() -> {
                    if (isDestroyed()) return;
                    needsNames = true;
                    info.setText(L.t("This archive needs a password"));
                    extractButton.setText(L.t("Enter password"));
                    if (!pass.isEmpty()) Toast.makeText(this, L.t("Wrong password"), Toast.LENGTH_SHORT).show();
                    askNames();
                });
            } catch (IOException e) {
                main.post(() -> {
                    if (isDestroyed()) return;
                    info.setText(L.t("Could not open this archive. It may be damaged or incomplete."));
                    info.setSingleLine(false);
                    extractButton.setVisibility(View.GONE);
                });
            }
        });
    }

    private void askNames() {
        ask(entered -> {
            needsNames = false;
            password = entered;
            info.setText(L.t("Reading…"));
            read();
        });
    }

    private static Node tree(List<Archives.Item> items) {
        Node top = new Node("", null, true);
        for (Archives.Item item : items) {
            String[] parts = item.path.split("/");
            boolean escapes = false;
            for (String part : parts) if (part.equals("..")) escapes = true;
            if (escapes) continue; // never written outside, so not worth showing
            Node at = top;
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].isEmpty() || parts[i].equals(".")) continue;
                boolean last = i == parts.length - 1;
                Node next = at.children.get(parts[i]);
                if (next == null) {
                    next = new Node(parts[i], at, !last || item.folder);
                    at.children.put(parts[i], next);
                }
                at = next;
                if (last) {
                    at.index = item.index;
                    at.locked = item.locked && !item.folder;
                    if (!item.folder) at.size = item.size;
                }
            }
        }
        total(top);
        return top;
    }

    private static long total(Node n) {
        if (!n.folder) return n.size;
        long sum = 0;
        for (Node c : n.children.values()) sum += total(c);
        n.size = sum;
        return sum;
    }

    private void show(Node folder) {
        here = folder;
        chosen.clear();
        rows.clear();
        rows.addAll(folder.children.values());
        rows.sort((a, b) -> a.folder != b.folder ? (a.folder ? -1 : 1) : a.name.compareToIgnoreCase(b.name));
        paint();
        list.setSelection(0);
    }

    private void paint() {
        String where = here.path();
        String summary = Ui.items(rows.size()) + "  ·  " + Ui.size(here.size);
        info.setText(where.isEmpty() ? summary : where + "  ·  " + summary);
        extractButton.setText(chosen.isEmpty() ? L.t("Extract all") : L.f("Extract selected (%d)", chosen.size()));
        adapter.notifyDataSetChanged();
    }

    private BaseAdapter rowsAdapter() {
        return new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int position) { return rows.get(position); }
            @Override public long getItemId(int position) { return position; }

            @Override public View getView(int position, View old, ViewGroup parent) {
                LinearLayout row = (LinearLayout) old;
                ImageView icon;
                TextView name, detail;
                if (row == null) {
                    row = Ui.row(ArchiveActivity.this);
                    row.setPadding(Ui.dp(ArchiveActivity.this, 18), Ui.dp(ArchiveActivity.this, 9),
                            Ui.dp(ArchiveActivity.this, 18), Ui.dp(ArchiveActivity.this, 9));
                    icon = new ImageView(ArchiveActivity.this);
                    row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(ArchiveActivity.this, 42), Ui.dp(ArchiveActivity.this, 42)));
                    LinearLayout texts = Ui.column(ArchiveActivity.this);
                    texts.setPadding(Ui.dp(ArchiveActivity.this, 14), 0, 0, 0);
                    name = Ui.label(ArchiveActivity.this, "", 15, Ui.text);
                    name.setSingleLine();
                    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    detail = Ui.label(ArchiveActivity.this, "", 12, Ui.subtext);
                    texts.addView(name);
                    texts.addView(detail);
                    row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
                } else {
                    icon = (ImageView) row.getChildAt(0);
                    LinearLayout texts = (LinearLayout) row.getChildAt(1);
                    name = (TextView) texts.getChildAt(0);
                    detail = (TextView) texts.getChildAt(1);
                }
                Node n = rows.get(position);
                boolean picked = chosen.contains(n);
                icon.setImageDrawable(FileIcon.of(new File(n.name), n.folder, Ui.accent, picked));
                name.setText(n.name);
                String size = n.folder ? Ui.items(n.children.size()) + "  ·  " + Ui.size(n.size) : Ui.size(n.size);
                detail.setText(n.locked ? size + "  ·  " + L.t("protected") : size);
                row.setBackgroundColor(picked ? Ui.alpha(Ui.accent, 0x22) : 0);
                return row;
            }
        };
    }

    // ---------- choosing and opening ----------

    private void click(Node n) {
        if (!chosen.isEmpty()) toggle(n);
        else if (n.folder) show(n);
        else open(n);
    }

    private void toggle(Node n) {
        if (!chosen.remove(n)) chosen.add(n);
        paint();
    }

    private interface Then { void with(String password); }

    private void ask(Then then) {
        Sheet.input(this, L.t("This archive needs a password"), "", true, then::with);
    }

    /** Unpacks just this file into a temporary folder and shows it. */
    private void open(Node n) {
        if (n.locked && password.isEmpty()) {
            ask(entered -> {
                if (entered.isEmpty()) return;
                password = entered;
                open(n);
            });
            return;
        }
        if (opening) return;
        opening = true;
        info.setText(L.f("Opening %s", n.name));
        File cache = new File(getCacheDir(), "archive-view");
        File dest = new File(cache, String.valueOf(System.currentTimeMillis()));
        String from = n.parent.path(), pass = password;
        worker.execute(() -> {
            prune(cache);
            String error = null;
            try {
                cache.mkdirs();
                Archives.extract(archive, dest, pass, new int[]{n.index}, from, cancel, new FileOps.Progress() {
                    @Override public void on(String name) { }
                    @Override public void total(long bytes) { }
                    @Override public void add(long bytes) { }
                });
            } catch (IOException e) {
                error = e.getMessage();
            }
            String failed = error;
            main.post(() -> {
                opening = false;
                if (isDestroyed()) return;
                paint();
                File[] made = dest.listFiles();
                if (failed != null || made == null || made.length == 0) {
                    password = ""; // ask again next time in case it was mistyped
                    Toast.makeText(this, L.t(failed != null ? failed : "Cannot open this file"), Toast.LENGTH_LONG).show();
                    return;
                }
                view(made[0]);
            });
        });
    }

    private void view(File copy) {
        if (Ui.isArchive(copy) && Archives.browsable(copy)) {
            // An archive inside an archive: what is extracted from it still lands next to the outer one.
            Opener.screen(this, new Intent(this, ArchiveActivity.class).putExtra("path", copy.getPath())
                    .putExtra("home", home().getPath()).putExtra("fromPanels", getIntent().getBooleanExtra("fromPanels", false)));
        } else if (Ui.isArchive(copy)) {
            Opener.external(this, copy);
        } else {
            if (Ui.isText(copy)) Toast.makeText(this, L.t("This is a copy. Changes are not saved into the archive."), Toast.LENGTH_LONG).show();
            Opener.open(this, copy);
        }
    }

    private static void prune(File cache) {
        File[] old = cache.listFiles();
        if (old == null) return;
        long day = System.currentTimeMillis() - 24L * 3600 * 1000;
        for (File dir : old) {
            if (dir.lastModified() > day) continue;
            try { FileOps.delete(dir, new AtomicBoolean(), x -> { }); } catch (IOException ignored) { }
        }
    }

    // ---------- extracting ----------

    private File home() {
        String h = getIntent().getStringExtra("home");
        return h != null ? new File(h) : archive.getParentFile();
    }

    private void askWhere() {
        if (here == null) return;
        String folder = Archives.folderName(archive);
        Sheet s = new Sheet(this, chosen.isEmpty() ? L.t("Extract all") : L.f("Extract selected (%d)", chosen.size()))
                .item(R.drawable.ic_archive, L.f("Extract here, into \"%s\"", folder), () -> extract(home(), folder));
        List<String> dirs = getIntent().getStringArrayListExtra("panelDirs");
        List<Integer> numbers = getIntent().getIntegerArrayListExtra("panelNumbers");
        if (dirs != null && numbers != null) for (int i = 0; i < dirs.size() && i < numbers.size(); i++) {
            File into = new File(dirs.get(i));
            s.item(R.drawable.ic_move, L.f("Extract into panel %d", numbers.get(i)) + "  ·  " + Places.name(into),
                    () -> extract(into, folder));
        }
        s.show();
    }

    private void extract(File parent, String folder) {
        List<Integer> picked = new ArrayList<>();
        boolean[] locked = {false};
        if (chosen.isEmpty()) locked[0] = anyLocked(here);
        else for (Node n : chosen) collect(n, picked, locked);
        // With nothing chosen the whole archive goes, wherever in it we happen to be.
        if (chosen.isEmpty()) {
            Node top = here;
            while (top.parent != null) top = top.parent;
            locked[0] = anyLocked(top);
        } else if (picked.isEmpty()) {
            Toast.makeText(this, L.t("Nothing to extract"), Toast.LENGTH_SHORT).show();
            return;
        }
        int[] only = chosen.isEmpty() ? null : picked.stream().mapToInt(Integer::intValue).toArray();
        String from = chosen.isEmpty() ? "" : here.path();
        if (locked[0] && password.isEmpty()) ask(entered -> start(parent, folder, entered, only, from));
        else start(parent, folder, password, only, from);
    }

    private static boolean anyLocked(Node n) {
        if (n.locked) return true;
        for (Node c : n.children.values()) if (anyLocked(c)) return true;
        return false;
    }

    private static void collect(Node n, List<Integer> into, boolean[] locked) {
        if (n.index >= 0) into.add(n.index);
        if (n.locked) locked[0] = true;
        for (Node c : n.children.values()) collect(c, into, locked);
    }

    private void start(File parent, String folder, String pass, int[] only, String from) {
        File source = archive;
        File dest = FileOps.unique(new File(parent, folder));
        Tasks.Task t = Tasks.add(this, L.f("Extracting %s", source.getName()), L.f("To: %s", Places.name(parent) + "/" + dest.getName()),
                (stop, p) -> Archives.extract(source, dest, pass, only, from, stop, p));
        t.where = parent;
        t.names = java.util.Collections.singletonList(dest.getName());
        // Back to the panels, where the progress shows and the new folder is pointed out.
        if (!getIntent().getBooleanExtra("fromPanels", false) || getIntent().getStringExtra("home") != null)
            Opener.goTo(this, "goto", parent);
        finish();
    }
}
