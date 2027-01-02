package com.atlascompany.aura;

import android.content.ClipData;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** One file panel. */
final class Panel {
    interface Host {
        void openFile(File f);
        void panelChanged(Panel p);
        void openInOther(File folder);
        boolean onDrag(Panel target, DragEvent e);
        void zoom(int by);
        void sortFor(Panel p);
        void toggleView();
        void closePanel(Panel p);
        void showInFolder(File f);
    }

    /** What travels with a drag and drop gesture. */
    static final class Drag {
        final Panel source; final List<File> files;
        Drag(Panel source, List<File> files) { this.source = source; this.files = files; }
    }

    private static final class Item {
        File file; boolean dir, pinned; long size, modified; int count; String snippet;
    }

    static final Map<String, Long> FOLDER_SIZES = new ConcurrentHashMap<>();
    /** Measuring folders must never slow down scrolling. */
    private static final ExecutorService SIZER = Executors.newFixedThreadPool(2, r -> new Thread(() -> {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        r.run();
    }));

    final LinearLayout view;
    final FrameLayout frame;
    final RecyclerView list;
    final Set<File> selected = new LinkedHashSet<>();
    File dir;
    boolean searching;
    /** Selecting by tapping, switched on from the toolbar. */
    boolean picking;
    final int color;
    private final SwipeRefreshLayout swipe;

    private final Context ctx;
    private final Host host;
    private final LinearLayout crumbs;
    private final HorizontalScrollView crumbScroll;
    private final TextView empty, stats, sortChip;
    private final ImageView viewChip;
    /** Names to point out for a moment after a copy or a move. */
    private final Set<String> flashing = new java.util.HashSet<>();
    private boolean flashScroll;
    private final Adapter adapter = new Adapter();
    private final List<Item> items = new ArrayList<>();
    private final Map<String, Integer> scroll = new HashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger();
    private LinearLayoutManager layout;
    private boolean grid;
    /** The view size the list is laid out for; search results are always a list, which shows where each file is. */
    private int shapedZoom = -1;
    private boolean shapedForSearch;
    private int zoom = 1;

    // Long press, then slide: sweeping selects a range, pulling sideways drags the files away.
    private boolean sweeping;
    private int anchor = -1;
    private Set<File> before = new LinkedHashSet<>();
    private float pressX, pressY, fingerY;
    private File hover, reveal;

