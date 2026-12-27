package com.atlascompany.aura;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.atlascompany.aura.link.PhoneBrowser;
import com.atlascompany.aura.link.Requester;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** The computer's files, seen and organized from the phone. It looks like a panel of the phone. */
public class PcActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Requester.Item> items = new ArrayList<>();
    private final Set<String> selected = new LinkedHashSet<>();
    /** Things on the computer waiting to be moved into another of its folders. */
    private final List<String> moving = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final Set<Tasks.Task> mine = new LinkedHashSet<>();
    private final Runnable tasksChanged = this::taskNews;

    private String path = "";
    private int color;
    private TextView where, info, empty;
    private LinearLayout bar;
    private File into;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        color = Ui.panel(1);
        String dir = getIntent().getStringExtra("into");
        into = dir != null ? new File(dir)
                : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (state != null) path = state.getString("path", "");

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, LinkSession.computer.isEmpty() ? L.t("PC FILES") : LinkSession.computer));

        LinearLayout top = Ui.row(this);
        top.setBackground(Ui.round(this, Ui.panelTint(1), Ui.alpha(color, 0x88), 16));
        top.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 2));
        ImageView up = Ui.iconButton(this, R.drawable.ic_up, "Up one folder", v -> up());
        up.setColorFilter(color);
        top.addView(up);
        LinearLayout words = Ui.column(this);
        where = Ui.medium(this, "", 14, Ui.text);
        where.setSingleLine();
        where.setEllipsize(TextUtils.TruncateAt.START);
        words.addView(where);
        info = Ui.label(this, "", 11.5f, Ui.subtext);
        words.addView(info);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 6));
        root.addView(top, tp);

        RecyclerView list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        empty = Ui.label(this, "", 14, Ui.subtext);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Ui.dp(this, 30), Ui.dp(this, 10), Ui.dp(this, 30), Ui.dp(this, 10));
        empty.setVisibility(View.GONE);
        root.addView(empty);

        bar = Ui.row(this);
        bar.setBackground(Ui.round(this, Ui.surface, Ui.line, 20));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.setMargins(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 10));
        root.addView(bar, bp);
        setContentView(root);
        buttons();
        load();
    }

    @Override protected void onResume() {
        super.onResume();
        Tasks.watch(tasksChanged);
        taskNews();
    }

    @Override protected void onPause() {
        Tasks.unwatch(tasksChanged);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("path", path);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!selected.isEmpty()) {
            selected.clear();
            changed();
        } else if (!path.isEmpty()) up();
        else super.onBackPressed();
    }

    private static String join(String folder, String name) {
        return folder.isEmpty() ? name : folder + "/" + name;
    }

    private void up() {
        if (path.isEmpty()) return;
        int slash = path.lastIndexOf('/');
        go(slash < 0 ? "" : path.substring(0, slash));
    }

    private void go(String to) {
        path = to;
        selected.clear();
        items.clear();
        adapter.notifyDataSetChanged();
        buttons();
        load();
    }

    private void load() {
        final String asked = path;
        where.setText(path.isEmpty() ? L.t("Computer") : path.replace("/", "  ›  "));
        info.setText(L.t("Loading…"));
        empty.setVisibility(View.GONE);
        worker.execute(() -> {
            try {
                Requester.Listing listing = LinkSession.browser().list(asked);
                listing.items.sort((a, b) -> a.folder != b.folder ? (a.folder ? -1 : 1) : a.name.compareToIgnoreCase(b.name));
                main.post(() -> {
                    if (!asked.equals(path) || isDestroyed()) return;
                    items.clear();
                    items.addAll(listing.items);
                    info.setText(Ui.items(items.size()) + "  ·  " + L.f("%s free", Ui.size(listing.free)));
                    empty.setText(L.t("This folder is empty"));
                    empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                    adapter.notifyDataSetChanged();
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (!asked.equals(path) || isDestroyed()) return;
                    info.setText("");
                    empty.setText(LinkSession.state == LinkSession.CONNECTED
                            ? L.t("The computer did not share its files. Update the computer program and allow the phone to browse it.")
                            : L.t("The computer is not connected"));
                    empty.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void changed() {
        adapter.notifyDataSetChanged();
        buttons();
    }

    private void button(int icon, String name, Runnable action) {
        bar.addView(Ui.action(this, icon, name, color, v -> action.run()));
    }

    private void buttons() {
        bar.removeAllViews();
        if (!selected.isEmpty()) {
            button(R.drawable.ic_down, L.t("To phone"), this::fetch);
            button(R.drawable.ic_cut, L.t("Move"), () -> {
                moving.clear();
                for (String name : selected) moving.add(join(path, name));
                selected.clear();
                changed();
                Toast.makeText(this, L.t("Now open the folder you want and press Paste"), Toast.LENGTH_LONG).show();
            });
            if (selected.size() == 1) button(R.drawable.ic_edit, L.t("Rename"), this::rename);
            button(R.drawable.ic_delete, L.t("Delete"), this::delete);
            return;
        }
        if (!moving.isEmpty()) {
            button(R.drawable.ic_paste, L.f("Paste %d here", moving.size()), this::moveHere);
            button(R.drawable.ic_close, L.t("Cancel"), () -> { moving.clear(); changed(); });
        }
        if (!MainActivity.clipboard.isEmpty())
            button(R.drawable.ic_paste, L.f("Paste %d from phone", MainActivity.clipboard.size()), this::send);
        button(R.drawable.ic_add, L.t("New folder"), () ->
                Sheet.input(this, L.t("Folder name"), "", false, name ->
                        quick(() -> LinkSession.browser().mkdir(path, name.trim()))));
        button(R.drawable.ic_refresh, L.t("Refresh"), this::load);
    }

    private interface Change { void run() throws Exception; }

    /** A small change on the computer, followed by a fresh look. */
    private void quick(Change change) {
        worker.execute(() -> {
            String problem = null;
            try {
                change.run();
            } catch (Exception e) {
                problem = String.valueOf(e.getMessage());
            }
            final String said = problem;
            main.post(() -> {
                if (isDestroyed()) return;
                if (said != null) Toast.makeText(this, L.t(said), Toast.LENGTH_LONG).show();
                load();
            });
        });
    }

    private void rename() {
        String old = selected.iterator().next(), folder = path;
        Sheet.input(this, L.t("Rename"), old, false, value -> {
            String name = value.trim();
            if (name.isEmpty() || name.equals(old)) return;
            selected.clear();
            buttons();
            quick(() -> LinkSession.browser().rename(join(folder, old), name));
        });
    }

    private void delete() {
        List<String> gone = new ArrayList<>();
        for (String name : selected) gone.add(join(path, name));
        new Sheet(this, L.f("Delete %d item(s)?", gone.size()))
                .message(L.t("They go to the computer's Recycle Bin."))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Delete"), true, () -> {
                    selected.clear();
                    buttons();
                    quick(() -> {
                        for (String p : gone) LinkSession.browser().delete(p);
                    });
                }).show();
    }

    private void moveHere() {
        List<String> from = new ArrayList<>(moving);
        String to = path;
        moving.clear();
        buttons();
        quick(() -> {
            for (String p : from) LinkSession.browser().move(p, to);
        });
    }

    // ---------- copying between the two devices ----------

    private static final class Piece {
        final String remote;
        final File local;
        final long size;
        Piece(String remote, File local, long size) { this.remote = remote; this.local = local; this.size = size; }
    }

    /** A name from the computer, made safe for the phone's storage. */
    private static String safe(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        return clean.equals(".") || clean.equals("..") || clean.isEmpty() ? "_" : clean;
    }

    private void fetch() {
        List<Requester.Item> chosen = new ArrayList<>();
        for (Requester.Item i : items) if (selected.contains(i.name)) chosen.add(i);
        String folder = path;
        File target = into;
        selected.clear();
        changed();
        List<String> names = new ArrayList<>();
        Tasks.Task[] task = new Tasks.Task[1];
        task[0] = Tasks.add(this, L.f("Copying %s", chosen.size() == 1 ? chosen.get(0).name : Ui.items(chosen.size())),
                L.f("To: %s", target.getName()), (cancel, p) -> {
                    PhoneBrowser pc = LinkSession.browser();
                    if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Cannot create folder " + target.getName());
                    List<Piece> pieces = new ArrayList<>();
                    for (Requester.Item i : chosen) {
                        File local = FileOps.unique(new File(target, safe(i.name)));
                        names.add(local.getName());
                        plan(pc, join(folder, i.name), i, local, pieces, cancel);
                    }
                    long total = 0;
                    for (Piece piece : pieces) total += piece.size;
                    p.total(total);
                    for (Piece piece : pieces) {
                        p.on(piece.local.getName());
                        pc.download(piece.remote, piece.local, cancel, p::add);
                        android.media.MediaScannerConnection.scanFile(getApplicationContext(),
                                new String[]{piece.local.getPath()}, null, null);
                    }
                });
        task[0].where = target;
        task[0].names = names;
        mine.add(task[0]);
        Toast.makeText(this, L.f("Copying to %s", target.getName()), Toast.LENGTH_SHORT).show();
    }

    private static void plan(PhoneBrowser pc, String remote, Requester.Item item, File local, List<Piece> out,
                             AtomicBoolean cancel) throws IOException {
        FileOps.check(cancel);
        if (!item.folder) {
            out.add(new Piece(remote, local, item.size));
            return;
        }
        if (!local.isDirectory() && !local.mkdirs()) throw new IOException("Cannot create folder " + local.getName());
        for (Requester.Item child : pc.list(remote).items)
            plan(pc, join(remote, child.name), child, new File(local, safe(child.name)), out, cancel);
    }

    private void send() {
        List<File> files = new ArrayList<>(MainActivity.clipboard);
        boolean move = MainActivity.clipboardMove;
        String folder = path;
        MainActivity.clipboard.clear();
        changed();
        Tasks.Task task = Tasks.add(this, L.f("Sending %s", files.size() == 1 ? files.get(0).getName() : Ui.items(files.size())),
                L.t("To the computer"), (cancel, p) -> {
                    PhoneBrowser pc = LinkSession.browser();
                    long total = 0;
                    for (File f : files) total += FileOps.sizeOf(f, cancel);
                    p.total(total);
                    for (File f : files) {
                        upload(pc, f, folder, cancel, p);
                        // A cut leaves the phone only once all of it has arrived, and stays in the Trash.
                        if (move) {
                            File trash = Places.trash();
                            if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create the Trash");
                            if (!f.renameTo(FileOps.unique(new File(trash, f.getName()))))
                                throw new IOException("Copied, but could not remove " + f.getName());
                        }
                    }
                });
        mine.add(task);
    }

    private static void upload(PhoneBrowser pc, File file, String folder, AtomicBoolean cancel, FileOps.Progress p)
            throws IOException {
        FileOps.check(cancel);
        p.on(file.getName());
        if (!file.isDirectory()) {
            pc.upload(file, folder, cancel, p::add);
            return;
        }
        String made = join(folder, pc.mkdir(folder, file.getName()));
        File[] children = file.listFiles();
        if (children == null) throw new IOException("Cannot read " + file.getName());
        // The other side keeps hidden files to itself.
        for (File child : children) if (!child.getName().startsWith(".")) upload(pc, child, made, cancel, p);
    }

    private void taskNews() {
        boolean fresh = false;
        for (Tasks.Task t : new ArrayList<>(mine)) {
            if (!t.finished()) continue;
            mine.remove(t);
            fresh = true;
            String said = t.state == Tasks.DONE ? "✓  " + t.title
                    : t.state == Tasks.CANCELLED ? L.t("Cancelled") : t.title + "\n" + L.t(t.error);
            Toast.makeText(this, said, Toast.LENGTH_LONG).show();
        }
        if (fresh) load();
    }

    // ---------- the list ----------

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            Activity a = PcActivity.this;
            LinearLayout row = Ui.row(a);
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setPadding(Ui.dp(a, 16), Ui.dp(a, 6), Ui.dp(a, 16), Ui.dp(a, 6));
            row.addView(new ImageView(a), new LinearLayout.LayoutParams(Ui.dp(a, 46), Ui.dp(a, 46)));
            LinearLayout words = Ui.column(a);
            words.setPadding(Ui.dp(a, 14), 0, 0, 0);
            TextView name = Ui.label(a, "", 14.5f, Ui.text);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            words.addView(name);
            words.addView(Ui.label(a, "", 11.5f, Ui.subtext));
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            Ui.ripple(row, false);
            return new RecyclerView.ViewHolder(row) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) {
            Requester.Item item = items.get(position);
            LinearLayout row = (LinearLayout) h.itemView;
            boolean on = selected.contains(item.name);
            ((ImageView) row.getChildAt(0)).setImageDrawable(FileIcon.of(new File(item.name), item.folder, color, on));
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            ((TextView) words.getChildAt(0)).setText(item.name);
            ((TextView) words.getChildAt(1)).setText(item.folder ? Ui.date(PcActivity.this, item.modified)
                    : Ui.size(item.size) + "  ·  " + Ui.date(PcActivity.this, item.modified));
            row.setBackgroundColor(on ? Ui.alpha(color, 0x22) : 0);
            row.setOnClickListener(v -> {
                if (!selected.isEmpty() || !item.folder) toggle(item);
                else go(join(path, item.name));
            });
            row.setOnLongClickListener(v -> {
                toggle(item);
                return true;
            });
        }

        private void toggle(Requester.Item item) {
            if (!selected.remove(item.name)) selected.add(item.name);
            changed();
        }

        @Override public int getItemCount() { return items.size(); }
    }
}
