package com.atlascompany.aura;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity implements Panel.Host {
    private final Panel[] panels = new Panel[2];
    private final TextView[] tabs = new TextView[2];
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<File> clipboard = new ArrayList<>();
    private boolean clipboardMove, busy;
    private int active;
    private String themeKey;
    private FrameLayout container;
    private ViewPager2 pager;
    private LinearLayout actions, navigation;
    private TextView title;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        themeKey = themeKey();
        super.onCreate(state);
        File home = Environment.getExternalStorageDirectory();
        File a = restore(state, "a", home);
        File b = restore(state, "b", new File(home, "Download").isDirectory() ? new File(home, "Download") : home);
        panels[0] = new Panel(this, this, a);
        panels[1] = new Panel(this, this, b);
        // In side-by-side view, touching a list makes that panel the active one.
        for (int i = 0; i < 2; i++) {
            final int index = i;
            findList(panels[i].view).addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
                @Override public boolean onInterceptTouchEvent(RecyclerView rv, android.view.MotionEvent e) {
                    if (e.getAction() == android.view.MotionEvent.ACTION_DOWN && wide()) setActive(index);
                    return false;
                }
            });
        }
        build();
        if (!hasAccess()) requestAccess();
    }

    private static File restore(Bundle s, String key, File fallback) {
        if (s == null || s.getString(key) == null) return fallback;
        File f = new File(s.getString(key));
        return f.isDirectory() ? f : fallback;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("a", panels[0].dir.getPath());
        out.putString("b", panels[1].dir.getPath());
    }

    private String themeKey() {
        return Ui.prefs(this).getInt("mode", 0) + ":" + Ui.prefs(this).getInt("accent", 0);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!themeKey.equals(themeKey())) { recreate(); return; }
        if (hasAccess()) for (Panel p : panels) p.refresh();
    }

    @Override protected void onDestroy() {
        for (Panel p : panels) p.close();
        worker.shutdown();
        super.onDestroy();
    }

    // ---------- permission ----------

    private boolean hasAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAccess() {
        new AlertDialog.Builder(this)
                .setTitle("Allow access to your files")
                .setMessage("Aura Explorer reads your phone's files directly. Nothing is uploaded anywhere.\n\nTurn on \"Allow access to manage all files\" on the next screen.")
                .setPositiveButton("Allow", (d, w) -> {
                    if (Build.VERSION.SDK_INT >= 30) {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        }
                    } else {
                        requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
                    }
                })
                .setNegativeButton("Not now", null).show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (hasAccess()) for (Panel p : panels) p.refresh();
    }

    // ---------- layout ----------

    private boolean wide() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                || getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    private void build() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);

        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        title = Ui.title(this, "AURA EXPLORER");
        title.setSingleLine();
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Ui.iconButton(this, R.drawable.ic_search, "Search", v -> search()));
        bar.addView(Ui.iconButton(this, R.drawable.ic_more, "Menu", this::menu));
        root.addView(bar);

        LinearLayout tabRow = Ui.row(this);
        tabRow.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 6));
        for (int i = 0; i < 2; i++) {
            final int index = i;
            tabs[i] = Ui.label(this, "", 13, Ui.text);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setSingleLine();
            tabs[i].setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
            tabs[i].setOnClickListener(v -> {
                if (pager != null) pager.setCurrentItem(index);
                setActive(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            tabRow.addView(tabs[i], lp);
        }
        root.addView(tabRow);

        container = new FrameLayout(this);
        root.addView(container, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.divider(this));

        actions = Ui.row(this);
        actions.setBackgroundColor(Ui.surface);
        navigation = Ui.row(this);
        navigation.setBackgroundColor(Ui.surface);
        navigation.addView(Ui.action(this, R.drawable.ic_up, "Up", v -> current().up()));
        navigation.addView(Ui.action(this, R.drawable.ic_home, "Places", v -> places()));
        navigation.addView(Ui.action(this, R.drawable.ic_add, "New", v -> create()));
        navigation.addView(Ui.action(this, R.drawable.ic_chart, "Analyze", v ->
                startActivity(new Intent(this, AnalyzerActivity.class).putExtra("path", current().dir.getPath()))));
        navigation.addView(Ui.action(this, R.drawable.ic_computer, "PC link", v -> startActivity(new Intent(this, PcLinkActivity.class))));
        root.addView(navigation);
        root.addView(actions);
        TextView footer = Ui.footer(this);
        footer.setBackgroundColor(Ui.surface);
        root.addView(footer);
        setContentView(root);
        arrange();
    }

    /** Portrait phone: two pages you swipe between. Landscape or tablet: side by side. */
    private void arrange() {
        container.removeAllViews();
        for (Panel p : panels) {
            ViewGroup parent = (ViewGroup) p.view.getParent();
            if (parent != null) parent.removeView(p.view);
        }
        if (wide()) {
            pager = null;
            LinearLayout split = Ui.row(this);
            split.addView(panels[0].view, new LinearLayout.LayoutParams(0, -1, 1));
            View line = new View(this);
            line.setBackgroundColor(Ui.line);
            split.addView(line, new LinearLayout.LayoutParams(Ui.dp(this, 1), -1));
            split.addView(panels[1].view, new LinearLayout.LayoutParams(0, -1, 1));
            container.addView(split);
        } else {
            pager = new ViewPager2(this);
            pager.setAdapter(new Pages());
            pager.setOffscreenPageLimit(1);
            pager.setCurrentItem(active, false);
            pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                @Override public void onPageSelected(int position) { setActive(position); }
            });
            container.addView(pager);
        }
        update();
    }

    private static RecyclerView findList(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof RecyclerView) return (RecyclerView) c;
            if (c instanceof ViewGroup) {
                RecyclerView r = findList((ViewGroup) c);
                if (r != null) return r;
            }
        }
        return null;
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange();
    }

    private final class Pages extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemViewType(int position) { return position; }

        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View v = panels[type].view;
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            v.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new RecyclerView.ViewHolder(v) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) { }
        @Override public int getItemCount() { return 2; }
    }

    private Panel current() { return panels[active]; }
    private Panel other() { return panels[1 - active]; }

    private void setActive(int index) {
        if (active != index) {
            panels[active].clearSelection();
            active = index;
        }
        update();
    }

    @Override public void panelChanged(Panel p) { update(); }

    private void update() {
        if (actions == null || panels[1] == null) return;
        for (int i = 0; i < 2; i++) {
            File d = panels[i].dir;
            String name = d.equals(Environment.getExternalStorageDirectory()) ? "Internal storage" : d.getName();
            tabs[i].setText(name.isEmpty() ? "/" : name);
            boolean on = i == active;
            tabs[i].setTextColor(on ? Ui.text : Ui.subtext);
            tabs[i].setBackground(Ui.round(this, on ? Ui.alpha(Ui.accent, 0x2A) : Ui.surface, on ? Ui.accent : Ui.line, 12));
        }
        int n = current().selected.size();
        title.setText(n == 0 ? "AURA EXPLORER" : n + " SELECTED");
        actions.removeAllViews();
        if (n > 0) {
            actions.addView(Ui.action(this, R.drawable.ic_copy, "Copy to " + (2 - active), v -> send(false)));
            actions.addView(Ui.action(this, R.drawable.ic_move, "Move to " + (2 - active), v -> send(true)));
            actions.addView(Ui.action(this, R.drawable.ic_delete, "Delete", v -> delete()));
            actions.addView(Ui.action(this, R.drawable.ic_archive, "Compress", v -> compress()));
            actions.addView(Ui.action(this, R.drawable.ic_more, "More", this::selectionMenu));
        } else if (!clipboard.isEmpty()) {
            actions.addView(Ui.action(this, R.drawable.ic_paste, "Paste " + clipboard.size() + " here", v -> paste()));
            actions.addView(Ui.action(this, R.drawable.ic_close, "Cancel", v -> { clipboard.clear(); update(); }));
        }
        actions.setVisibility(actions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        navigation.setVisibility(n > 0 ? View.GONE : View.VISIBLE);
    }

    @Override public void onBackPressed() {
        if (!current().selected.isEmpty()) current().clearSelection();
        else if (current().searching) current().refresh();
        else if (current().dir.equals(Environment.getExternalStorageDirectory()) || !current().up()) super.onBackPressed();
    }

    // ---------- menus ----------

    private void menu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        String[] names = {"Select all", "Sort by…", "Refresh", "Bookmark this folder", "Open this folder in other panel", "Settings"};
        for (int i = 0; i < names.length; i++) m.getMenu().add(0, i, i, names[i]);
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 0: current().selectAll(); break;
                case 1: sortDialog(); break;
                case 2: current().refresh(); break;
                case 3: bookmark(current().dir); break;
                case 4: other().open(current().dir); break;
                default: startActivity(new Intent(this, SettingsActivity.class));
            }
            return true;
        });
        m.show();
    }

    private void selectionMenu(View anchor) {
        List<File> sel = new ArrayList<>(current().selected);
        if (sel.isEmpty()) return;
        File first = sel.get(0);
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 0, 0, "Cut");
        m.getMenu().add(0, 1, 1, "Copy");
        m.getMenu().add(0, 2, 2, "Select all");
        if (sel.size() == 1) {
            m.getMenu().add(0, 3, 3, "Rename");
            m.getMenu().add(0, 4, 4, "Details");
            if (Ui.isArchive(first)) m.getMenu().add(0, 5, 5, "Extract");
            if (!first.isDirectory()) {
                m.getMenu().add(0, 6, 6, "Open with…");
                m.getMenu().add(0, 7, 7, "Edit as text");
            }
        }
        m.getMenu().add(0, 8, 8, "Share");
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 0: case 1:
                    clipboard.clear();
                    clipboard.addAll(sel);
                    clipboardMove = item.getItemId() == 0;
                    current().clearSelection();
                    break;
                case 2: current().selectAll(); break;
                case 3: rename(first); break;
                case 4: details(first); break;
                case 5: extract(first); break;
                case 6: external(first, "*/*"); break;
                case 7: edit(first); break;
                default: share(sel);
            }
            return true;
        });
        m.show();
    }

    private void sortDialog() {
        new AlertDialog.Builder(this).setTitle("Sort by")
                .setSingleChoiceItems(new String[]{"Name", "Newest", "Largest", "Type"}, Ui.prefs(this).getInt("sort", 0), (d, w) -> {
                    Ui.prefs(this).edit().putInt("sort", w).apply();
                    for (Panel p : panels) p.refresh();
                    d.dismiss();
                }).show();
    }

    private void bookmark(File f) {
        java.util.Set<String> set = new java.util.HashSet<>(Ui.prefs(this).getStringSet("bookmarks", new java.util.HashSet<>()));
        boolean added = set.add(f.getPath());
        if (!added) set.remove(f.getPath());
        Ui.prefs(this).edit().putStringSet("bookmarks", set).apply();
        toast(added ? "Bookmarked" : "Bookmark removed");
    }

    private File trashDir() { return new File(Environment.getExternalStorageDirectory(), ".AuraTrash"); }

    private void places() {
        List<String> names = new ArrayList<>();
        List<File> dirs = new ArrayList<>();
        File home = Environment.getExternalStorageDirectory();
        names.add("Internal storage   (" + Ui.size(home.getFreeSpace()) + " free)");
        dirs.add(home);
        for (File f : getExternalFilesDirs(null)) {
            if (f == null) continue;
            int i = f.getPath().indexOf("/Android/");
            if (i < 0) continue;
            File volume = new File(f.getPath().substring(0, i));
            if (!volume.equals(home)) {
                names.add("SD card / USB  " + volume.getName() + "   (" + Ui.size(volume.getFreeSpace()) + " free)");
                dirs.add(volume);
            }
        }
        for (String s : new String[]{"Download", "DCIM", "Pictures", "Music", "Movies", "Documents"}) {
            File f = new File(home, s);
            if (f.isDirectory()) { names.add(s); dirs.add(f); }
        }
        for (String s : Ui.prefs(this).getStringSet("bookmarks", new java.util.HashSet<>())) {
            File f = new File(s);
            if (f.isDirectory()) { names.add("★  " + f.getName()); dirs.add(f); }
        }
        if (trashDir().isDirectory()) { names.add("Trash"); dirs.add(trashDir()); }
        new AlertDialog.Builder(this).setTitle("Places")
                .setItems(names.toArray(new String[0]), (d, w) -> current().open(dirs.get(w))).show();
    }

    private void search() {
        Ui.prompt(this, "Search in this folder", "", false, q -> { if (!q.trim().isEmpty()) current().search(q.trim()); });
    }

    // ---------- operations ----------

    private interface Job { void run(AtomicBoolean cancel, FileOps.Progress p) throws Exception; }

    private void run(String name, Job job) {
        if (busy) return;
        busy = true;
        AtomicBoolean cancel = new AtomicBoolean();
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 16), Ui.dp(this, 24), 0);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        TextView file = Ui.label(this, "", 12, Ui.subtext);
        file.setSingleLine();
        box.addView(bar);
        box.addView(file);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(name).setView(box)
                .setCancelable(false).setNegativeButton("Cancel", null).show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> { cancel.set(true); file.setText("Cancelling…"); });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final long[] last = {0};
        worker.execute(() -> {
            String error = null;
            try {
                job.run(cancel, n -> {
                    long now = System.currentTimeMillis();
                    if (now - last[0] < 100) return;
                    last[0] = now;
                    main.post(() -> file.setText(n));
                });
            } catch (Throwable e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String message = error;
            main.post(() -> {
                busy = false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (isDestroyed()) return;
                dialog.dismiss();
                for (Panel p : panels) { p.selected.clear(); p.refresh(); }
                if (message == null) toast("Done");
                else new AlertDialog.Builder(this).setTitle("Not completed").setMessage(message).setPositiveButton("OK", null).show();
            });
        });
    }

    private void transfer(List<File> files, File dest, boolean move) {
        boolean clash = false;
        for (File f : files) if (new File(dest, f.getName()).exists()) clash = true;
        if (!clash) { doTransfer(files, dest, move, FileOps.KEEP_BOTH); return; }
        new AlertDialog.Builder(this).setTitle("Some names already exist")
                .setItems(new String[]{"Keep both", "Replace existing", "Skip existing"}, (d, w) -> doTransfer(files, dest, move, w))
                .setNegativeButton("Cancel", null).show();
    }

    private void doTransfer(List<File> files, File dest, boolean move, int conflict) {
        run(move ? "Moving" : "Copying", (cancel, p) -> {
            for (File f : files) FileOps.transfer(f, dest, move, conflict, cancel, p);
        });
    }

    private void send(boolean move) {
        List<File> files = new ArrayList<>(current().selected);
        File dest = other().dir;
        new AlertDialog.Builder(this).setTitle((move ? "Move " : "Copy ") + files.size() + " to panel " + (2 - active))
                .setMessage(dest.getPath())
                .setPositiveButton(move ? "Move" : "Copy", (d, w) -> transfer(files, dest, move))
                .setNegativeButton("Cancel", null).show();
    }

    private void paste() {
        List<File> files = new ArrayList<>(clipboard);
        boolean move = clipboardMove;
        clipboard.clear();
        update();
        transfer(files, current().dir, move);
    }

    private void delete() {
        List<File> files = new ArrayList<>(current().selected);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Delete " + files.size() + " item(s)?")
                .setMessage(files.size() == 1 ? files.get(0).getName() : "Trash keeps them recoverable. Permanent delete cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Delete forever", (d, w) -> run("Deleting", (cancel, p) -> {
                    for (File f : files) FileOps.delete(f, cancel, p);
                }));
        String home = Environment.getExternalStorageDirectory().getPath() + "/";
        boolean canTrash = true;
        for (File f : files) if (!f.getPath().startsWith(home) || f.getPath().startsWith(trashDir().getPath())) canTrash = false;
        if (canTrash) b.setPositiveButton("To Trash", (d, w) -> run("Moving to Trash", (cancel, p) -> {
            File trash = trashDir();
            if (!trash.isDirectory() && !trash.mkdirs()) throw new java.io.IOException("Cannot create Trash");
            for (File f : files) FileOps.transfer(f, trash, true, FileOps.KEEP_BOTH, cancel, p);
        }));
        b.show();
    }

    private static boolean validName(String n) {
        return !n.isEmpty() && !n.contains("/") && !n.equals(".") && !n.equals("..");
    }

    private void rename(File f) {
        Ui.prompt(this, "Rename", f.getName(), false, n -> {
            File to = new File(f.getParentFile(), n.trim());
            if (!validName(n.trim())) toast("Invalid name");
            else if (to.exists() && !n.trim().equalsIgnoreCase(f.getName())) toast("That name already exists");
            else if (!f.renameTo(to)) toast("Could not rename");
            current().selected.clear();
            current().refresh();
        });
    }

    private void create() {
        new AlertDialog.Builder(this).setTitle("New").setItems(new String[]{"Folder", "Text file"}, (d, w) ->
                Ui.prompt(this, w == 0 ? "Folder name" : "File name", w == 0 ? "" : "note.txt", false, n -> {
                    File f = new File(current().dir, n.trim());
                    boolean ok = false;
                    if (validName(n.trim()) && !f.exists()) {
                        try { ok = w == 0 ? f.mkdir() : f.createNewFile(); } catch (java.io.IOException ignored) { }
                    }
                    if (!ok) toast("Could not create it");
                    current().refresh();
                })).show();
    }

    private void compress() {
        List<File> files = new ArrayList<>(current().selected);
        String base = files.size() == 1 ? files.get(0).getName() : current().dir.getName();
        Ui.prompt(this, "ZIP name", base + ".zip", false, name ->
                Ui.prompt(this, "Password (leave empty for none)", "", true, password -> {
                    String n = name.trim();
                    if (!validName(n)) { toast("Invalid name"); return; }
                    if (!n.toLowerCase().endsWith(".zip")) n += ".zip";
                    File out = FileOps.unique(new File(current().dir, n));
                    run("Compressing", (cancel, p) -> Archives.zip(files, out, password, cancel, p));
                }));
    }

    private void extract(File archive) {
        String n = archive.getName();
        int dot = n.lastIndexOf('.');
        String folder = dot > 0 ? n.substring(0, dot) : n + " files";
        new AlertDialog.Builder(this).setTitle("Extract " + n)
                .setItems(new String[]{"Here, into \"" + folder + "\"", "Into the other panel"}, (d, w) -> {
                    File parent = w == 0 ? archive.getParentFile() : other().dir;
                    Ui.prompt(this, "Password (leave empty if none)", "", true, password -> {
                        File dest = FileOps.unique(new File(parent, folder));
                        run("Extracting", (cancel, p) -> Archives.extract(archive, dest, password, cancel, p));
                    });
                }).show();
    }

    private void details(File f) {
        run("Calculating", (cancel, p) -> {
            long[] t = new long[3];
            measure(f, t, cancel);
            String text = f.getPath() + "\n\nSize: " + Ui.size(t[0]) + (f.isDirectory() ? "\nFiles: " + t[1] + "\nFolders: " + (t[2] - 1) : "")
                    + "\nModified: " + android.text.format.DateFormat.format("dd MMM yyyy HH:mm", f.lastModified());
            main.post(() -> new AlertDialog.Builder(this).setTitle(f.getName()).setMessage(text).setPositiveButton("OK", null).show());
        });
    }

    private static void measure(File f, long[] t, AtomicBoolean cancel) throws java.io.IOException {
        FileOps.check(cancel);
        if (f.isDirectory()) {
            t[2]++;
            File[] c = f.listFiles();
            if (c != null && !java.nio.file.Files.isSymbolicLink(f.toPath())) for (File x : c) measure(x, t, cancel);
        } else {
            t[0] += f.length();
            t[1]++;
        }
    }

    // ---------- opening ----------

    @Override public void openFile(File f) {
        if (Ui.isArchive(f)) extract(f);
        else if (Ui.isText(f) && f.length() <= EditorActivity.LIMIT) edit(f);
        else external(f, mime(f));
    }

    private void edit(File f) {
        startActivity(new Intent(this, EditorActivity.class).putExtra("path", f.getPath()));
    }

    private static String mime(File f) {
        if (Ui.ext(f).equals("apk")) return "application/vnd.android.package-archive";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Ui.ext(f));
        return m == null ? "*/*" : m;
    }

    private Uri uri(File f) {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", f);
    }

    private void external(File f, String type) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Open with"));
        } catch (Exception e) {
            toast("No app can open this file");
        }
    }

    private void share(List<File> files) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : files) if (f.isFile()) uris.add(uri(f));
        if (uris.isEmpty()) { toast("Folders cannot be shared. Compress them first."); return; }
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