    Panel(Context c, Host host, File start, int number) {
        this.ctx = c;
        this.color = Ui.panel(number);
        this.host = host;
        this.dir = start;
        view = Ui.column(c);

        crumbScroll = new HorizontalScrollView(c);
        crumbScroll.setHorizontalScrollBarEnabled(false);
        crumbs = Ui.row(c);
        crumbs.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 16), 0);
        crumbScroll.addView(crumbs);
        view.addView(crumbScroll, new LinearLayout.LayoutParams(-1, Ui.dp(c, 36)));

        // Each panel is its own workspace: its number and color, what it holds, and how it is shown.
        LinearLayout info = Ui.row(c);
        info.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 8), Ui.dp(c, 2));
        TextView badge = Ui.medium(c, String.valueOf(number + 1), 11, Ui.on(color));
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(Ui.round(c, color, 0, 6));
        info.addView(badge, new LinearLayout.LayoutParams(Ui.dp(c, 19), Ui.dp(c, 19)));
        stats = Ui.label(c, "", 11.5f, Ui.subtext);
        stats.setSingleLine();
        stats.setEllipsize(TextUtils.TruncateAt.END);
        stats.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 4), 0);
        info.addView(stats, new LinearLayout.LayoutParams(0, -2, 1));
        sortChip = Ui.medium(c, "", 11.5f, color);
        sortChip.setGravity(Gravity.CENTER);
        sortChip.setSingleLine();
        sortChip.setContentDescription(L.t("Sort by"));
        sortChip.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        Ui.ripple(sortChip, false);
        sortChip.setOnClickListener(v -> host.sortFor(this));
        info.addView(sortChip, new LinearLayout.LayoutParams(-2, Ui.dp(c, 30)));
        viewChip = Ui.iconButton(c, R.drawable.ic_grid, "Change view", v -> host.toggleView());
        small(viewChip);
        info.addView(viewChip);
        if (Ui.panelCount(c) > 2) {
            ImageView close = Ui.iconButton(c, R.drawable.ic_close, "Close panel", v -> host.closePanel(this));
            small(close);
            info.addView(close);
        }
        view.addView(info, new LinearLayout.LayoutParams(-1, Ui.dp(c, 32)));

        frame = new FrameLayout(c);
        list = new RecyclerView(c);
        list.setContentDescription("Files " + (number + 1));
        list.setAdapter(adapter);
        list.setItemAnimator(null);
        list.setVerticalScrollBarEnabled(true);
        list.setItemViewCacheSize(24);
        list.setHasFixedSize(true);
        list.setClipToPadding(false);
        list.setPadding(Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 8));
        applyLayout();
        gestures();
        swipe = new SwipeRefreshLayout(c);
        swipe.setColorSchemeColors(color);
        swipe.setProgressBackgroundColorSchemeColor(Ui.raised);
        swipe.addView(list, new ViewGroup.LayoutParams(-1, -1));
        swipe.setOnRefreshListener(this::reload);
        frame.addView(swipe, new FrameLayout.LayoutParams(-1, -1));
        empty = Ui.label(c, "", 14, Ui.subtext);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Ui.dp(c, 32), 0, Ui.dp(c, 32), Ui.dp(c, 32));
        frame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        frame.setOnDragListener((v, e) -> host.onDrag(this, e));
        view.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void small(ImageView v) {
        v.setColorFilter(Ui.subtext);
        int p = Ui.dp(ctx, 7);
        v.setPadding(p, p, p, p);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(ctx, 32), Ui.dp(ctx, 30)));
    }

    /** Highlights these names after the next reading of the folder. */
    void flash(java.util.Collection<String> names) {
        flashing.clear();
        flashing.addAll(names);
        flashScroll = true;
        refresh();
        main.postDelayed(() -> {
            flashing.clear();
            adapter.notifyItemRangeChanged(0, items.size());
        }, 2600);
    }

    private void describe() {
        String[] names = {"Name", "Newest", "Largest", "Type"};
        sortChip.setText(L.t(names[Math.max(0, Math.min(3, sortMode(ctx, dir)))]) + " ▾");
        viewChip.setImageResource(grid ? R.drawable.ic_list : R.drawable.ic_grid);
        if (searching) {
            stats.setText(L.f(items.size() == 1 ? "%d result" : "%d results", items.size()));
            return;
        }
        int folders = 0;
        long bytes = 0;
        for (Item i : items) {
            if (i.dir) folders++;
            else bytes += i.size;
        }
        int files = items.size() - folders;
        stats.setText(L.f(folders == 1 ? "%d folder" : "%d folders", folders) + "  ·  "
                + L.f(files == 1 ? "%d file" : "%d files", files) + (bytes > 0 ? "  ·  " + Ui.size(bytes) : ""));
    }

    void applyLayout() {
        // Coming back to search results must leave them where they were.
        if (searching) {
            dropGone();
            return;
        }
        int keep = layout == null ? 0 : layout.findFirstVisibleItemPosition();
        shape();
        if (keep > 0) layout.scrollToPosition(keep);
        if (viewChip != null) describe();
    }

    /** Takes out of the results what has since been moved or deleted. */
    void dropGone() {
        if (!searching || !items.removeIf(i -> !i.file.exists())) return;
        selected.removeIf(f -> !f.exists());
        adapter.notifyDataSetChanged();
        describe();
    }

    /** Takes one result out, once the other device says it is gone. */
    void forget(File gone) {
        if (!searching || !items.removeIf(i -> i.file.equals(gone))) return;
        selected.remove(gone);
        adapter.notifyDataSetChanged();
        describe();
        host.panelChanged(this);
    }

    private void shape() {
        zoom = Ui.zoom(ctx);
        grid = !searching && zoom >= 2;
        shapedZoom = zoom;
        shapedForSearch = searching;
        float width = ctx.getResources().getConfiguration().screenWidthDp;
        float cell = zoom == 2 ? 92 : zoom == 3 ? 118 : 170;
        int least = zoom == 2 ? 4 : zoom == 3 ? 3 : 2;
        // Side by side, each panel only has its share of the screen.
        android.content.res.Configuration conf = ctx.getResources().getConfiguration();
        if (conf.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE || conf.smallestScreenWidthDp >= 600) {
            width = (width - 68) / Ui.panelCount(ctx);
            least = zoom == 4 ? 1 : 2;
        }
        int columns = Math.max(least, (int) (width / cell));
        int side = Ui.dp(ctx, grid ? 10 : 6);
        list.setPadding(side, Ui.dp(ctx, 2), side, Ui.dp(ctx, 8));
        layout = grid ? new GridLayoutManager(ctx, columns) : new LinearLayoutManager(ctx);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
    }

    /** Grows the whole list into place after its size changed. */
    void pulse(boolean bigger) {
        float from = bigger ? 0.9f : 1.08f;
        list.setScaleX(from);
        list.setScaleY(from);
        list.setAlpha(0.3f);
        list.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    private void gestures() {
        ScaleGestureDetector pinch = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            private float total = 1f;
            private boolean done;

            @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                total = 1f;
                done = false;
                return true;
            }

            // One step for each pinch, like a photo gallery.
            @Override public boolean onScale(ScaleGestureDetector d) {
                total *= d.getScaleFactor();
                if (!done && (total > 1.2f || total < 0.83f)) {
                    done = true;
                    host.zoom(total > 1 ? 1 : -1);
                }
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            private boolean pinching;
            private final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();

            @Override public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    pinching = false;
                    sweeping = false;
                    pressX = e.getX();
                    pressY = e.getY();
                    rv.removeCallbacks(carry);
                    // The pager behind only gets the finger once the movement is clearly sideways.
                    rv.getParent().requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_MOVE && !sweeping && !pinching) {
                    float dx = Math.abs(e.getX() - pressX), dy = Math.abs(e.getY() - pressY);
                    if (dx > slop && dx > dy * 1.7f) rv.getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (e.getPointerCount() > 1) {
                    pinching = true;
                    sweeping = false;
                    rv.getParent().requestDisallowInterceptTouchEvent(true);
                }
                pinch.onTouchEvent(e);
                if (pinching) return true;
                if (sweeping && action == MotionEvent.ACTION_MOVE) return true;
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    sweeping = false;
                    rv.removeCallbacks(carry);
                }
                return false;
            }

            @Override public void onTouchEvent(RecyclerView rv, MotionEvent e) {
                if (pinching) {
                    pinch.onTouchEvent(e);
                    return;
                }
                if (!sweeping) return;
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) sweep(e.getX(), e.getY());
                else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    sweeping = false;
                    rv.removeCallbacks(carry);
                }
            }
        });
    }

    private void sweep(float x, float y) {
        float dx = Math.abs(x - pressX), dy = Math.abs(y - pressY);
        // Once the finger travels, this is a selection, not a pick-up.
        if (Math.max(dx, dy) > 2 * ViewConfiguration.get(ctx).getScaledTouchSlop()) list.removeCallbacks(carry);
        int p = positionAt(x, y);
        // Pulled sideways in a list, or up over the folder tabs: the files are being carried somewhere.
        boolean aside = !grid && dx > Ui.dp(ctx, 40) && dx > dy;
        boolean overTabs = y < -Ui.dp(ctx, 40) && !list.canScrollVertically(-1);
        if (aside || overTabs) {
            sweeping = false;
            // Started after this touch event has been handled, from the list itself.
            list.post(() -> {
                View row = layout.findViewByPosition(anchor);
                startDrag(row != null ? row : list);
            });
            return;
        }
        fingerY = y;
        list.removeCallbacks(edgeScroll);
        list.post(edgeScroll);
        select(p);
    }

    /** Still holding after the long press: the files come loose and can be carried to another panel. */
    private final Runnable carry = new Runnable() {
        @Override public void run() {
            if (!sweeping || layout == null) return;
            sweeping = false;
            list.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            View row = layout.findViewByPosition(anchor);
            startDrag(row != null ? row : list);
        }
    };

    private final Runnable edgeScroll = new Runnable() {
        @Override public void run() {
            if (!sweeping) return;
            int edge = Ui.dp(ctx, 56);
            int by = fingerY < edge ? -Ui.dp(ctx, 9) : fingerY > list.getHeight() - edge ? Ui.dp(ctx, 9) : 0;
            if (by == 0 || !list.canScrollVertically(by)) return;
            list.scrollBy(0, by);
            select(positionAt(list.getWidth() / 2f, fingerY));
            list.postDelayed(this, 16);
        }
    };

    private int positionAt(float x, float y) {
        View child = list.findChildViewUnder(x, y);
        return child == null ? -1 : list.getChildAdapterPosition(child);
    }

    /** Selects everything between where the finger started and where it is now. */
    private void select(int to) {
        if (anchor < 0 || to < 0 || to >= items.size()) return;
        Set<File> now = new LinkedHashSet<>(before);
        for (int i = Math.min(anchor, to); i <= Math.max(anchor, to) && i < items.size(); i++) now.add(items.get(i).file);
        if (now.equals(selected)) return;
        selected.clear();
        selected.addAll(now);
        adapter.notifyItemRangeChanged(0, items.size());
        list.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        host.panelChanged(this);
    }

    // ---------- navigation ----------

    /** How far down each folder was, so a screen made again shows the same files. */
    Map<String, Integer> places() {
        int first = searching || layout == null ? -1 : layout.findFirstVisibleItemPosition();
        if (first >= 0) scroll.put(dir.getPath(), first);
        return scroll;
    }

    void places(Map<String, Integer> seen) { scroll.putAll(seen); }

    void open(File target) {
        scroll.put(dir.getPath(), layout.findFirstVisibleItemPosition());
        boolean deeper = target.getPath().startsWith(dir.getPath() + "/");
        boolean changed = !target.equals(dir);
        dir = target;
        selected.clear();
        picking = false;
        load(changed ? (deeper ? 1 : -1) : 0, false);
    }

    /** Opens the folder containing a file and highlights it. */
    void reveal(File f) {
        reveal = f;
        if (f.getParentFile() != null) open(f.getParentFile());
    }

    /** True when this folder has a parent the app can show. */
    boolean canUp() {
        File parent = dir.getParentFile();
        return !dir.equals(Places.home()) && parent != null && parent.canRead();
    }

    /** Returns false when there is nowhere left to go up to. */
    boolean up() {
        if (searching) { refresh(); return true; }
        File parent = dir.getParentFile();
        if (parent == null || !parent.canRead()) return false;
        open(parent);
        return true;
    }

    void refresh() { load(0, true); }

    /** Pulling down reads the folder again, sizes included. */
    private void reload() {
        if (searching) {
            swipe.setRefreshing(false);
            return;
        }
        String below = dir.getPath() + "/";
        FOLDER_SIZES.keySet().removeIf(k -> k.startsWith(below));
        load(0, true);
    }

    private void buildCrumbs() {
        crumbs.removeAllViews();
        List<File> chain = new ArrayList<>();
        File volume = Places.home();
        for (File v : Places.volumes(ctx)) if (dir.getPath().startsWith(v.getPath())) volume = v;
        for (File f = dir; f != null; f = f.getParentFile()) {
            chain.add(0, f);
            if (f.equals(volume)) break;
        }
        if (canUp()) {
            ImageView back = Ui.iconButton(ctx, R.drawable.ic_back, "Up one folder", v -> up());
            back.setColorFilter(color);
            int p = Ui.dp(ctx, 8);
            back.setPadding(p, p, p, p);
            crumbs.addView(back, new LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34)));
        }
        for (int i = 0; i < chain.size(); i++) {
            File f = chain.get(i);
            boolean last = i == chain.size() - 1;
            String name = f.equals(Places.home()) ? L.t("Internal") : f.getName().isEmpty() ? "/" : f.getName();
            if (i > 0) crumbs.addView(Ui.label(ctx, "›", 14, Ui.alpha(Ui.subtext, 0xA0)));
            TextView part = last ? Ui.medium(ctx, name, 13, Ui.text) : Ui.label(ctx, name, 13, Ui.subtext);
            part.setSingleLine();
            part.setGravity(Gravity.CENTER_VERTICAL);
            part.setPadding(Ui.dp(ctx, last ? 11 : 6), 0, Ui.dp(ctx, last ? 11 : 6), 0);
            if (last) part.setTextColor(color);
            Ui.ripple(part, false);
            part.setOnClickListener(v -> open(f));
            part.setOnLongClickListener(v -> { host.openInOther(f); return true; });
            crumbs.addView(part, new LinearLayout.LayoutParams(-2, Ui.dp(ctx, 36)));
        }
        crumbScroll.post(() -> crumbScroll.fullScroll(View.FOCUS_RIGHT));
    }

    private void load(int direction, boolean keepPosition) {
        searching = false;
        if (layout != null && (shapedForSearch || shapedZoom != Ui.zoom(ctx))) shape();
        final File target = dir;
        final int gen = generation.incrementAndGet();
        final boolean hidden = Ui.prefs(ctx).getBoolean("hidden", false);
        final int sort = sortMode(ctx, target);
        final Set<String> pins = new java.util.HashSet<>(Places.pins(ctx));
        buildCrumbs();
        io.execute(() -> {
            File[] files = target.listFiles();
            List<Item> out = new ArrayList<>();
            if (files != null) for (File f : files) {
                if (!hidden && (f.getName().startsWith(".") || f.getName().equalsIgnoreCase(FolderIcons.SETTINGS)) && !target.equals(Places.trash())) continue;
                Item i = item(f);
                i.pinned = pins.contains(f.getPath());
                out.add(i);
            }
            sort(out, sort);
            main.post(() -> {
                if (gen != generation.get()) return;
                int keep = layout.findFirstVisibleItemPosition();
                View first = layout.findViewByPosition(keep);
                int offset = first == null ? 0 : first.getTop() - list.getPaddingTop();
                swipe.setRefreshing(false);
                if (Remote.is(target)) {
                    Set<File> present = new java.util.HashSet<>();
                    for (Item i : out) present.add(i.file);
                    selected.removeIf(f -> !present.contains(f));
                } else selected.removeIf(f -> !f.exists());
                String away = null;
                if (files == null && Remote.is(target)) {
                    String device = Remote.of(target).device;
                    away = Devices.expected(device) ? L.f("Waiting for %s to come back…", Devices.name(device))
                            : L.t("The other device is not connected");
                }
                show(out, away != null ? away : L.t(files == null ? "Android does not allow access to this folder" : "Empty folder"));
                if (keepPosition && keep >= 0) layout.scrollToPositionWithOffset(keep, offset);
                else {
                    Integer pos = scroll.get(target.getPath());
                    layout.scrollToPositionWithOffset(pos == null || pos < 0 || direction > 0 ? 0 : pos, 0);
                }
                if (reveal != null) {
                    for (int i = 0; i < items.size(); i++)
                        if (items.get(i).file.equals(reveal)) layout.scrollToPositionWithOffset(i, Ui.dp(ctx, 80));
                    hover = reveal;
                    reveal = null;
                    adapter.notifyDataSetChanged();
                    main.postDelayed(() -> setHover(null), 1600);
                }
                if (flashScroll) {
                    flashScroll = false;
                    for (int i = 0; i < items.size(); i++)
                        if (flashing.contains(items.get(i).file.getName())) {
                            layout.scrollToPositionWithOffset(i, Ui.dp(ctx, 80));
                            break;
                        }
                }
                if (direction != 0 && Ui.animations(ctx)) {
                    list.setAlpha(0f);
                    list.setTranslationX(direction * Ui.dp(ctx, 16));
                    list.animate().alpha(1f).translationX(0).setDuration(140).setInterpolator(new DecelerateInterpolator(2f)).start();
                }
                if (!Remote.is(target) && Ui.prefs(ctx).getBoolean("folder_sizes", true)) measureFolders(out, gen);
            });
        });
    }

    private void measureFolders(List<Item> loaded, int gen) {
        AtomicBoolean stale = new AtomicBoolean();
        for (Item i : loaded) {
            if (!i.dir || FOLDER_SIZES.containsKey(i.file.getPath())) continue;
            SIZER.execute(() -> {
                if (gen != generation.get()) return;
                long size = FileOps.sizeOf(i.file, stale);
                FOLDER_SIZES.put(i.file.getPath(), size);
                main.post(() -> {
                    if (gen != generation.get()) return;
                    int at = items.indexOf(i);
                    if (at >= 0) adapter.notifyItemChanged(at);
                });
            });
        }
    }

    /** The order chosen for this folder, or else the one for everything. */
    static int sortMode(Context c, File folder) {
        return Ui.prefs(c).getInt("sort:" + folder.getPath(), Ui.prefs(c).getInt("sort", 0));
    }

    /** kind 0 means everything, otherwise one of the Ui kinds; since 0 means any date. Results appear as they are found. */
    void search(String typed, int kind, long since, boolean inside) {
        searching = true;
        if (!shapedForSearch) shape();
        selected.clear();
        picking = false;
        swipe.setRefreshing(false);
        final Query query = new Query(typed, System.currentTimeMillis());
        final File root = dir;
        final int gen = generation.incrementAndGet();
        if (query.isEmpty() && kind == 0 && since == 0) {
            show(new ArrayList<>(), L.t("Type a name, a date (2024, today) or a size (>10mb)"));
            return;
        }
        show(new ArrayList<>(), L.t("Searching…"));
        io.execute(() -> find(root, query, kind, since, inside && query.word() != null, gen));
    }

    /** Looks level by level, so what is close to the current folder shows up first. */
    private void find(File root, Query query, int kind, long since, boolean inside, int gen) {
        ArrayDeque<File> waiting = new ArrayDeque<>();
        waiting.add(root);
        List<Item> fresh = new ArrayList<>();
        long sent = SystemClock.uptimeMillis();
        int total = 0;
        while (!waiting.isEmpty() && total < 1000) {
            File[] files = waiting.poll().listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (gen != generation.get() || total >= 1000) break;
                if (f.getName().startsWith(".")) continue;
                boolean folder = f.isDirectory();
                if (folder && !Files.isSymbolicLink(f.toPath())) waiting.add(f);
                if (kind != 0 && (folder || Ui.kind(f) != kind)) continue;
                long modified = f.lastModified();
                long length = folder ? -1 : f.length();
                if (modified < since) continue;
                String snippet = null;
                if (!query.matches(f.getName(), length, modified)) {
                    if (!inside || folder || Remote.is(f) || !query.couldMatch(length, modified)) continue;
                    String text = Contents.read(f);
                    if (text == null || !query.matches(f.getName(), length, modified, text.toLowerCase(java.util.Locale.ROOT))) continue;
                    snippet = Contents.around(text, query.word());
                }
                Item match = item(f);
                match.snippet = snippet;
                fresh.add(match);
                total++;
            }
            if (gen != generation.get()) return;
            if (!fresh.isEmpty() && SystemClock.uptimeMillis() - sent > 150) {
                add(fresh, gen);
                fresh = new ArrayList<>();
                sent = SystemClock.uptimeMillis();
            }
        }
        add(fresh, gen);
        main.post(() -> {
            if (gen == generation.get() && items.isEmpty()) show(new ArrayList<>(), L.t("Nothing found"));
        });
    }

    private void add(List<Item> found, int gen) {
        if (found.isEmpty()) return;
        main.post(() -> {
            if (gen != generation.get()) return;
            empty.setText("");
            empty.setCompoundDrawables(null, null, null, null);
            int at = items.size();
            items.addAll(found);
            adapter.notifyItemRangeInserted(at, found.size());
            describe();
            host.panelChanged(this);
        });
    }

    private static Item item(File f) {
        Item i = new Item();
        i.file = f;
        i.dir = f.isDirectory();
        i.modified = f.lastModified();
        if (i.dir && !Remote.is(f)) {
            String[] n = f.list();
            i.count = n == null ? 0 : n.length;
        } else if (!i.dir) i.size = f.length();
        return i;
    }

    private static long weight(Item i) {
        if (!i.dir) return i.size;
        Long s = FOLDER_SIZES.get(i.file.getPath());
        return s == null ? 0 : s;
    }

    private static void sort(List<Item> list, int mode) {
        Comparator<Item> byName = (a, b) -> a.file.getName().compareToIgnoreCase(b.file.getName());
        Comparator<Item> c = byName;
        if (mode == 1) c = (a, b) -> Long.compare(b.modified, a.modified);
        else if (mode == 2) c = (a, b) -> Long.compare(weight(b), weight(a));
        else if (mode == 3) c = Comparator.<Item, String>comparing(i -> Ui.ext(i.file)).thenComparing(byName);
        Comparator<Item> pinned = (a, b) -> Boolean.compare(b.pinned, a.pinned);
        Comparator<Item> folders = (a, b) -> Boolean.compare(b.dir, a.dir);
        Collections.sort(list, pinned.thenComparing(folders).thenComparing(c));
    }

    private void show(List<Item> out, String emptyText) {
        // Rows that are still the same ones are redrawn in place, so a finger already holding one keeps it.
        boolean same = !out.isEmpty() && out.size() == items.size();
        for (int i = 0; same && i < out.size(); i++) same = out.get(i).file.equals(items.get(i).file) && out.get(i).dir == items.get(i).dir;
        items.clear();
        items.addAll(out);
        empty.setText(out.isEmpty() ? emptyText : "");
        Drawable picture = null;
        if (out.isEmpty()) {
            picture = FileIcon.folder("", color, false, color);
            picture.setBounds(0, 0, Ui.dp(ctx, 96), Ui.dp(ctx, 96));
            picture.setAlpha(150);
        }
        empty.setCompoundDrawables(null, picture, null, null);
        if (same) adapter.notifyItemRangeChanged(0, items.size());
        else adapter.notifyDataSetChanged();
        describe();
        host.panelChanged(this);
    }

    // ---------- selection ----------

    boolean selecting() { return picking || !selected.isEmpty(); }

    boolean allSelected() { return !items.isEmpty() && selected.size() >= items.size(); }

    void startPicking() {
        picking = true;
        host.panelChanged(this);
    }

    /** Selects everything, or nothing if everything already is. */
    void selectAll() {
        if (allSelected()) {
            picking = true;
            selected.clear();
        } else for (Item i : items) selected.add(i.file);
        adapter.notifyDataSetChanged();
        host.panelChanged(this);
    }

    void invertSelection() {
        picking = true;
        for (Item i : items) if (!selected.remove(i.file)) selected.add(i.file);
        adapter.notifyDataSetChanged();
        host.panelChanged(this);
    }

    void clearSelection() {
        if (!selecting()) return;
        picking = false;
        selected.clear();
        adapter.notifyDataSetChanged();
        host.panelChanged(this);
    }

    private void toggle(File f, int position) {
        if (!selected.remove(f)) selected.add(f);
        adapter.notifyItemChanged(position);
        host.panelChanged(this);
    }

    // ---------- drag and drop ----------

    /** The folder row under a point of the frame, or null. */
    File folderAt(float x, float y) {
        View child = list.findChildViewUnder(x - list.getTranslationX(), y);
        if (child == null) return null;
        int p = list.getChildAdapterPosition(child);
        return p >= 0 && p < items.size() && items.get(p).dir ? items.get(p).file : null;
    }

    void setHover(File f) {
        if (f == null ? hover == null : f.equals(hover)) return;
        File old = hover;
        hover = f;
        for (int i = 0; i < items.size(); i++) {
            File x = items.get(i).file;
            if (x.equals(old) || x.equals(f)) adapter.notifyItemChanged(i);
        }
    }

    /** What travels under the finger: the thing itself, its picture or its icon, nothing around it. */
    private void startDrag(View v) {
        List<File> files = new ArrayList<>(selected);
        if (files.isEmpty()) return;
        int count = files.size(), shown = Math.min(3, count);
        int art = Ui.dp(ctx, 92), step = Ui.dp(ctx, 9);
        int size = art + step * (shown - 1) + (count > 1 ? Ui.dp(ctx, 12) : 0);
        List<Bitmap> pictures = new ArrayList<>();
        List<Drawable> icons = new ArrayList<>();
        for (int i = 0; i < shown; i++) {
            File f = files.get(i);
            pictures.add(Thumbs.cached(f));
            Drawable icon = FileIcon.of(f, f.isDirectory(), color, false);
            icon.setBounds(0, 0, art, art);
            icons.add(icon);
        }
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(v) {
            @Override public void onProvideShadowMetrics(Point out, Point touch) {
                out.set(size, size);
                touch.set(size / 2, size - Ui.dp(ctx, 6));
            }

            @Override public void onDrawShadow(Canvas canvas) {
                // The first one lies on top of the others.
                for (int i = shown - 1; i >= 0; i--) {
                    canvas.save();
                    canvas.translate(step * i, step * (shown - 1 - i) + (count > 1 ? Ui.dp(ctx, 12) : 0));
                    Bitmap b = pictures.get(i);
                    if (b == null) icons.get(i).draw(canvas);
                    else {
                        // A square cut from the middle of the picture, with soft corners.
                        BitmapShader shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                        float scale = art / (float) Math.min(b.getWidth(), b.getHeight());
                        Matrix m = new Matrix();
                        m.setScale(scale, scale);
                        m.postTranslate((art - b.getWidth() * scale) / 2, (art - b.getHeight() * scale) / 2);
                        shader.setLocalMatrix(m);
                        paint.setShader(shader);
                        canvas.drawRoundRect(0, 0, art, art, Ui.dp(ctx, 10), Ui.dp(ctx, 10), paint);
                        paint.setShader(null);
                    }
                    canvas.restore();
                }
                if (count > 1) {
                    float r = Ui.dp(ctx, 12);
                    paint.setColor(color);
                    canvas.drawCircle(size - r, r, r, paint);
                    paint.setColor(Ui.on(color));
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTextSize(Ui.dp(ctx, 12));
                    canvas.drawText(count > 99 ? "99+" : String.valueOf(count), size - r, r + Ui.dp(ctx, 4), paint);
                }
            }
        };
        v.startDragAndDrop((ClipData) null, shadow, new Drag(this, files), View.DRAG_FLAG_OPAQUE);
    }

    // ---------- rows ----------

    private static final class Holder extends RecyclerView.ViewHolder {
        final ImageView icon, go;
        final TextView name, info;
        TextView when;

        Holder(View row, ImageView icon, TextView name, TextView info, ImageView go) {
            super(row);
            this.icon = icon; this.name = name; this.info = info; this.go = go;
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        private static final int FOUND = 5, DETAILS = 6;

        @Override public int getItemViewType(int position) { return searching ? FOUND : zoom < 2 && Ui.prefs(ctx).getBoolean("columns", false) ? DETAILS : zoom; }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
            boolean found = type == FOUND, details = type == DETAILS, cell = !found && !details && type >= 2, compact = type == 0 || details;
            LinearLayout row = cell ? Ui.column(ctx) : Ui.row(ctx);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
            row.setLayoutParams(lp);
            if (cell) {
                int gap = Ui.dp(ctx, 4);
                lp.setMargins(gap, gap, gap, gap);
                row.setMinimumHeight(Ui.dp(ctx, type == 4 ? 176 : type == 3 ? 134 : 110));
            }
            int v = Ui.dp(ctx, compact ? 3 : cell ? 6 : 6);
            row.setPadding(Ui.dp(ctx, cell ? 4 : 10), v, Ui.dp(ctx, cell ? 4 : 10), v);
            Ui.ripple(row, false);
            ImageView icon = new ImageView(ctx);
            int size = Ui.dp(ctx, type == 4 ? 112 : type == 3 ? 68 : type == 2 ? 50 : details ? 26 : compact ? 30 : 42);
            row.addView(icon, new LinearLayout.LayoutParams(size, size));
            LinearLayout texts = Ui.column(ctx);
            TextView name = cell ? Ui.medium(ctx, "", 12, Ui.text) : Ui.label(ctx, "", compact ? 13.5f : 15, Ui.text);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            name.setSingleLine();
            TextView info = Ui.label(ctx, "", cell ? 10 : 11.5f, Ui.subtext);
            info.setSingleLine();
            texts.addView(name);
            if (!details) texts.addView(info);
            TextView when = null;
            if (cell) {
                row.setGravity(Gravity.CENTER);
                name.setGravity(Gravity.CENTER);
                info.setGravity(Gravity.CENTER);
                texts.setPadding(0, Ui.dp(ctx, 4), 0, 0);
                row.addView(texts, new LinearLayout.LayoutParams(-1, -2));
            } else {
                texts.setPadding(Ui.dp(ctx, 12), 0, 0, 0);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            }
            if (details) {
                // Three columns: name, size and date.
                info.setGravity(android.view.Gravity.END);
                info.setTextSize(11.5f);
                when = Ui.label(ctx, "", 11.5f, Ui.subtext);
                when.setSingleLine();
                when.setGravity(android.view.Gravity.END);
                row.addView(info, new LinearLayout.LayoutParams(Ui.dp(ctx, 62), -2));
                row.addView(when, new LinearLayout.LayoutParams(Ui.dp(ctx, 62), -2));
                row.setMinimumHeight(Ui.dp(ctx, 40));
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            }
            ImageView go = null;
            if (found) {
                // Both ends of a long path matter: where it starts and the folder it is in.
                info.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                go = Ui.iconButton(ctx, R.drawable.ic_folder, "Show in folder", null);
                go.setColorFilter(color);
                row.addView(go, new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44)));
            }
            Holder holder = new Holder(row, icon, name, info, go);
            holder.when = when;
            return holder;
        }

        @Override public void onBindViewHolder(Holder h, int position) {
            Item i = items.get(position);
            boolean sel = selected.contains(i.file);
            h.name.setText((i.pinned ? "★ " : "") + i.file.getName());
            String weight;
            if (i.dir) {
                Long s = FOLDER_SIZES.get(i.file.getPath());
                weight = Remote.is(i.file) ? L.t("Folder") : Ui.items(i.count) + (s == null ? "" : "  ·  " + Ui.size(s));
            } else weight = Ui.size(i.size);
            if (grid) h.info.setText(i.dir && FOLDER_SIZES.containsKey(i.file.getPath()) ? Ui.size(FOLDER_SIZES.get(i.file.getPath())) : i.dir && !Remote.is(i.file) ? Ui.items(i.count) : weight);
            else if (searching) h.info.setText(i.snippet != null ? i.snippet : weight + "  ·  " + folderOf(i.file));
            else if (h.when != null) {
                h.info.setText(i.dir ? (i.count == 1 && !Remote.is(i.file) ? Ui.items(1) : weight.split("  ·  ")[weight.split("  ·  ").length - 1]) : weight);
                h.when.setText(i.modified <= 0 ? "" : new java.text.SimpleDateFormat("dd/MM/yy", java.util.Locale.ROOT).format(new java.util.Date(i.modified)));
            } else h.info.setText(weight + "  ·  " + Ui.date(ctx, i.modified));
            if (!grid && !searching && !Remote.is(i.file)) {
                java.util.List<String> tags = FileTags.of(i.file);
                if (!tags.isEmpty()) h.info.setText(android.text.TextUtils.join(", ", tags) + "  ·  " + h.info.getText());
            }
            boolean marked = sel || i.file.equals(hover) || flashing.contains(i.file.getName());
            if (grid) {
                android.graphics.drawable.GradientDrawable card = Ui.round(ctx, Ui.surface, 0, 20);
                if (marked) {
                    card.setColor(androidx.core.graphics.ColorUtils.compositeColors(Ui.alpha(color, 0x2E), Ui.surface));
                    card.setStroke(Ui.dp(ctx, 2), color);
                }
                h.itemView.setBackground(card);
            } else h.itemView.setBackground(marked ? Ui.round(ctx, Ui.alpha(color, 0x2E), 0, 6) : null);
            Thumbs.bind(h.icon, i.file, i.dir, i.modified, sel, color);
            if (h.go != null) h.go.setOnClickListener(v -> host.showInFolder(i.file));
            h.itemView.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p < 0) return;
                if (selecting()) toggle(i.file, p);
                else if (i.dir) open(i.file);
                else host.openFile(i.file);
            });
            h.itemView.setOnLongClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p < 0) return true;
                // A second long press on something already selected picks the selection up.
                if (selected.contains(i.file)) {
                    startDrag(v);
                    return true;
                }
                before = new LinkedHashSet<>(selected);
                anchor = p;
                sweeping = true;
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                list.getParent().requestDisallowInterceptTouchEvent(true);
                toggle(i.file, p);
                list.removeCallbacks(carry);
                list.postDelayed(carry, 1200);
                return true;
            });
        }

        @Override public int getItemCount() { return items.size(); }
    }

    /** Where a search result lives, in words: never the internal address of another device. */
    private static String folderOf(File f) {
        if (!Remote.is(f)) return String.valueOf(f.getParent()).replace(Places.home().getPath(), L.t("Internal"));
        Remote parent = Remote.of(f.getParentFile());
        return Devices.name(parent.device) + (parent.rel.isEmpty() ? "" : "/" + parent.rel);
    }

    void close() {
        generation.incrementAndGet();
        io.shutdownNow();
    }
}
