package com.atlascompany.aura;

import android.Manifest;
import android.app.Activity;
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
import android.text.Editable;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class MainActivity extends Activity implements Panel.Host {
    private static final int[] FILTERS = {0, Ui.IMAGE, Ui.VIDEO, Ui.AUDIO, Ui.DOC, Ui.ARCHIVE};
    private static final String[] FILTER_NAMES = {"All", "Images", "Videos", "Audio", "Documents", "Archives"};

    Panel[] panels;
    private LinearLayout[] tabs;
    private TextView[] tabNames, tabNotes;
    private ImageView[] tabIcons;
    private Glow glow;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<File> clipboard = new ArrayList<>();
    private boolean clipboardMove, busy, searchOpen;
    private int active, filter;
    private String themeKey;
    private FrameLayout container;
    private ViewPager2 pager;
    private LinearLayout actions, navigation, topBar, searchBar, filterRow, tabRow;
    private HorizontalScrollView filterScroll;
    private EditText query;
    private TextView title;
    private ImageView closeSelection, allSelection, themeButton;
    private boolean swiping, swiped;
    private float downX, downY;
    private long downAt;
    private Runnable pageFlip;
    private int flipTarget = -1;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        themeKey = Ui.themeKey(this);
        super.onCreate(state);
        int count = Ui.panelCount(this);
        panels = new Panel[count];
        tabs = new LinearLayout[count];
        tabNames = new TextView[count];
        tabNotes = new TextView[count];
        tabIcons = new ImageView[count];
        for (int i = 0; i < count; i++) panels[i] = new Panel(this, this, start(state, i), i);
        if (state != null) active = Math.min(count - 1, state.getInt("active"));
        // In side-by-side view, touching a list makes that panel the active one.
        for (int i = 0; i < count; i++) {
            final int index = i;
            panels[i].list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
                @Override public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_DOWN && wide()) setActive(index);
                    return false;
                }
            });
        }
        build();
        if (!hasAccess()) requestAccess();
        else handle(getIntent());
    }

    /** Panels begin in internal storage, or where they were left if that option is on. */
    private File start(Bundle s, int index) {
        String key = "last_" + index;
        String path = s != null ? s.getString(key) : null;
        if (path == null && Ui.prefs(this).getInt("start", 0) == 0) path = Ui.prefs(this).getString(key, null);
        if (path != null) {
            File f = new File(path);
            if (f.isDirectory()) return f;
        }
        return Places.home();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        for (int i = 0; i < panels.length; i++) out.putString("last_" + i, panels[i].dir.getPath());
        out.putInt("active", active);
    }

    @Override protected void onPause() {
        super.onPause();
        android.content.SharedPreferences.Editor edit = Ui.prefs(this).edit();
        for (int i = 0; i < panels.length; i++) edit.putString("last_" + i, panels[i].dir.getPath());
        edit.apply();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!themeKey.equals(Ui.themeKey(this))) { recreate(); return; }
        if (hasAccess()) {
            applyView();
            for (Panel p : panels) if (!p.searching) p.refresh();
            handle(getIntent()); // a request that arrived before access was granted
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    private void handle(Intent i) {
        String go = i.getStringExtra("goto"), reveal = i.getStringExtra("reveal"), extract = i.getStringExtra("extract");
        i.removeExtra("goto");
        i.removeExtra("reveal");
        i.removeExtra("extract");
        if (go == null && reveal == null && extract == null) return;
        closeSearch();
        if (go != null) current().open(new File(go));
        if (reveal != null) current().reveal(new File(reveal));
        if (extract != null) main.post(() -> extract(new File(extract)));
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
        new Sheet(this, L.t("Allow access to your files"))
                .message(L.t("Aura Explorer reads your phone's files directly. Nothing is uploaded anywhere. Turn on \"Allow access to manage all files\" on the next screen."))
                .button(L.t("Not now"), false, null)
                .button(L.t("Allow"), true, () -> {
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
                }).show();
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
        glow = new Glow(Ui.panelColor(active));
        root.setBackground(glow);

        topBar = Ui.row(this);
        topBar.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 4));
        closeSelection = Ui.iconButton(this, R.drawable.ic_close, "Close", v -> current().clearSelection());
        topBar.addView(closeSelection);
        title = Ui.title(this, "AURA EXPLORER");
        topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        allSelection = Ui.iconButton(this, R.drawable.ic_check, "Select all", v -> current().selectAll());
        topBar.addView(allSelection);
        topBar.addView(Ui.iconButton(this, R.drawable.ic_search, "Search", v -> openSearch()));
        themeButton = Ui.iconButton(this, R.drawable.ic_palette, "Theme", v -> Themes.pick(this));
        topBar.addView(themeButton);
        topBar.addView(Ui.iconButton(this, R.drawable.ic_more, "Menu", v -> menu()));
        root.addView(topBar);
        buildSearch(root);

        tabRow = Ui.row(this);
        tabRow.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 4));
        tabRow.setClipChildren(false);
        tabRow.setClipToPadding(false);
        for (int i = 0; i < panels.length; i++) tabRow.addView(tab(i), tabParams());
        root.addView(tabRow);

        container = new FrameLayout(this);
        root.addView(container, new LinearLayout.LayoutParams(-1, 0, 1));

        actions = dock();
        navigation = dock();
        navigation.addView(Ui.action(this, R.drawable.ic_home, L.t("Home"), Ui.theme.colors[0],
                v -> Opener.screen(this, new Intent(this, HomeActivity.class))));
        TextView up = Ui.action(this, R.drawable.ic_up, L.t("Up"), Ui.theme.colors[3], v -> current().up());
        up.setOnLongClickListener(v -> { current().open(Places.home()); return true; });
        navigation.addView(up);
        navigation.addView(addButton(), new LinearLayout.LayoutParams(0, -2, 1));
        navigation.addView(Ui.action(this, R.drawable.ic_star, L.t("Places"), Ui.theme.colors[1], v -> places()));
        navigation.addView(Ui.action(this, R.drawable.ic_chart, L.t("Analyze"), Ui.theme.colors[2], v ->
                Opener.screen(this, new Intent(this, AnalyzerActivity.class).putExtra("path", current().dir.getPath()))));
        root.addView(navigation, dockParams());
        root.addView(actions, dockParams());
        root.addView(Ui.footer(this));
        setContentView(root);
        arrange();
    }

    private LinearLayout dock() {
        LinearLayout bar = Ui.row(this);
        Ui.card(bar, 26);
        return bar;
    }

    private LinearLayout.LayoutParams dockParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 68));
        lp.setMargins(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), 0);
        return lp;
    }

    /** The round "New" button in the middle of the dock. */
    private View addButton() {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER);
        ImageView plus = new ImageView(this);
        plus.setImageResource(R.drawable.ic_add);
        int ink = Ui.on(Ui.accent);
        plus.setColorFilter(ink);
        int p = Ui.dp(this, 8);
        plus.setPadding(p, p, p, p);
        plus.setBackground(Ui.gradient(this, Ui.accent, Ui.accent2, 22));
        plus.setElevation(Ui.dp(this, 4));
        box.addView(plus, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 40)));
        TextView name = Ui.medium(this, L.t("New"), 11, Ui.text);
        name.setGravity(Gravity.CENTER);
        box.addView(name);
        Ui.bounce(box);
        box.setOnClickListener(v -> create());
        return box;
    }

    private View tab(int index) {
        LinearLayout tab = Ui.row(this);
        tab.setContentDescription(L.f("Panel %d", index + 1));
        tab.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 8), Ui.dp(this, 7));
        tabIcons[index] = new ImageView(this);
        if (panels.length == 2) {
            tab.addView(tabIcons[index], new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        }
        LinearLayout texts = Ui.column(this);
        texts.setPadding(panels.length == 2 ? Ui.dp(this, 8) : 0, 0, 0, 0);
        tabNames[index] = Ui.medium(this, "", panels.length == 4 ? 12 : 13.5f, Ui.text);
        tabNames[index].setSingleLine();
        tabNames[index].setEllipsize(android.text.TextUtils.TruncateAt.END);
        tabNotes[index] = Ui.label(this, "", 10.5f, Ui.subtext);
        tabNotes[index].setSingleLine();
        texts.addView(tabNames[index]);
        texts.addView(tabNotes[index]);
        tab.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        tab.setOnClickListener(v -> show(index));
        tab.setOnDragListener((v, e) -> onTabDrag(index, e));
        Ui.bounce(tab);
        tabs[index] = tab;
        return tab;
    }

    private LinearLayout.LayoutParams tabParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
        return lp;
    }

    private void paintTab(int i) {
        boolean on = i == active;
        int color = panels[i].color;
        if (on) tabs[i].setBackground(Ui.gradient(this, color, Ui.shade(color, -0.22f), 18));
        else tabs[i].setBackground(Ui.round(this, Ui.surface, Ui.alpha(color, 0x66), 18));
        tabs[i].setElevation(on ? Ui.dp(this, 6) : 0);
        tabNames[i].setTextColor(on ? Ui.on(color) : Ui.text);
        tabNotes[i].setTextColor(on ? Ui.alpha(Ui.on(color), 0xCC) : Ui.subtext);
        tabNames[i].setText(Places.name(panels[i].dir));
        tabNotes[i].setText(Ui.items(panels[i].count()));
        tabIcons[i].setImageDrawable(FileIcon.folder(panels[i].dir.getName(), on ? Ui.shade(color, 0.25f) : color, false, color));
    }

    private void buildSearch(LinearLayout root) {
        searchBar = Ui.row(this);
        searchBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        searchBar.addView(Ui.iconButton(this, R.drawable.ic_back, "Back", v -> closeSearch()));
        query = new EditText(this);
        query.setSingleLine();
        query.setTextSize(15);
        query.setTextColor(Ui.text);
        query.setHintTextColor(Ui.subtext);
        query.setHint(L.t("Search this folder and subfolders"));
        query.setBackground(Ui.round(this, Ui.surface, Ui.accent, 22));
        query.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 10));
        Runnable search = () -> { if (searchOpen) current().search(query.getText().toString().trim(), filter); };
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                main.removeCallbacks(search);
                main.postDelayed(search, 220);
            }
            public void afterTextChanged(Editable e) { }
        });
        searchBar.addView(query, new LinearLayout.LayoutParams(0, -2, 1));
        searchBar.setVisibility(View.GONE);
        root.addView(searchBar);
        filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterRow = Ui.row(this);
        filterRow.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 8));
        filterScroll.addView(filterRow);
        filterScroll.setVisibility(View.GONE);
        root.addView(filterScroll);
    }

    private void buildFilters() {
        filterRow.removeAllViews();
        for (int i = 0; i < FILTERS.length; i++) {
            final int kind = FILTERS[i];
            TextView chip = Ui.chip(this, L.t(FILTER_NAMES[i]), filter == kind);
            chip.setOnClickListener(v -> {
                filter = kind;
                buildFilters();
                current().search(query.getText().toString().trim(), filter);
            });
            filterRow.addView(chip);
        }
    }

    private void openSearch() {
        searchOpen = true;
        filter = 0;
        topBar.setVisibility(View.GONE);
        tabRow.setVisibility(View.GONE);
        searchBar.setVisibility(View.VISIBLE);
        filterScroll.setVisibility(View.VISIBLE);
        if (Ui.animations(this)) {
            searchBar.setAlpha(0f);
            searchBar.setTranslationY(-Ui.dp(this, 16));
            searchBar.animate().alpha(1f).translationY(0).setDuration(180).start();
        }
        query.setText("");
        buildFilters();
        current().search("", 0);
        query.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.showSoftInput(query, InputMethodManager.SHOW_IMPLICIT);
    }

    private void closeSearch() {
        if (!searchOpen) return;
        searchOpen = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        searchBar.setVisibility(View.GONE);
        filterScroll.setVisibility(View.GONE);
        topBar.setVisibility(View.VISIBLE);
        tabRow.setVisibility(View.VISIBLE);
        for (Panel p : panels) if (p.searching) p.refresh();
        update();
    }

    private void applyView() {
        for (Panel p : panels) p.applyLayout();
    }

    /** A pinch, or the menu, moves between list and grid sizes. */
    @Override public void zoom(int by) {
        int now = Ui.zoom(this), to = Math.max(0, Math.min(4, now + by));
        if (to == now) return;
        Ui.prefs(this).edit().putInt("zoom", to).apply();
        applyView();
        if (Ui.animations(this)) current().pulse(by > 0);
    }

    /** Portrait phone: pages you swipe between. Landscape or tablet: side by side. */
    private void arrange() {
        container.removeAllViews();
        for (Panel p : panels) {
            ViewGroup parent = (ViewGroup) p.view.getParent();
            if (parent != null) parent.removeView(p.view);
            p.applyLayout();
        }
        if (wide()) {
            pager = null;
            LinearLayout split = Ui.row(this);
            split.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
            for (int i = 0; i < panels.length; i++) {
                Ui.card(panels[i].view, 18);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
                split.addView(panels[i].view, lp);
            }
            container.addView(split);
        } else {
            for (Panel p : panels) {
                p.view.setBackground(null);
                p.view.setElevation(0);
            }
            pager = new ViewPager2(this);
            pager.setAdapter(new Pages());
            pager.setOffscreenPageLimit(panels.length - 1);
            pager.setCurrentItem(active, false);
            if (Ui.animations(this)) pager.setPageTransformer((page, position) -> {
                float d = Math.min(1f, Math.abs(position));
                page.setAlpha(1f - d * 0.55f);
                page.setScaleY(1f - d * 0.06f);
            });
            pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                @Override public void onPageSelected(int position) { setActive(position); }
            });
            container.addView(pager);
        }
        update();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange();
        for (Panel p : panels) p.refresh();
    }

    private final class Pages extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemViewType(int position) { return position; }

        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View v = panels[type].view;
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            // Each page gets its own holder: RecyclerView leaves its accessibility hooks on the item view,
            // and they crash if the panel itself is later moved beside another one in landscape.
            FrameLayout page = new FrameLayout(MainActivity.this);
            page.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            page.addView(v, new FrameLayout.LayoutParams(-1, -1));
            return new RecyclerView.ViewHolder(page) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) { }
        @Override public int getItemCount() { return panels.length; }
    }

    private Panel current() { return panels[active]; }
    private int next() { return (active + 1) % panels.length; }

    private interface PanelChoice { void pick(int index); }

    /** Lists the other panels so one can be chosen. */
    private void choosePanel(String heading, PanelChoice choice) {
        Sheet s = new Sheet(this, heading);
        for (int i = 0; i < panels.length; i++) {
            if (i == active) continue;
            final int index = i;
            s.item(R.drawable.ic_folder, L.f("Panel %d", i + 1) + "   ·   " + Places.name(panels[i].dir), () -> choice.pick(index));
        }
        s.show();
    }

    private void show(int index) {
        if (pager != null) pager.setCurrentItem(index, Ui.animations(this));
        setActive(index);
    }

    private void setActive(int index) {
        if (active != index) {
            closeSearch();
            panels[active].clearSelection();
            active = index;
            if (glow != null) glow.to(Ui.panelColor(index), Ui.animations(this));
        }
        update();
    }

    @Override public void panelChanged(Panel p) { update(); }

    @Override public void openInOther(File folder) {
        int target = next();
        panels[target].open(folder);
        show(target);
    }

    private void update() {
        if (actions == null || panels == null || tabs[panels.length - 1] == null) return;
        for (int i = 0; i < panels.length; i++) paintTab(i);
        int n = current().selected.size();
        if (n == 0) {
            android.text.SpannableString brand = new android.text.SpannableString("AURA EXPLORER");
            brand.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, 4, 0);
            brand.setSpan(new android.text.style.ForegroundColorSpan(current().color), 5, 13, 0);
            title.setText(brand);
        } else title.setText(L.f("%d selected", n));
        closeSelection.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        allSelection.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        themeButton.setVisibility(n == 0 ? View.VISIBLE : View.GONE);
        boolean wasHidden = actions.getVisibility() != View.VISIBLE;
        boolean two = panels.length == 2;
        int there = panels[next()].color;
        actions.removeAllViews();
        if (n > 0) {
            actions.addView(Ui.action(this, R.drawable.ic_copy, two ? L.f("Copy to %d", next() + 1) : L.t("Copy to…"), there, v -> send(false)));
            actions.addView(Ui.action(this, R.drawable.ic_move, two ? L.f("Move to %d", next() + 1) : L.t("Move to…"), there, v -> send(true)));
            actions.addView(Ui.action(this, R.drawable.ic_delete, L.t("Delete"), 0xFFF0453A, v -> delete()));
            actions.addView(Ui.action(this, R.drawable.ic_archive, L.t("Compress"), 0xFFE2A400, v -> compress()));
            actions.addView(Ui.action(this, R.drawable.ic_more, L.t("More"), current().color, v -> selectionMenu()));
        } else if (!clipboard.isEmpty()) {
            actions.addView(Ui.action(this, R.drawable.ic_paste, L.f("Paste %d here", clipboard.size()), current().color, v -> paste()));
            actions.addView(Ui.action(this, R.drawable.ic_close, L.t("Cancel"), Ui.subtext, v -> { clipboard.clear(); update(); }));
        }
        actions.setVisibility(actions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        navigation.setVisibility(n > 0 || searchOpen ? View.GONE : View.VISIBLE);
        if (wasHidden && actions.getVisibility() == View.VISIBLE && Ui.animations(this)) {
            actions.setTranslationY(Ui.dp(this, 36));
            actions.setAlpha(0f);
            actions.animate().translationY(0).alpha(1f).setDuration(200).start();
        }
    }

    /** A quick swipe to the right on the first panel goes back one folder. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swiped = false;
            swiping = !wide() && active == 0 && !searchOpen && current().selected.isEmpty() && inside(current().frame, e);
            downX = e.getRawX();
            downY = e.getRawY();
            downAt = e.getEventTime();
        } else if (swiped) {
            return true; // the rest of a gesture that already went back
        } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL) {
            swiping = false;
        } else if (swiping && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            float dx = e.getRawX() - downX, dy = Math.abs(e.getRawY() - downY);
            if (dx > Ui.dp(this, 72) && dx > dy * 2 && e.getEventTime() - downAt < 600 && current().canUp() && current().selected.isEmpty()) {
                swiping = false;
                swiped = true;
                // The row under the finger must not also receive a click.
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                current().up();
                return true;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    private static boolean inside(View v, MotionEvent e) {
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        float x = e.getRawX(), y = e.getRawY();
        return x >= at[0] && x < at[0] + v.getWidth() && y >= at[1] && y < at[1] + v.getHeight();
    }

    @Override public void onBackPressed() {
        if (!current().selected.isEmpty()) current().clearSelection();
        else if (searchOpen) closeSearch();
        else if (!current().canUp() || !current().up()) super.onBackPressed();
    }

    // ---------- drag and drop ----------

    private void cancelFlip() {
        if (pageFlip != null) main.removeCallbacks(pageFlip);
        pageFlip = null;
        flipTarget = -1;
    }

    private void flipAfter(int page, long delay) {
        if (flipTarget == page) return;
        cancelFlip();
        flipTarget = page;
        pageFlip = () -> {
            pageFlip = null;
            flipTarget = -1;
            if (pager != null) pager.setCurrentItem(page, true);
        };
        main.postDelayed(pageFlip, delay);
    }

    /** Dragging over a panel: folders light up, and the screen edge turns to the other panel. */
    @Override public boolean onDrag(Panel target, DragEvent e) {
        if (!(e.getLocalState() instanceof Panel.Drag)) return false;
        Panel.Drag drag = (Panel.Drag) e.getLocalState();
        File folder = e.getAction() == DragEvent.ACTION_DRAG_LOCATION || e.getAction() == DragEvent.ACTION_DROP
                ? target.folderAt(e.getX(), e.getY()) : null;
        if (folder != null && drag.files.contains(folder)) folder = null;
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_LOCATION:
                target.setHover(folder);
                if (pager != null) {
                    int edge = Ui.dp(this, 44);
                    int index = java.util.Arrays.asList(panels).indexOf(target);
                    if (e.getX() > target.frame.getWidth() - edge && index < panels.length - 1) flipAfter(index + 1, 450);
                    else if (e.getX() < edge && index > 0) flipAfter(index - 1, 450);
                    else cancelFlip();
                }
                break;
            case DragEvent.ACTION_DRAG_EXITED:
                target.setHover(null);
                break;
            case DragEvent.ACTION_DROP:
                cancelFlip();
                target.setHover(null);
                File dest = folder != null ? folder : target.dir;
                if (folder == null && (target == drag.source || dest.equals(drag.source.dir))) return true;
                drop(drag, dest);
                break;
            case DragEvent.ACTION_DRAG_ENDED:
                cancelFlip();
                target.setHover(null);
                break;
        }
        return true;
    }

    private boolean onTabDrag(int index, DragEvent e) {
        if (!(e.getLocalState() instanceof Panel.Drag)) return false;
        Panel.Drag drag = (Panel.Drag) e.getLocalState();
        if (e.getAction() != DragEvent.ACTION_DRAG_LOCATION) android.util.Log.i("AuraDrag", "tab " + index + " action " + e.getAction());
        if (e.getAction() == DragEvent.ACTION_DRAG_ENTERED) {
            tabs[index].setBackground(Ui.round(this, Ui.alpha(panels[index].color, 0x88), Ui.text, 18));
            flipAfter(index, 550);
        } else if (e.getAction() == DragEvent.ACTION_DRAG_EXITED) {
            cancelFlip();
            update();
        } else if (e.getAction() == DragEvent.ACTION_DROP) {
            cancelFlip();
            if (panels[index] != drag.source && !panels[index].dir.equals(drag.source.dir)) drop(drag, panels[index].dir);
            update();
        }
        return true;
    }

    private void drop(Panel.Drag drag, File dest) {
        // Posted so the sheet opens after the drag gesture has fully finished.
        main.post(() -> {
            int mode = Ui.prefs(this).getInt("drop", 0);
            if (mode != 0) {
                drag.source.clearSelection();
                transfer(drag.files, dest, mode == 2);
                return;
            }
            String what = drag.files.size() == 1 ? drag.files.get(0).getName() : L.f("%d selected", drag.files.size());
            new Sheet(this, what)
                    .message(L.f("To: %s", shorten(dest)))
                    .item(R.drawable.ic_copy, L.t("Copy"), () -> { drag.source.clearSelection(); transfer(drag.files, dest, false); })
                    .item(R.drawable.ic_move, L.t("Move"), () -> { drag.source.clearSelection(); transfer(drag.files, dest, true); })
                    .item(R.drawable.ic_close, L.t("Cancel"), () -> { })
                    .show();
        });
    }

    private static String shorten(File f) {
        return f.getPath().replace(Places.home().getPath(), L.t("Internal"));
    }

    // ---------- menus ----------

    private void menu() {
        File dir = current().dir;
        new Sheet(this, Places.name(dir))
                .item(R.drawable.ic_check, L.t("Select all"), () -> current().selectAll())
                .item(R.drawable.ic_sort, L.t("Sort by"), this::sortSheet)
                .item(R.drawable.ic_star, L.t(Places.isPinned(this, dir) ? "Remove from Places" : "Add to Places"), () -> Places.toggle(this, dir))
                .item(R.drawable.ic_move, L.t("Open in other panel"), () -> openInOther(dir))
                .item(grid() ? R.drawable.ic_list : R.drawable.ic_grid, L.t(grid() ? "List view" : "Grid view"), () -> {
                    Ui.prefs(this).edit().putInt("zoom", grid() ? 1 : 3).apply();
                    applyView();
                })
                .item(R.drawable.ic_copy, L.t("Panels") + "   ·   " + panels.length, this::panelSheet)
                .item(R.drawable.ic_refresh, L.t("Refresh"), () -> { Panel.FOLDER_SIZES.clear(); for (Panel p : panels) p.refresh(); })
                .item(R.drawable.ic_palette, L.t("Theme"), () -> Themes.pick(this))
                .item(R.drawable.ic_settings, L.t("Settings"), () -> Opener.screen(this, new Intent(this, SettingsActivity.class)))
                .show();
    }

    private boolean grid() { return Ui.zoom(this) >= 2; }

    private void panelSheet() {
        Sheet s = new Sheet(this, L.t("Panels"));
        for (int i = 2; i <= 4; i++) {
            final int count = i;
            s.choice(L.f("%d panels", i), panels.length == i, () -> {
                onPause(); // remember where each panel is before rebuilding
                Ui.prefs(this).edit().putInt("panels", count - 2).apply();
                recreate();
            });
        }
        s.show();
    }

    private void selectionMenu() {
        List<File> sel = new ArrayList<>(current().selected);
        if (sel.isEmpty()) return;
        File first = sel.get(0);
        boolean one = sel.size() == 1;
        boolean pinned = Places.isPinned(this, first);
        Sheet s = new Sheet(this, one ? first.getName() : L.f("%d selected", sel.size()));
        s.item(R.drawable.ic_cut, L.t("Cut"), () -> clip(sel, true));
        s.item(R.drawable.ic_copy, L.t("Copy"), () -> clip(sel, false));
        s.item(R.drawable.ic_star, L.t(pinned ? "Unpin" : "Pin to top"), () -> {
            for (File f : sel) if (Places.isPinned(this, f) == pinned) Places.toggle(this, f);
            current().clearSelection();
            for (Panel p : panels) p.refresh();
        });
        if (one && first.isFile()) {
            if (Ui.isArchive(first)) s.item(R.drawable.ic_archive, L.t("Extract"), () -> extract(first));
            s.item(R.drawable.ic_file, L.t("Open with…"), () -> Opener.external(this, first));
            s.item(R.drawable.ic_text, L.t("Edit as text"), () ->
                    Opener.screen(this, new Intent(this, EditorActivity.class).putExtra("path", first.getPath())));
        }
        if (one) {
            s.item(R.drawable.ic_edit, L.t("Rename"), () -> rename(first));
            s.item(R.drawable.ic_info, L.t("Details"), () -> details(first));
            if (first.isDirectory()) s.item(R.drawable.ic_move, L.t("Open in other panel"), () -> { current().clearSelection(); openInOther(first); });
        }
        s.item(R.drawable.ic_folder, L.t("New folder with these"), () -> gather(sel));
        s.item(R.drawable.ic_share, L.t("Share"), () -> Opener.share(this, sel));
        s.item(R.drawable.ic_check, L.t("Select all"), () -> current().selectAll());
        s.show();
    }

    private void clip(List<File> files, boolean move) {
        clipboard.clear();
        clipboard.addAll(files);
        clipboardMove = move;
        current().clearSelection();
        update();
    }

    private void sortSheet() {
        String[] names = {"Name", "Newest", "Largest", "Type"};
        Sheet s = new Sheet(this, L.t("Sort by"));
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            s.choice(L.t(names[i]), Ui.prefs(this).getInt("sort", 0) == i, () -> {
                Ui.prefs(this).edit().putInt("sort", mode).apply();
                for (Panel p : panels) p.refresh();
            });
        }
        s.show();
    }

    private void places() {
        File home = Places.home(), here = current().dir;
        int color = current().color;
        java.util.List<Sheet.Tile> tiles = new ArrayList<>();
        tiles.add(new Sheet.Tile(FileIcon.folder("0", color, false, color), L.t("Internal storage"), () -> current().open(home), null));
        for (File v : Places.volumes(this))
            tiles.add(new Sheet.Tile(FileIcon.folder("", Ui.theme.colors[2], false, color), L.t("SD card") + " " + v.getName(),
                    () -> current().open(v), null));
        for (File f : Places.standard(this))
            tiles.add(new Sheet.Tile(FileIcon.folder(f.getName(), color, false, color), f.getName(), () -> current().open(f),
                    () -> new Sheet(this, f.getName())
                            .item(R.drawable.ic_close, L.t("Remove from Places"), () -> { Places.hide(this, f); places(); }).show()));
        for (String path : Places.pins(this)) {
            File f = new File(path);
            if (!f.exists()) continue;
            tiles.add(new Sheet.Tile(FileIcon.of(f, f.isDirectory(), Ui.theme.colors[1], false), "★ " + f.getName(), () -> {
                if (f.isDirectory()) current().open(f);
                else current().reveal(f);
            }, () -> editPin(f)));
        }
        if (Places.trash().isDirectory())
            tiles.add(new Sheet.Tile(FileIcon.folder("", 0xFF7C86A8, false, color), L.t("Trash"), () -> current().open(Places.trash()), null));
        Sheet s = new Sheet(this, L.t("Places"));
        s.message(L.f("%s free", Ui.size(home.getFreeSpace())) + "  ·  " + L.t("Hold a place to edit it"));
        s.tiles(tiles, 4);
        if (!Places.isPinned(this, here) && !here.equals(home))
            s.item(R.drawable.ic_add, L.t("Add current folder"), () -> { Places.toggle(this, here); places(); });
        s.show();
    }

    private void editPin(File f) {
        new Sheet(this, f.getName())
                .item(R.drawable.ic_up, L.t("Move up"), () -> { Places.shift(this, f.getPath(), -1); places(); })
                .item(R.drawable.ic_down, L.t("Move down"), () -> { Places.shift(this, f.getPath(), 1); places(); })
                .item(R.drawable.ic_close, L.t("Remove from Places"), () -> { Places.toggle(this, f); current().refresh(); places(); })
                .show();
    }

    // ---------- operations ----------

    private interface Job { void run(AtomicBoolean cancel, FileOps.Progress p) throws Exception; }

    private void run(String name, Job job) {
        if (busy) return;
        busy = true;
        AtomicBoolean cancel = new AtomicBoolean();
        Sheet sheet = new Sheet(this, name);
        sheet.dialog.setCancelable(false);
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 22), Ui.dp(this, 8), Ui.dp(this, 22), Ui.dp(this, 4));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        TextView file = Ui.label(this, "", 13, Ui.text);
        file.setSingleLine();
        TextView amount = Ui.label(this, "", 12, Ui.subtext);
        box.addView(bar);
        box.addView(file);
        box.addView(amount);
        sheet.view(box);
        sheet.addButton(L.t("Cancel"), false).setOnClickListener(v -> { cancel.set(true); file.setText(L.t("Cancelling…")); });
        sheet.show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        AtomicLong total = new AtomicLong(), done = new AtomicLong();
        final String[] last = {""};
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (!cancel.get()) file.setText(last[0]);
                long t = total.get(), d = Math.min(done.get(), t);
                if (t > 0) {
                    bar.setIndeterminate(false);
                    bar.setProgress((int) (d * 1000 / t));
                    amount.setText(Ui.size(d) + " / " + Ui.size(t) + "   ·   " + d * 100 / t + "%");
                }
                main.postDelayed(this, 120);
            }
        };
        main.post(tick);
        worker.execute(() -> {
            String error = null;
            try {
                job.run(cancel, new FileOps.Progress() {
                    @Override public void on(String n) { last[0] = n; }
                    @Override public void total(long bytes) { total.set(bytes); done.set(0); }
                    @Override public void add(long bytes) { done.addAndGet(bytes); }
                });
            } catch (Throwable e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String message = error;
            main.post(() -> {
                busy = false;
                main.removeCallbacks(tick);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (isDestroyed()) return;
                sheet.dialog.dismiss();
                Panel.FOLDER_SIZES.clear();
                for (Panel p : panels) { p.selected.clear(); p.refresh(); }
                update();
                if (message != null) new Sheet(this, L.t("Not completed")).message(L.t(message)).button(L.t("OK"), true, null).show();
            });
        });
    }

    /** Copies or moves, asking only about names that already exist. */
    private void transfer(List<File> files, File dest, boolean move) {
        boolean clash = false;
        for (File f : files) if (new File(dest, f.getName()).exists()) clash = true;
        if (!clash) { doTransfer(files, dest, move, FileOps.KEEP_BOTH); return; }
        new Sheet(this, L.t("Some names already exist"))
                .item(R.drawable.ic_copy, L.t("Keep both"), () -> doTransfer(files, dest, move, FileOps.KEEP_BOTH))
                .item(R.drawable.ic_check, L.t("Replace existing"), () -> doTransfer(files, dest, move, FileOps.REPLACE))
                .item(R.drawable.ic_next, L.t("Skip existing"), () -> doTransfer(files, dest, move, FileOps.SKIP))
                .item(R.drawable.ic_close, L.t("Cancel"), () -> { })
                .show();
    }

    private void doTransfer(List<File> files, File dest, boolean move, int conflict) {
        run(L.t(move ? "Moving" : "Copying"), (cancel, p) -> {
            long total = 0;
            for (File f : files) total += FileOps.sizeOf(f, cancel);
            p.total(total);
            for (File f : files) FileOps.transfer(f, dest, move, conflict, cancel, p);
        });
    }

    private void send(boolean move) {
        List<File> files = new ArrayList<>(current().selected);
        if (panels.length > 2) {
            choosePanel(L.f(move ? "Move %d item(s)" : "Copy %d item(s)", files.size()), index -> {
                current().clearSelection();
                transfer(files, panels[index].dir, move);
            });
            return;
        }
        File dest = panels[next()].dir;
        if (!Ui.prefs(this).getBoolean("ask_transfer", true)) {
            current().clearSelection();
            transfer(files, dest, move);
            return;
        }
        Sheet s = new Sheet(this, L.f(move ? "Move %d item(s)" : "Copy %d item(s)", files.size()));
        s.message(L.f("To: %s", shorten(dest)));
        CheckBox never = s.check(L.t("Don't ask again"));
        s.button(L.t("Cancel"), false, null);
        s.button(L.t(move ? "Move" : "Copy"), true, () -> {
            if (never.isChecked()) Ui.prefs(this).edit().putBoolean("ask_transfer", false).apply();
            transfer(files, dest, move);
        });
        s.show();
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
        String home = Places.home().getPath() + "/";
        boolean canTrash = true;
        for (File f : files) if (!f.getPath().startsWith(home) || f.getPath().startsWith(Places.trash().getPath())) canTrash = false;
        Sheet s = new Sheet(this, L.f("Delete %d item(s)?", files.size()));
        s.message(L.t("Trash keeps them recoverable. Deleting forever cannot be undone."));
        s.button(L.t("Cancel"), false, null);
        s.button(L.t("Delete forever"), !canTrash, () -> run(L.t("Deleting"), (cancel, p) -> {
            for (File f : files) FileOps.delete(f, cancel, p);
        }));
        if (canTrash) s.button(L.t("To Trash"), true, () -> run(L.t("Moving to Trash"), (cancel, p) -> {
            File trash = Places.trash();
            if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create Trash");
            for (File f : files) FileOps.transfer(f, trash, true, FileOps.KEEP_BOTH, cancel, p);
        }));
        s.show();
    }

    private static boolean validName(String n) {
        return !n.isEmpty() && !n.contains("/") && !n.equals(".") && !n.equals("..");
    }

    private void rename(File f) {
        Sheet.input(this, L.t("Rename"), f.getName(), false, value -> {
            String n = value.trim();
            File to = new File(f.getParentFile(), n);
            boolean wasPinned = Places.isPinned(this, f);
            if (!validName(n)) toast("Invalid name");
            else if (to.exists() && !n.equalsIgnoreCase(f.getName())) toast("That name already exists");
            else if (!f.renameTo(to)) toast("Could not rename");
            else if (wasPinned) {
                Places.toggle(this, f);
                Places.toggle(this, to);
            }
            current().clearSelection();
            current().refresh();
        });
    }

    private void create() {
        int color = current().color;
        java.util.List<Sheet.Tile> tiles = new ArrayList<>();
        tiles.add(new Sheet.Tile(FileIcon.folder("", color, false, color), L.t("Folder"),
                () -> createNamed(true, "", L.t("Folder name")), null));
        tiles.add(new Sheet.Tile(FileIcon.of(new File("note.txt"), false, color, false), L.t("Text file"),
                () -> createNamed(false, "note.txt", L.t("File name")), null));
        tiles.add(new Sheet.Tile(FileIcon.of(new File("note.md"), false, color, false), L.t("Markdown note"),
                () -> createNamed(false, "note.md", L.t("File name")), null));
        new Sheet(this, L.t("New")).tiles(tiles, 3).show();
    }

    private void createNamed(boolean folder, String suggestion, String hint) {
        Sheet.input(this, hint, suggestion, false, value -> {
            String n = value.trim();
            File f = new File(current().dir, n);
            boolean ok = false;
            if (validName(n) && !f.exists()) {
                try { ok = folder ? f.mkdir() : f.createNewFile(); } catch (IOException ignored) { }
            }
            if (!ok) toast("Could not create it");
            current().refresh();
            if (ok && !folder) Opener.screen(this, new Intent(this, EditorActivity.class).putExtra("path", f.getPath()));
        });
    }

    private void gather(List<File> files) {
        Sheet.input(this, L.t("Folder name"), "", false, value -> {
            String n = value.trim();
            File folder = new File(current().dir, n);
            if (!validName(n) || folder.exists() || !folder.mkdir()) { toast("Could not create it"); return; }
            current().clearSelection();
            doTransfer(files, folder, true, FileOps.KEEP_BOTH);
        });
    }

    private void compress() {
        List<File> files = new ArrayList<>(current().selected);
        File dir = current().dir;
        String base = files.size() == 1 ? files.get(0).getName() : dir.getName();
        Sheet.input(this, L.t("ZIP name"), base + ".zip", false, name ->
                Sheet.input(this, L.t("Password (leave empty for none)"), "", true, password -> {
                    String n = name.trim();
                    if (!validName(n)) { toast("Invalid name"); return; }
                    if (!n.toLowerCase().endsWith(".zip")) n += ".zip";
                    File out = FileOps.unique(new File(dir, n));
                    run(L.t("Compressing"), (cancel, p) -> Archives.zip(files, out, password, cancel, p));
                }));
    }

    private static String folderName(File archive) {
        String n = archive.getName().replaceFirst("(?i)\\.part0*1\\.rar$", "").replaceFirst("(?i)\\.tar\\.(gz|bz2|xz)$", "");
        if (n.equals(archive.getName())) {
            int dot = n.lastIndexOf('.');
            n = dot > 0 ? n.substring(0, dot) : n + " files";
        }
        return n;
    }

    private void extract(File archive) {
        String folder = folderName(archive);
        Sheet s = new Sheet(this, archive.getName())
                .item(R.drawable.ic_archive, L.f("Extract here, into \"%s\"", folder), () -> extractInto(archive, archive.getParentFile(), folder));
        for (int i = 0; i < panels.length; i++) {
            if (i == active) continue;
            File into = panels[i].dir;
            s.item(R.drawable.ic_move, panels.length == 2 ? L.t("Extract into the other panel") : L.f("Extract into panel %d", i + 1),
                    () -> extractInto(archive, into, folder));
        }
        s.item(R.drawable.ic_file, L.t("Open with…"), () -> Opener.external(this, archive)).show();
    }

    /** Asks for a password only when the archive is really protected. */
    private void extractInto(File archive, File parent, String folder) {
        final boolean[] locked = {false};
        run(L.t("Checking"), (cancel, p) -> {
            locked[0] = Archives.needsPassword(archive);
            main.post(() -> main.post(() -> {
                if (locked[0]) Sheet.input(this, L.t("This archive needs a password"), "", true,
                        password -> unpack(archive, parent, folder, password));
                else unpack(archive, parent, folder, "");
            }));
        });
    }

    private void unpack(File archive, File parent, String folder, String password) {
        File dest = FileOps.unique(new File(parent, folder));
        run(L.t("Extracting"), (cancel, p) -> Archives.extract(archive, dest, password, cancel, p));
    }

    private void details(File f) {
        run(L.t("Calculating"), (cancel, p) -> {
            long[] t = new long[3];
            measure(f, t, cancel);
            String text = shorten(f) + "\n\n" + L.t("Size") + ": " + Ui.size(t[0])
                    + (f.isDirectory() ? "\n" + L.t("Files") + ": " + t[1] + "\n" + L.t("Folders") + ": " + (t[2] - 1) : "")
                    + "\n" + L.t("Modified") + ": " + Ui.date(this, f.lastModified());
            main.post(() -> main.post(() -> new Sheet(this, f.getName()).message(text).button(L.t("OK"), true, null).show()));
        });
    }

    private static void measure(File f, long[] t, AtomicBoolean cancel) throws IOException {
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
        else Opener.open(this, f);
    }

    private void toast(String s) { Toast.makeText(this, L.t(s), Toast.LENGTH_SHORT).show(); }
}
