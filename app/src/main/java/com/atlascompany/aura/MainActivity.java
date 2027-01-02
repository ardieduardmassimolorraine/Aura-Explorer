package com.atlascompany.aura;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.content.ComponentName;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import androidx.core.content.ContextCompat;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class MainActivity extends Activity implements Panel.Host {
    private static final int[] FILTERS = {0, Ui.IMAGE, Ui.VIDEO, Ui.AUDIO, Ui.DOC, Ui.ARCHIVE};
    private static final String[] FILTER_NAMES = {"All", "Images", "Videos", "Audio", "Documents", "Archives"};
    private static final String[] DATE_NAMES = {"Any date", "Today", "Last 7 days", "Last 30 days", "Last year"};
    private static final int[] DATE_DAYS = {0, 0, 6, 29, 364};

    Panel[] panels;
    private LinearLayout[] tabs;
    private TextView[] tabNames;
    private ScrollView railScroll;
    private LinearLayout rail;
    private TextView[] tabNumbers;
    private TextView subtitle;
    private int navColor;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Shared with the computer's files screen, so what is copied here can be pasted there. */
    static final List<File> clipboard = new ArrayList<>();
    static boolean clipboardMove;
    /** The folders to open when the screen is rebuilt with a panel closed. */
    private static String[] handover;
    private boolean busy, searchOpen, resumed;
    /** A copy of another device's text file that was opened, to notice changes. */
    private File copyOpened;
    private Remote copyFrom;
    private long copyStamp, copyLength;
    private int active, filter;
    private String themeKey;
    private FrameLayout container;
    private ViewPager2 pager;
    private LinearLayout actions, navigation, topBar, searchBar, filterRow, tabRow;
    private HorizontalScrollView filterScroll, dateScroll;
    private LinearLayout dateRow;
    private int since;
    private EditText query;
    private TextView title;
    private ImageView closeSelection, allSelection, invertSelection, infoSelection, searchButton, themeButton, menuButton;
    private LinearLayout dock, mini;
    private TextView dockTitle, dockState, dockAction, miniTitle, miniSub;
    private ProgressBar dockBar;
    private ImageView miniPlay;
    private ListenableFuture<MediaController> mediaFuture;
    private MediaController media;
    /** The finished job being shown for a moment at the bottom. */
    private Tasks.Task snack;
    private final Runnable tasksChanged = this::report;
    private boolean swiping, swiped;
    private float downX, downY;
    private long downAt;
    private Runnable pageFlip;
    private int flipTarget = -1;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        themeKey = Ui.themeKey(this);
        super.onCreate(state);
        if (hasAccess()) {
            // Before the panels are made, so one that showed another device shows it again.
            LinkSession.resume(this);
            HostSession.resume(this);
        }
        make(state, null);
        if (!hasAccess()) requestAccess();
        else handle(getIntent());
        if (state == null) {
            App.tellIfItCrashed(this);
            // Rules set to run by themselves also run whenever the app is opened.
            Context app = getApplicationContext();
            new Thread(() -> {
                Automations.schedule(app);
                Automations.runAutomatic(app);
            }).start();
        }
    }

    /**
     * Builds the panels and everything around them. "state" says where each panel was and what was selected;
     * "seen" how far down each folder had been scrolled, when the screen is being made again.
     */
    private void make(Bundle state, List<Map<String, Integer>> seen) {
        // The bottom bar is new and empty: it must be filled again, even in the same color.
        navColor = 0;
        int count = Ui.panelCount(this);
        panels = new Panel[count];
        tabs = new LinearLayout[count];
        tabNames = new TextView[count];
        tabNumbers = new TextView[count];
        for (int i = 0; i < count; i++) {
            panels[i] = new Panel(this, this, start(state, i), i);
            if (seen != null && handover == null && i < seen.size()) panels[i].places(seen.get(i));
        }
        if (state != null && handover == null) for (int i = 0; i < count; i++) {
            List<String> kept = state.getStringArrayList("sel_" + i);
            if (kept != null) for (String path : kept) if (new File(path).exists()) panels[i].selected.add(new File(path));
        }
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
        handover = null;
        build();
        Themes.fadeIn(this);
    }

    /**
     * A new look, or another number of panels, made in place. Restarting the whole screen instead
     * showed a black blink every time.
     */
    void rebuild(boolean fade) {
        if (fade) Themes.fadeFrom(this);
        Bundle state = new Bundle();
        keep(state);
        List<Map<String, Integer>> seen = new ArrayList<>();
        for (Panel p : panels) seen.add(p.places());
        closeSearch();
        cancelFlip();
        main.removeCallbacks(tick);
        for (Panel p : panels) p.close();
        Ui.apply(this);
        themeKey = Ui.themeKey(this);
        make(state, seen);
        if (!resumed) return;
        if (hasAccess()) for (Panel p : panels) p.refresh();
        showDock();
        paintMini();
        update();
    }

    /** Panels begin in internal storage, or where they were left if that option is on. */
    private File start(Bundle s, int index) {
        String key = "last_" + index;
        String path = handover != null && index < handover.length ? handover[index] : s != null ? s.getString(key) : null;
        if (path == null && Ui.prefs(this).getInt("start", 0) == 0) path = Ui.prefs(this).getString(key, null);
        if (path != null) {
            File f = new File(path);
            if (Remote.is(f) && (Devices.connected(Remote.folder(path).device) || Devices.expected(Remote.folder(path).device)))
                return Remote.folder(path);
            if (f.isDirectory()) return f;
        }
        return Places.home();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        keep(out);
    }

    private void keep(Bundle out) {
        for (int i = 0; i < panels.length; i++) {
            out.putString("last_" + i, panels[i].dir.getPath());
            ArrayList<String> kept = new ArrayList<>();
            for (File f : panels[i].selected) if (kept.size() < 500) kept.add(f.getPath());
            out.putStringArrayList("sel_" + i, kept);
        }
        out.putInt("active", active);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        Devices.watcher = null;
        Tasks.unwatch(tasksChanged);
        main.removeCallbacks(tick);
        android.content.SharedPreferences.Editor edit = Ui.prefs(this).edit();
        for (int i = 0; i < panels.length; i++) edit.putString("last_" + i, panels[i].dir.getPath());
        edit.apply();
    }

    @Override protected void onResume() {
        super.onResume();
        // Changed in Settings: remade before it comes into view, so the old look never shows again.
        if (!themeKey.equals(Ui.themeKey(this))) rebuild(false);
        resumed = true;
        if (hasAccess()) {
            // A paired device comes back by itself.
            LinkSession.resume(this);
            HostSession.resume(this);
            LinkSession.poke();
            applyView();
            for (Panel p : panels) if (!p.searching) p.refresh();
            handle(getIntent()); // a request that arrived before access was granted
            welcome();
        }
        Tasks.watch(tasksChanged);
        Devices.watcher = () -> {
            for (Panel p : panels) if (Remote.is(p.dir) && !p.searching) p.refresh();
            update();
        };
        connectPlayer();
        offerToSendBack();
        report();
        update();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    /** The panel asked from travels with the screen, and comes back with what was chosen there. */
    private void connect(int panel) {
        Opener.screen(this, new Intent(this, LinkActivity.class).putExtra("panel", panel));
    }

    private void handle(Intent i) {
        String go = i.getStringExtra("goto"), reveal = i.getStringExtra("reveal"), extract = i.getStringExtra("extract");
        i.removeExtra("goto");
        i.removeExtra("reveal");
        i.removeExtra("extract");
        int asked = i.getIntExtra("panel", -1);
        i.removeExtra("panel");
        if (go == null && reveal == null && extract == null) return;
        closeSearch();
        if (go != null && Remote.is(new File(go))) {
            // It opens in the panel it was connected from; if none was chosen, in the next one.
            int target = asked >= 0 && asked < panels.length ? asked : next();
            panels[target].open(Remote.folder(go));
            show(target);
        } else if (go != null) current().open(new File(go));
        if (reveal != null) current().reveal(Remote.is(new File(reveal)) ? Remote.folder(reveal) : new File(reveal));
        if (extract != null) main.post(() -> openFile(new File(extract)));
    }

    @Override protected void onDestroy() {
        for (Panel p : panels) p.close();
        worker.shutdown();
        if (mediaFuture != null) MediaController.releaseFuture(mediaFuture);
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
        LinearLayout shell = Ui.row(this);
        Ui.page(shell);
        shell.setBaselineAligned(false);

        // Lying down, the buttons move to a narrow strip on the side and the files get the whole height.
        rail = Ui.column(this);
        railScroll = new ScrollView(this);
        railScroll.setFillViewport(true);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.setBackgroundColor(Ui.surface);
        railScroll.addView(rail);
        shell.addView(railScroll, new LinearLayout.LayoutParams(Ui.dp(this, 68), -1));

        LinearLayout root = Ui.column(this);
        shell.addView(root, new LinearLayout.LayoutParams(0, -1, 1));

        topBar = Ui.row(this);
        topBar.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 8));
        closeSelection = chrome(R.drawable.ic_close, "Close", v -> current().clearSelection());
        topBar.addView(closeSelection);
        LinearLayout names = Ui.column(this);
        title = new FitText(this, 24);
        title.setText("AURA EXPLORER");
        title.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        title.setLetterSpacing(0.02f);
        title.setGravity(Gravity.CENTER_VERTICAL);
        names.addView(title, new LinearLayout.LayoutParams(-1, Ui.dp(this, 32)));
        subtitle = Ui.label(this, Ui.FOOTER, 11, Ui.subtext);
        subtitle.setSingleLine();
        names.addView(subtitle);
        LinearLayout.LayoutParams named = new LinearLayout.LayoutParams(0, -2, 1);
        named.setMarginEnd(Ui.dp(this, 4));
        topBar.addView(names, named);
        invertSelection = chrome(R.drawable.ic_invert, "Invert selection", v -> current().invertSelection());
        infoSelection = chrome(R.drawable.ic_info, "Details", v ->
                Details.show(this, new ArrayList<>(current().selected)));
        topBar.addView(infoSelection);
        topBar.addView(invertSelection);
        allSelection = chrome(R.drawable.ic_select_all, "Select all", v -> current().selectAll());
        topBar.addView(allSelection);
        searchButton = chrome(R.drawable.ic_search, "Search", v -> openSearch());
        topBar.addView(searchButton);
        themeButton = chrome(R.drawable.ic_palette, "Theme", v -> Themes.pick(this));
        topBar.addView(themeButton);
        menuButton = chrome(R.drawable.ic_more, "Menu", v -> menu());
        topBar.addView(menuButton);
        root.addView(topBar);
        buildSearch(root);

        tabRow = Ui.row(this);
        for (int i = 0; i < panels.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1);
            lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            tabRow.addView(tab(i), lp);
        }
        if (panels.length < 4) {
            ImageView plus = Ui.iconButton(this, R.drawable.ic_add, "Add panel", v -> addPanel());
            plus.setBackground(Ui.round(this, Ui.surface, Ui.line, 16));
            int p = Ui.dp(this, 11);
            plus.setPadding(p, p, p, p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 54));
            lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            tabRow.addView(plus, lp);
        }
        LinearLayout.LayoutParams strip = new LinearLayout.LayoutParams(-1, -2);
        strip.setMargins(Ui.dp(this, 11), Ui.dp(this, 4), Ui.dp(this, 11), Ui.dp(this, 6));
        root.addView(tabRow, strip);

        container = new FrameLayout(this);
        root.addView(container, new LinearLayout.LayoutParams(-1, 0, 1));

        actions = dock();
        actions.setOrientation(LinearLayout.VERTICAL);
        navigation = dock();
        buildDock(root);
        buildMini(root);
        root.addView(navigation, navigation.getLayoutParams());
        root.addView(actions, actions.getLayoutParams());
        setContentView(shell);
        arrange();
    }

    /** A floating bar at the bottom. */
    private LinearLayout dock() {
        LinearLayout bar = Ui.row(this);
        bar.setBackground(Ui.round(this, Ui.light ? Ui.surface : Ui.raised, Ui.line, 26));
        if (Ui.light) bar.setElevation(Ui.dp(this, 6));
        bar.setMinimumHeight(Ui.dp(this, 58));
        bar.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 14), Ui.dp(this, 8));
        bar.setLayoutParams(lp);
        return bar;
    }

    /** A rounded square button of the title bar. */
    private ImageView chrome(int icon, String description, View.OnClickListener l) {
        ImageView v = Ui.iconButton(this, icon, description, l);
        v.setBackground(Ui.round(this, Ui.surface, Ui.line, 14));
        int p = Ui.dp(this, 10);
        v.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
        lp.setMarginStart(Ui.dp(this, 6));
        v.setLayoutParams(lp);
        return v;
    }

    private void addPanel() {
        Ui.prefs(this).edit().putInt("panels", panels.length - 1).apply();
        active = panels.length;
        rebuild(true);
    }

    private List<View> navigationButtons(boolean bar) {
        int color = current().color;
        List<View> out = new ArrayList<>();
        TextView home = Ui.action(this, R.drawable.ic_home, L.t("Home"), color,
                v -> Opener.screen(this, new Intent(this, HomeActivity.class)));
        home.setTextColor(color);
        out.add(home);
        TextView up = Ui.action(this, R.drawable.ic_up, L.t("Up"), Ui.text, v -> current().up());
        up.setOnLongClickListener(v -> { current().open(Places.home()); return true; });
        out.add(up);
        if (bar) {
            FrameLayout slot = new FrameLayout(this);
            ImageView add = new ImageView(this);
            add.setImageResource(R.drawable.ic_add);
            add.setColorFilter(Ui.on(color));
            add.setBackground(Ui.round(this, color, 0, 15));
            Ui.glow(add, color, true);
            int p = Ui.dp(this, 10);
            add.setPadding(p, p, p, p);
            add.setContentDescription(L.t("New"));
            Ui.ripple(add, false);
            add.setOnClickListener(v -> create());
            slot.addView(add, new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.CENTER));
            slot.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            out.add(slot);
        } else out.add(Ui.action(this, R.drawable.ic_add, L.t("New"), color, v -> create()));
        out.add(Ui.action(this, R.drawable.ic_star, L.t("Places"), Ui.text, v -> places()));
        out.add(Ui.action(this, R.drawable.ic_chart, L.t("Analyze"), Ui.text, v -> {
            Opener.screen(this, new Intent(this, AnalyzerActivity.class)
                    .putExtra("path", current().dir.getPath()).putExtra("panel", active));
        }));
        return out;
    }

    /** Puts a button in the side strip, one under another. */
    private void side(View v) {
        v.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 3));
        ((TextView) v).setGravity(Gravity.CENTER);
        rail.addView(v, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void buildRail() {
        rail.removeAllViews();
        if (!current().selected.isEmpty()) {
            for (View v : selectionButtons()) side(v);
            return;
        }
        if (!clipboard.isEmpty()) {
            for (View v : clipboardButtons()) side(v);
            for (View v : navigationButtons(false).subList(0, 2)) side(v);
        } else for (View v : navigationButtons(false)) side(v);
        if (current().selecting()) return;
        side(Ui.action(this, R.drawable.ic_search, L.t("Search"), Ui.text, v -> openSearch()));
        side(Ui.action(this, R.drawable.ic_palette, L.t("Theme"), Ui.text, v -> Themes.pick(this)));
        side(Ui.action(this, R.drawable.ic_more, L.t("Menu"), Ui.text, v -> menu()));
    }

    private View tab(int index) {
        LinearLayout tab = Ui.column(this);
        tab.setContentDescription(L.f("Panel %d", index + 1));
        int side = Gravity.START;
        tab.setGravity(Gravity.CENTER_VERTICAL | side);
        tab.setPadding(Ui.dp(this, 9), 0, Ui.dp(this, 9), 0);
        tabNumbers[index] = Ui.medium(this, L.f("Panel %d", index + 1), 13, Ui.text);
        tabNumbers[index].setSingleLine();
        tabNumbers[index].setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        tabNames[index] = Ui.label(this, "", 11, Ui.subtext);
        tabNames[index].setSingleLine();
        tabNames[index].setGravity(side);
        tabNumbers[index].setGravity(side);
        tabNames[index].setEllipsize(android.text.TextUtils.TruncateAt.END);
        tab.addView(tabNumbers[index], new LinearLayout.LayoutParams(-1, -2));
        tab.addView(tabNames[index], new LinearLayout.LayoutParams(-1, -2));
        tab.setOnClickListener(v -> show(index));
        tab.setOnLongClickListener(v -> { panelMenu(index); return true; });
        tab.setOnDragListener((v, e) -> onTabDrag(index, e));
        tabs[index] = tab;
        return tab;
    }

    private void paintTab(int i) {
        boolean on = i == active;
        int color = panels[i].color;
        android.graphics.drawable.GradientDrawable d = Ui.round(this, on ? Ui.panelTint(i) : Ui.surface, 0, 18);
        d.setStroke(Ui.dp(this, on ? 2 : 1), on ? color : Ui.line);
        if (on && Ui.rich()) d.setColor(androidx.core.graphics.ColorUtils.compositeColors(Ui.panelTint(i), Ui.surface));
        tabs[i].setBackground(d);
        Ui.glow(tabs[i], color, on);
        tabNumbers[i].setTextColor(color);
        tabNames[i].setTextColor(Ui.alpha(Ui.text, 0xC8));
        tabs[i].setSelected(on);
        tabNumbers[i].setText(Remote.is(panels[i].dir) ? Devices.name(Remote.of(panels[i].dir).device) : L.f("Panel %d", i + 1));
        int picked = panels[i].selected.size();
        tabNames[i].setText((picked > 0 ? "✓ " + picked + "  ·  " : "") + (panels[i].dir.equals(Places.home()) ? L.t("Internal") : Places.name(panels[i].dir)));
    }

    /** The status and navigation bars match the page. */
    @SuppressWarnings("deprecation")
    private void paintChrome() {
        title.setTextColor(Ui.text);
        subtitle.setTextColor(Ui.subtext);
        getWindow().setStatusBarColor(Ui.statusColor());
        int flags = 0;
        if (lying()) flags = View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        else if (Ui.light) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private void buildSearch(LinearLayout root) {
        searchBar = Ui.row(this);
        searchBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        searchBar.addView(Ui.iconButton(this, R.drawable.ic_back, "Back", v -> closeSearch()));
        query = new EditText(this);
        query.setSingleLine();
        query.setTextSize(14);
        query.setTextColor(Ui.text);
        query.setHintTextColor(Ui.subtext);
        query.setHint(L.t("Name, date or size"));
        query.setBackground(Ui.round(this, Ui.surface, Ui.line, 8));
        query.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 10));
        Runnable search = () -> { if (searchOpen) runSearch(); };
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
        filterRow.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 6));
        filterScroll.addView(filterRow);
        filterScroll.setVisibility(View.GONE);
        root.addView(filterScroll);
        dateScroll = new HorizontalScrollView(this);
        dateScroll.setHorizontalScrollBarEnabled(false);
        dateRow = Ui.row(this);
        dateRow.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 6));
        dateScroll.addView(dateRow);
        dateScroll.setVisibility(View.GONE);
        root.addView(dateScroll);
    }

    private File resultsRoot, resultsLeftFor;

    private void runSearch() {
        long now = System.currentTimeMillis();
        long from = since == 0 ? 0 : Query.midnight(now, -DATE_DAYS[since]);
        current().search(query.getText().toString().trim(), filter, from, insideFiles);
    }

    private boolean insideFiles;

    private void buildFilters() {
        filterRow.removeAllViews();
        dateRow.removeAllViews();
        TextView inside = Ui.chip(this, L.t("Inside files"), insideFiles);
        inside.setOnClickListener(v -> {
            insideFiles = !insideFiles;
            buildFilters();
            runSearch();
        });
        filterRow.addView(inside);
        for (int i = 0; i < FILTERS.length; i++) {
            final int kind = FILTERS[i];
            TextView chip = Ui.chip(this, L.t(FILTER_NAMES[i]), filter == kind);
            chip.setOnClickListener(v -> {
                filter = kind;
                buildFilters();
                runSearch();
            });
            filterRow.addView(chip);
        }
        for (int i = 0; i < DATE_NAMES.length; i++) {
            final int choice = i;
            TextView chip = Ui.chip(this, L.t(DATE_NAMES[i]), since == choice);
            chip.setOnClickListener(v -> {
                since = choice;
                buildFilters();
                runSearch();
            });
            dateRow.addView(chip);
        }
    }

    /** The words and filters stay from last time, ready to run again or to be typed over. */
    private void openSearch() {
        current().clearSelection();
        searchOpen = true;
        searchBar.setVisibility(View.VISIBLE);
        filterScroll.setVisibility(View.VISIBLE);
        dateScroll.setVisibility(wide() ? View.GONE : View.VISIBLE);
        buildFilters();
        runSearch();
        query.requestFocus();
        query.selectAll();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.showSoftInput(query, InputMethodManager.SHOW_IMPLICIT);
        update();
    }

    private void closeSearch() {
        if (!searchOpen) return;
        searchOpen = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        searchBar.setVisibility(View.GONE);
        filterScroll.setVisibility(View.GONE);
        dateScroll.setVisibility(View.GONE);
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
            split.setBaselineAligned(false);
            split.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
            for (int i = 0; i < panels.length; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
                split.addView(panels[i].view, lp);
            }
            container.addView(split);
        } else {
            for (Panel p : panels) p.view.setBackground(null);
            pager = new ViewPager2(this);
            pager.setAdapter(new Pages());
            pager.setOffscreenPageLimit(panels.length - 1);
            pager.setCurrentItem(active, false);
            pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                @Override public void onPageSelected(int position) { setActive(position); }
            });
            container.addView(pager);
        }
        update();
    }

    private boolean lying() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && topBar != null && tabs[panels.length - 1] != null) paintChrome();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // With the automatic theme, night falling changes the whole look.
        if (!themeKey.equals(Ui.themeKey(this))) { rebuild(false); return; }
        arrange();
        if (searchOpen) {
            dateScroll.setVisibility(wide() ? View.GONE : View.VISIBLE);
            runSearch();
        } else for (Panel p : panels) p.refresh();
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

    /** This panel against another one, folders inside folders included. */
    private void compare() {
        PanelChoice with = index -> Opener.screen(this, new Intent(this, CompareActivity.class)
                .putExtra("a", current().dir.getPath()).putExtra("b", panels[index].dir.getPath()));
        if (panels.length == 2) with.pick(next());
        else choosePanel(L.t("Compare with"), with);
    }

    /** A set of folders in their panels, kept under a name and brought back in one tap. */
    private void workspaces() {
        Sheet s = new Sheet(this, L.t("Workspaces"));
        for (Workspaces.Set set : Workspaces.list(this))
            s.item(R.drawable.ic_grid, set.name, () -> {
                Ui.prefs(this).edit().putInt("panels", Math.max(0, Math.min(2, set.paths.size() - 2))).apply();
                handover = set.paths.toArray(new String[0]);
                active = 0;
                rebuild(true);
            }, () -> new Sheet(this, set.name)
                    .message(L.t("Remove this workspace? Its folders stay."))
                    .button(L.t("Cancel"), false, null)
                    .button(L.t("Delete"), true, () -> Workspaces.remove(this, set.name))
                    .show());
        s.item(R.drawable.ic_add, L.t("Save these panels"), () -> Sheet.input(this, L.t("Workspace name"), Places.name(current().dir), false, name -> {
            List<String> paths = new ArrayList<>();
            for (Panel p : panels) paths.add(p.dir.getPath());
            Workspaces.save(this, name, paths);
            toast("Saved. Hold it to remove it.");
        }));
        s.show();
    }

    private void show(int index) {
        if (pager != null) pager.setCurrentItem(index, Ui.animations(this));
        setActive(index);
    }

    private void setActive(int index) {
        if (active != index) {
            // What is selected in a panel stays selected while another one is in front.
            closeSearch();
            active = index;
        }
        update();
    }

    @Override public void panelChanged(Panel p) { update(); }

    /** From a search result to the folder it lives in; Back from there returns to the results. */
    @Override public void showInFolder(File f) {
        File from = current().dir, folder = f.getParentFile();
        if (folder == null) return;
        current().clearSelection();
        closeSearch();
        current().reveal(f);
        if (!folder.equals(from)) {
            resultsRoot = from;
            resultsLeftFor = folder;
        }
    }

    @Override public void openInOther(File folder) {
        int target = next();
        panels[target].open(folder);
        show(target);
    }

    /** The everyday actions on what is selected, all in one bar. */
    private List<View> selectionButtons() {
        List<View> out = new ArrayList<>();
        out.add(carryButton(R.drawable.ic_cut, L.t("Cut"), true));
        out.add(carryButton(R.drawable.ic_copy, L.t("Copy"), false));
        out.add(Ui.action(this, R.drawable.ic_edit, L.t("Rename"), Ui.text, v -> renameChosen()));
        out.add(Ui.action(this, R.drawable.ic_delete, L.t("Delete"), 0xFFE5707B, v -> delete()));
        // One more button, fitted to what is selected: open an archive, or send files elsewhere.
        List<File> sel = chosen();
        if (sel.size() == 1 && sel.get(0).isFile() && Ui.isArchive(sel.get(0)) && Remote.is(sel.get(0))) { /* copy it here to open it */ }
        else if (sel.size() == 1 && sel.get(0).isFile() && Ui.isArchive(sel.get(0)))
            out.add(Ui.action(this, R.drawable.ic_archive, L.t("Extract"), Ui.text, v -> extract(sel.get(0))));
        else for (File f : sel)
            if (f.isFile()) {
                out.add(Ui.action(this, R.drawable.ic_share, L.t("Share"), Ui.text, v -> share(chosen())));
                break;
            }
        out.add(Ui.action(this, R.drawable.ic_more, L.t("More"), Ui.text, v -> selectionMenu()));
        return out;
    }

    /** A tap sends to another panel; holding only picks the files up, to paste them in any folder. */
    private View carryButton(int icon, String name, boolean move) {
        TextView t = Ui.action(this, icon, name, current().color, v -> send(move));
        t.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            clip(chosen(), move);
            toast("Now open the folder you want and press Paste");
            return true;
        });
        return t;
    }

    private void barRow(List<View> buttons) {
        LinearLayout row = Ui.row(this);
        for (View v : buttons) row.addView(v);
        actions.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private List<File> chosen() { return new ArrayList<>(current().selected); }

    private void renameChosen() {
        List<File> files = chosen();
        if (files.size() == 1) rename(files.get(0));
        else if (!files.isEmpty() && Remote.is(files.get(0))) toast("Rename one at a time on another device");
        else if (files.size() > 1) {
            ArrayList<String> paths = new ArrayList<>();
            for (File f : files) paths.add(f.getPath());
            current().clearSelection();
            Opener.screen(this, new Intent(this, RenameActivity.class).putStringArrayListExtra("paths", paths));
        }
    }

    private List<View> clipboardButtons() {
        List<View> out = new ArrayList<>();
        out.add(Ui.action(this, R.drawable.ic_paste, L.f("Paste %d here", clipboard.size()), current().color, v -> paste()));
        out.add(Ui.action(this, R.drawable.ic_close, L.t("Cancel"), Ui.subtext, v -> { clipboard.clear(); update(); }));
        return out;
    }

    private void update() {
        if (actions == null || panels == null || tabs[panels.length - 1] == null) return;
        int n = current().selected.size();
        boolean selecting = current().selecting(), lying = lying();
        for (int i = 0; i < panels.length; i++) {
            paintTab(i);
            // Side by side, a thin line shows which panel the buttons act on.
            if (wide()) {
                panels[i].view.setBackground(Ui.round(this, Ui.rich() ? 0 : Ui.bg, i == active ? Ui.alpha(panels[i].color, 0xB0) : Ui.line, 14));
            }
        }
        title.setText(selecting ? L.f("%d selected", n) : "AURA EXPLORER");
        title.setPadding(selecting ? Ui.dp(this, 12) : 0, 0, 0, 0);
        // Said once: holding Cut or Copy is easy to miss otherwise.
        if (selecting && !Ui.prefs(this).getBoolean("toldHold", false)) {
            Ui.prefs(this).edit().putBoolean("toldHold", true).apply();
            Toast.makeText(this, L.t("Tip: hold Cut or Copy to paste in another folder"), Toast.LENGTH_LONG).show();
        }
        subtitle.setVisibility(selecting ? View.GONE : View.VISIBLE);
        closeSelection.setVisibility(selecting ? View.VISIBLE : View.GONE);
        infoSelection.setVisibility(selecting ? View.VISIBLE : View.GONE);
        invertSelection.setVisibility(selecting ? View.VISIBLE : View.GONE);
        allSelection.setVisibility(selecting ? View.VISIBLE : View.GONE);
        searchButton.setVisibility(selecting ? View.GONE : View.VISIBLE);
        themeButton.setVisibility(selecting ? View.GONE : View.VISIBLE);
        menuButton.setVisibility(selecting ? View.GONE : View.VISIBLE);
        topBar.setVisibility(searchOpen || lying && !selecting ? View.GONE : View.VISIBLE);
        tabRow.setVisibility(searchOpen || lying ? View.GONE : View.VISIBLE);
        railScroll.setVisibility(lying && !searchOpen ? View.VISIBLE : View.GONE);

        boolean wasHidden = actions.getVisibility() != View.VISIBLE;
        actions.removeAllViews();
        if (lying) buildRail();
        else if (n > 0) {
            barRow(selectionButtons());
        } else if (!clipboard.isEmpty()) barRow(clipboardButtons());
        actions.setVisibility(actions.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        navigation.setVisibility(lying || n > 0 || searchOpen ? View.GONE : View.VISIBLE);
        if (navColor != current().color) {
            navColor = current().color;
            navigation.removeAllViews();
            for (View v : navigationButtons(true)) navigation.addView(v);
        }
        paintChrome();
        paintMini();
        if (wasHidden && actions.getVisibility() == View.VISIBLE && Ui.animations(this)) {
            actions.setAlpha(0f);
            actions.animate().alpha(1f).setDuration(120).start();
        }
    }

    /** A quick swipe to the right on the first panel goes back one folder. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swiped = false;
            swiping = !wide() && active == 0 && !searchOpen && !current().selecting() && inside(current().frame, e);
            downX = e.getRawX();
            downY = e.getRawY();
            downAt = e.getEventTime();
        } else if (swiped) {
            return true; // the rest of a gesture that already went back
        } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL) {
            swiping = false;
        } else if (swiping && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            float dx = e.getRawX() - downX, dy = Math.abs(e.getRawY() - downY);
            if (dx > Ui.dp(this, 72) && dx > dy * 2 && e.getEventTime() - downAt < 600 && current().canUp() && !current().selecting()) {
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
        if (current().selecting()) current().clearSelection();
        else if (searchOpen) closeSearch();
        else if (resultsRoot != null && current().dir.equals(resultsLeftFor) && resultsRoot.isDirectory()) {
            current().open(resultsRoot);
            resultsRoot = null;
            openSearch();
        } else if (!current().canUp() || !current().up()) super.onBackPressed();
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
                    // A fifth of the width on each side is enough to turn the page.
                    int edge = target.frame.getWidth() / 5;
                    int index = java.util.Arrays.asList(panels).indexOf(target);
                    if (e.getX() > target.frame.getWidth() - edge && index < panels.length - 1) flipAfter(index + 1, 260);
                    else if (e.getX() < edge && index > 0) flipAfter(index - 1, 260);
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
        if (e.getAction() == DragEvent.ACTION_DRAG_ENTERED) {
            tabs[index].setBackground(Ui.round(this, Ui.alpha(panels[index].color, 0x66), panels[index].color, 18));
            flipAfter(index, 300);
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
                    .item(R.drawable.ic_copy, L.t("Copy here"), () -> { drag.source.clearSelection(); transfer(drag.files, dest, false); })
                    .item(R.drawable.ic_move, L.t("Move here"), () -> { drag.source.clearSelection(); transfer(drag.files, dest, true); })
                    .item(R.drawable.ic_close, L.t("Cancel"), () -> { })
                    .show();
        });
    }

    private static String shorten(File f) {
        if (Remote.is(f)) {
            Remote r = Remote.of(f);
            return Devices.name(r.device) + (r.rel.isEmpty() ? "" : "/" + r.rel);
        }
        return f.getPath().replace(Places.home().getPath(), L.t("Internal"));
    }

    // ---------- menus ----------

    private void menu() {
        File dir = current().dir;
        Sheet s = new Sheet(this, Places.name(dir))
                .item(R.drawable.ic_select, L.t("Select files"), () -> current().startPicking())
                .item(R.drawable.ic_check, L.t("Tasks"), () -> TasksSheet.show(this))
                .item(R.drawable.ic_sort, L.t("Sort by"), this::sortSheet)
                .item(R.drawable.ic_computer, L.t("This panel shows…"), () -> panelMenu(active))
                .item(R.drawable.ic_move, L.t("Open in other panel"), () -> openInOther(dir))
                .item(grid() ? R.drawable.ic_grid : R.drawable.ic_list, L.t("View") + "   ·   " + L.t(grid() ? "Grid" : columns() ? "Details" : "List"),
                        () -> new Sheet(this, L.t("View"))
                                .item(R.drawable.ic_grid, L.t("Grid"), () -> view(3, false))
                                .item(R.drawable.ic_list, L.t("List"), () -> view(1, false))
                                .item(R.drawable.ic_sort, L.t("Details"), () -> view(1, true))
                                .show())
                .item(R.drawable.ic_copy, L.t("Panels") + "   ·   " + panels.length, this::panelSheet)
                .item(R.drawable.ic_refresh, L.t("Refresh"), () -> { Panel.FOLDER_SIZES.clear(); for (Panel p : panels) p.refresh(); })
                .item(R.drawable.ic_computer, L.t("Connect a PC or phone"), () -> connect(active))
                .item(R.drawable.ic_chart, L.t("Tools"), () -> new Sheet(this, L.t("Tools"))
                        .item(R.drawable.ic_lock, L.t("Vault"), () -> Opener.screen(this, new Intent(this, VaultActivity.class)))
                        .item(R.drawable.ic_copy, L.t("Shared clipboard"), () -> Opener.screen(this, new Intent(this, ClipActivity.class)))
                        .item(R.drawable.ic_archive, L.t("Drop Zone"), this::dropZone)
                        .item(R.drawable.ic_repeat, L.t("Automations"), () -> Opener.screen(this, new Intent(this, AutomationsActivity.class)))
                        .item(R.drawable.ic_invert, L.t("Compare folders"), this::compare)
                        .item(R.drawable.ic_grid, L.t("Workspaces"), this::workspaces)
                        .item(R.drawable.ic_repeat, L.t("History"), () -> Opener.screen(this, new Intent(this, HistoryActivity.class)))
                        .show())
                .item(R.drawable.ic_palette, L.t("Theme"), () -> Themes.pick(this))
                .item(R.drawable.ic_settings, L.t("Settings"), () -> Opener.screen(this, new Intent(this, SettingsActivity.class)));
        if (!Remote.is(dir))
            s.item(R.drawable.ic_star, L.t(Places.has(this, dir) ? "Remove from Places" : "Add to Places"), () -> {
                if (Places.has(this, dir)) Places.remove(this, dir);
                else Places.add(this, dir);
            });
        s.show();
    }

    private boolean grid() { return Ui.zoom(this) >= 2; }

    private void view(int zoom, boolean details) {
        Ui.prefs(this).edit().putInt("zoom", zoom).putBoolean("columns", details).apply();
        applyView();
    }

    private boolean columns() { return !grid() && Ui.prefs(this).getBoolean("columns", false); }

    private void panelSheet() {
        Sheet s = new Sheet(this, L.t("Panels"));
        for (int i = 2; i <= 4; i++) {
            final int count = i;
            s.choice(L.f("%d panels", i), panels.length == i, () -> {
                Ui.prefs(this).edit().putInt("panels", count - 2).apply();
                rebuild(true);
            });
        }
        s.show();
    }

    private void panelMenu(int index) {
        Panel p = panels[index];
        int other = (index + 1) % panels.length;
        Sheet s = new Sheet(this, L.f("Panel %d", index + 1) + "   ·   " + Places.name(p.dir));
        s.item(R.drawable.ic_move, L.f("Open this folder in panel %d too", other + 1), () -> {
            panels[other].open(p.dir);
            show(other);
        });
        String shown = Remote.is(p.dir) ? Remote.of(p.dir).device : null;
        for (String id : Devices.available())
            if (!id.equals(shown)) s.item(R.drawable.ic_computer, L.f("Show %s here", Devices.name(id)), () -> {
                p.open(Remote.root(id));
                show(index);
            });
        s.item(R.drawable.ic_home, L.t(shown != null ? "Show this phone here" : "Go to internal storage"), () -> p.open(Places.home()));
        s.item(R.drawable.ic_add, L.t("Connect a PC or phone"), () -> connect(index));
        if (panels.length > 2) s.item(R.drawable.ic_close, L.t("Close this panel"), () -> closePanel(p));
        s.show();
    }

    @Override public void closePanel(Panel gone) {
        if (panels.length <= 2) return;
        List<String> stay = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < panels.length; i++) {
            if (panels[i] == gone) index = i;
            else stay.add(panels[i].dir.getPath());
        }
        if (active > index || active >= stay.size()) active = Math.max(0, active - 1);
        handover = stay.toArray(new String[0]);
        Ui.prefs(this).edit().putInt("panels", panels.length - 3).apply();
        rebuild(true);
    }

    @Override public void sortFor(Panel p) {
        setActive(java.util.Arrays.asList(panels).indexOf(p));
        sortSheet();
    }

    @Override public void toggleView() {
        Ui.prefs(this).edit().putInt("zoom", grid() ? 1 : 3).apply();
        applyView();
    }

    private void selectionMenu() {
        List<File> sel = new ArrayList<>(current().selected);
        if (sel.isEmpty()) return;
        File first = sel.get(0);
        boolean one = sel.size() == 1;
        if (Remote.is(first)) {
            Sheet far = new Sheet(this, one ? first.getName() : L.f("%d selected", sel.size()));
            far.item(R.drawable.ic_info, L.t("Details"), () -> Details.show(this, sel));
            far.item(R.drawable.ic_archive, L.t("Compress to ZIP"), this::compress);
            if (one && first.isFile() && Ui.isArchive(first)) far.item(R.drawable.ic_archive, L.t("Extract"), () -> extractThere(Remote.of(first)));
            if (one && first.isDirectory()) far.item(R.drawable.ic_move, L.t("Open in other panel"), () -> { current().clearSelection(); openInOther(first); });
            if (one && first.isDirectory() && Remote.of(first).device.equals(Devices.LINK))
                far.item(R.drawable.ic_copy, L.t("Keep on this phone"), () -> {
                    String wrong = KeptFolders.add(this, Remote.of(first).rel);
                    current().clearSelection();
                    toast(wrong != null ? wrong : "It will be kept in Aura Sync, on this phone");
                });
            far.item(R.drawable.ic_select_all, L.t("Select all"), () -> current().selectAll());
            far.show();
            return;
        }
        boolean pinned = Places.isPinned(this, first);
        Sheet s = new Sheet(this, one ? first.getName() : L.f("%d selected", sel.size()));
        if (one && first.isFile()) s.item(R.drawable.ic_info, L.t("Quick preview"), () -> Details.show(this, first));
        boolean pictures = true, plain = true;
        for (File f : sel) {
            if (f.isDirectory()) pictures = plain = false;
            else if (Ui.kind(f) != Ui.IMAGE) pictures = false;
        }
        if (pictures) s.item(R.drawable.ic_palette, L.t("Edit images"), () -> imageTools(sel));
        if (plain) s.item(R.drawable.ic_folder, L.t("Organize into folders"), () -> organize(sel));
        s.item(R.drawable.ic_archive, L.t("Compress to ZIP"), this::compress);
        s.item(R.drawable.ic_archive, L.t("Compress to 7z"), () -> compress(new ArrayList<>(sel), ".7z"));
        s.item(R.drawable.ic_archive, L.t("Add to Drop Zone"), () -> {
            DropZone.add(this, sel);
            current().clearSelection();
            toast("Added to the Drop Zone");
        });
        s.item(R.drawable.ic_lock, L.t("Move to Vault"), () -> {
            ArrayList<String> paths = new ArrayList<>();
            for (File f : sel) paths.add(f.getPath());
            current().clearSelection();
            Opener.screen(this, new Intent(this, VaultActivity.class).putStringArrayListExtra("add", paths));
        });
        for (String id : Devices.available())
            s.item(R.drawable.ic_computer, L.f("Send to %s", Devices.name(id)), () -> {
                clip(sel, false);
                int target = next();
                panels[target].open(Remote.root(id));
                show(target);
                toast("Open the folder you want and press Paste");
            });
        s.item(R.drawable.ic_star, L.t(pinned ? "Unpin" : "Pin to top"), () -> {
            for (File f : sel) if (Places.isPinned(this, f) == pinned) Places.toggle(this, f);
            current().clearSelection();
            for (Panel p : panels) p.refresh();
        });
        if (one && current().searching) s.item(R.drawable.ic_folder, L.t("Show in folder"), () -> showInFolder(first));
        if (one && first.isFile()) {
            if (Ui.isArchive(first)) s.item(R.drawable.ic_archive, L.t("Extract"), () -> extract(first));
            s.item(R.drawable.ic_file, L.t("Open with…"), () -> Opener.external(this, first));
            s.item(R.drawable.ic_text, L.t("Edit as text"), () ->
                    Opener.screen(this, new Intent(this, EditorActivity.class).putExtra("path", first.getPath())));
        }
        s.item(R.drawable.ic_palette, L.t("Tags"), () -> tagSheet(new ArrayList<>(sel), null));
        s.item(R.drawable.ic_info, L.t("Details"), () -> Details.show(this, sel));
        if (one) {
            if (first.isDirectory()) {
                s.item(R.drawable.ic_move, L.t("Open in other panel"), () -> { current().clearSelection(); openInOther(first); });
                if (!Places.has(this, first)) s.item(R.drawable.ic_star, L.t("Add to Places"), () -> {
                    Places.add(this, first);
                    current().clearSelection();
                });
            }
        }
        boolean folders = true;
        for (File f : sel) folders &= f.isDirectory();
        if (folders) s.item(R.drawable.ic_palette, L.t("Folder icon"), () -> folderIcon(sel));
        if (one && folders) s.item(R.drawable.ic_copy, L.t("Save as template"), () -> saveTemplate(first));
        boolean songs = true;
        for (File f : sel) songs &= f.isFile() && AudioTags.supports(f);
        if (songs) s.item(R.drawable.ic_audio, L.t("Edit music tags"), () -> {
            ArrayList<String> paths = new ArrayList<>();
            for (File f : sel) paths.add(f.getPath());
            current().clearSelection();
            Opener.screen(this, new Intent(this, TagsActivity.class).putStringArrayListExtra("paths", paths));
        });
        if (one && pictures) s.item(R.drawable.ic_folder, L.t("Use as icon of this folder"), () -> {
            File parent = first.getParentFile();
            if (parent != null) setIcon(java.util.Collections.singletonList(parent), android.net.Uri.fromFile(first));
        });
        s.item(R.drawable.ic_folder, L.t("New folder with these"), () -> gather(sel));
        s.item(R.drawable.ic_share, L.t("Share"), () -> share(sel));
        boolean onlyFiles = true;
        for (File f : sel) onlyFiles &= f.isFile();
        if (onlyFiles) for (String where : CloudAccounts.connected(this))
            s.item(R.drawable.ic_up, L.f("Upload to %s", where), () -> {
                List<File> files = new ArrayList<>(sel);
                current().clearSelection();
                run(L.f("Upload to %s", where), (cancel, p) -> {
                    for (File f : files) {
                        FileOps.check(cancel);
                        CloudAccounts.send(getApplicationContext(), where, f);
                    }
                }, () -> toast("Done"));
            });
        s.item(R.drawable.ic_select_all, L.t("Select all"), () -> current().selectAll());
        s.show();
    }

    /** Ticked tags are put on everything chosen; `ticked` keeps the choice while a new one is typed. */
    private void tagSheet(List<File> files, java.util.Set<String> ticked) {
        java.util.TreeSet<String> every = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        every.addAll(FileTags.counts().keySet());
        for (String usual : new String[]{"Important", "Work", "Personal"}) every.add(L.t(usual));
        java.util.Set<String> on = ticked;
        if (on == null) {
            on = new java.util.LinkedHashSet<>(FileTags.of(files.get(0)));
            for (File f : files) on.retainAll(FileTags.of(f));
        }
        every.addAll(on);
        final java.util.Set<String> chosen = on;
        final java.util.Set<String> had = new java.util.HashSet<>(FileTags.of(files.get(0)));
        for (File f : files) had.retainAll(FileTags.of(f));
        Sheet s = new Sheet(this, L.t("Tags"));
        for (String tag : every)
            s.check(tag).setChecked(chosen.contains(tag));
        java.util.List<android.widget.CheckBox> boxes = s.checks();
        Runnable read = () -> {
            for (android.widget.CheckBox box : boxes)
                if (box.isChecked()) chosen.add(box.getText().toString());
                else chosen.remove(box.getText().toString());
        };
        s.button(L.t("New tag"), false, () -> {
            read.run();
            Sheet.input(this, L.t("New tag"), "", false, value -> {
                String name = value.trim();
                if (!name.isEmpty()) chosen.add(name);
                tagSheet(files, chosen);
            });
        });
        s.button(L.t("OK"), true, () -> {
            read.run();
            for (File f : files) {
                // Tags that only some of them had are left as they were.
                java.util.LinkedHashSet<String> tags = new java.util.LinkedHashSet<>(FileTags.of(f));
                tags.removeAll(had);
                tags.addAll(chosen);
                FileTags.set(this, f, new ArrayList<>(tags));
            }
            current().clearSelection();
            for (Panel p : panels) p.refresh();
        });
        s.show();
    }

    private void showTags() {
        java.util.Map<String, Integer> counts = FileTags.counts();
        Sheet s = new Sheet(this, L.t("Tags"));
        if (counts.isEmpty()) s.message(L.t("Hold a file or folder and choose Tags."));
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet())
            s.item(R.drawable.ic_palette, e.getKey() + "   ·   " + e.getValue(), () -> Opener.screen(this,
                    new Intent(this, CategoryActivity.class).putExtra("tag", e.getKey()).putExtra("title", "Tags")));
        s.show();
    }

    /** The folders waiting for the picture the person is choosing. */
    private final List<File> iconFor = new ArrayList<>();
    private static final int PICK_ICON = 41;

    private void folderIcon(List<File> folders) {
        new Sheet(this, L.t("Folder icon"))
                .message(L.t("It is saved inside the folder, so it goes wherever the folder goes."))
                .item(R.drawable.ic_image, L.t("Choose a picture"), () -> {
                    iconFor.clear();
                    iconFor.addAll(folders);
                    Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                    try {
                        startActivityForResult(pick, PICK_ICON);
                    } catch (android.content.ActivityNotFoundException none) {
                        toast("Could not set the icon");
                    }
                })
                .item(R.drawable.ic_palette, L.t("Choose a color"), () -> folderColor(folders))
                .item(R.drawable.ic_close, L.t("Remove icon and color"), () -> setIcon(folders, null))
                .show();
    }

    private static final String[] COLOR_NAMES = {"Red", "Orange", "Gold", "Green", "Teal", "Blue", "Silver", "Graphite"};
    private static final int[] COLORS = {0xFFE5484D, 0xFFF08A24, 0xFFD9A92E, 0xFF35A66B, 0xFF1FA7A0, 0xFF3B82F6, 0xFFB8C2CF, 0xFF6B7280};

    private void folderColor(List<File> folders) {
        List<Sheet.Tile> tiles = new ArrayList<>();
        for (int i = 0; i < COLORS.length; i++) {
            final int color = COLORS[i];
            tiles.add(new Sheet.Tile(FileIcon.folder("", color, false, color), L.t(COLOR_NAMES[i]), () -> setColor(folders, color), null));
        }
        new Sheet(this, L.t("Choose a color")).tiles(tiles, 4).show();
    }

    private void setColor(List<File> folders, int color) {
        current().clearSelection();
        android.content.Context app = getApplicationContext();
        worker.execute(() -> {
            String error = null;
            try {
                for (File folder : folders) {
                    FolderIcons.setColor(folder, color);
                    History.add(app, L.f("Color set on %s", folder.getName()), Places.name(folder.getParentFile()), "");
                }
            } catch (IOException e) {
                error = "Could not set the icon";
            }
            final String message = error;
            main.post(() -> {
                if (isDestroyed()) return;
                if (message != null) toast(message);
                for (Panel p : panels) p.refresh();
            });
        });
    }

    // ---------- folder templates ----------

    private void saveTemplate(File folder) {
        current().clearSelection();
        Sheet.input(this, L.t("Template name"), folder.getName(), false, name -> {
            if (Templates.save(this, name, folder)) toast("Template saved");
            else toast("Could not create it");
        });
    }

    private void fromTemplate() {
        Sheet s = new Sheet(this, L.t("From a template"));
        for (Templates.Template t : Templates.list(this))
            s.item(R.drawable.ic_folder, t.name, () -> Sheet.input(this, L.t("Folder name"), t.name, false, value -> {
                String n = value.trim();
                File made = new File(current().dir, n);
                if (!validName(n) || !Templates.create(t, made)) toast("Could not create it");
                else History.add(this, L.f("Created %s", n), Places.name(current().dir), "");
                current().refresh();
            }), t.own ? () -> new Sheet(this, t.name)
                    .item(R.drawable.ic_delete, L.t("Delete template"), () -> Templates.remove(this, t.name)).show() : () -> { });
        s.show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_ICON || result != RESULT_OK || data == null || data.getData() == null || iconFor.isEmpty()) return;
        setIcon(new ArrayList<>(iconFor), data.getData());
        iconFor.clear();
    }

    /** Gives the folders this picture, or takes their icon away when there is none. */
    private void setIcon(List<File> folders, android.net.Uri picture) {
        current().clearSelection();
        android.content.Context app = getApplicationContext();
        worker.execute(() -> {
            String error = null;
            try {
                android.graphics.Bitmap b = null;
                if (picture != null) {
                    b = readPicture(picture);
                    if (b == null) throw new IOException("Could not set the icon");
                }
                for (File folder : folders) {
                    if (b == null) FolderIcons.remove(folder);
                    else FolderIcons.set(folder, b);
                    History.add(app, L.f(b == null ? "Icon removed from %s" : "Icon set on %s", folder.getName()), Places.name(folder.getParentFile()), "");
                }
            } catch (Exception | OutOfMemoryError e) {
                error = "Could not set the icon";
            }
            final String message = error;
            main.post(() -> {
                if (isDestroyed()) return;
                if (message != null) toast(message);
                for (Panel p : panels) p.refresh();
            });
        });
    }

    private android.graphics.Bitmap readPicture(android.net.Uri from) throws IOException {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (java.io.InputStream in = getContentResolver().openInputStream(from)) {
            android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
        o.inSampleSize = 1;
        while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 256) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        try (java.io.InputStream in = getContentResolver().openInputStream(from)) {
            return android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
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
        File dir = current().dir;
        String own = "sort:" + dir.getPath();
        Sheet s = new Sheet(this, L.t("Sort by"));
        CheckBox onlyHere = new CheckBox(this);
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            s.choice(L.t(names[i]), Panel.sortMode(this, dir) == i, () -> {
                android.content.SharedPreferences.Editor edit = Ui.prefs(this).edit();
                if (onlyHere.isChecked()) edit.putInt(own, mode);
                else edit.remove(own).putInt("sort", mode);
                edit.apply();
                for (Panel p : panels) p.refresh();
            });
        }
        onlyHere.setText(L.t("Only for this folder"));
        onlyHere.setTextColor(Ui.subtext);
        onlyHere.setChecked(Ui.prefs(this).contains(own));
        onlyHere.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        box.addView(onlyHere);
        s.view(box).show();
    }

    private void places() {
        File home = Places.home(), here = current().dir;
        java.util.List<Sheet.Tile> tiles = new ArrayList<>();
        tiles.add(new Sheet.Tile(FileIcon.folder("0", current().color, false, current().color), L.t("Internal storage"),
                () -> current().open(home), null));
        for (File v : Places.volumes(this))
            tiles.add(new Sheet.Tile(FileIcon.folder("", current().color, false, current().color), L.t("SD card") + " " + v.getName(),
                    () -> current().open(v), null));
        for (Places.Place p : Places.list(this)) {
            File f = p.file;
            if (!f.exists()) continue;
            tiles.add(new Sheet.Tile(FileIcon.of(f, f.isDirectory(), current().color, false), p.name, () -> {
                if (f.isDirectory()) current().open(f);
                else current().reveal(f);
            }, () -> editPlace(p)));
        }
        if (Places.trash().isDirectory())
            tiles.add(new Sheet.Tile(FileIcon.folder("", 0xFF737C85, false, Ui.accent), L.t("Trash"),
                    () -> current().open(Places.trash()), null));
        Sheet s = new Sheet(this, L.t("Places"));
        s.message(L.f("%s free", Ui.size(home.getFreeSpace())) + "  ·  " + L.t("Hold a place to edit it"));
        s.tiles(tiles, 4);
        if (!Remote.is(here) && !Places.has(this, here) && !here.equals(home))
            s.item(R.drawable.ic_add, L.t("Add this folder"), () -> { Places.add(this, here); places(); });
        s.item(R.drawable.ic_palette, L.t("Tags"), this::showTags);
        s.item(R.drawable.ic_folder, L.t("Add another folder…"), () -> pickPlace(Remote.is(here) ? home : here));
        s.item(R.drawable.ic_refresh, L.t("Restore default places"), () -> { Places.restore(this); places(); });
        s.show();
    }

    private void editPlace(Places.Place p) {
        File f = p.file;
        Sheet s = new Sheet(this, p.name).message(shorten(f));
        if (f.isDirectory()) s.item(R.drawable.ic_move, L.t("Open in other panel"), () -> openInOther(f));
        s.item(R.drawable.ic_edit, L.t("Rename"), () -> Sheet.input(this, L.t("Rename"), p.name, false, value -> {
            Places.rename(this, f, value);
            places();
        }));
        s.item(R.drawable.ic_up, L.t("Move earlier"), () -> { Places.shift(this, f, -1); places(); });
        s.item(R.drawable.ic_down, L.t("Move later"), () -> { Places.shift(this, f, 1); places(); });
        s.item(R.drawable.ic_close, L.t("Remove from Places"), () -> { Places.remove(this, f); places(); });
        s.show();
    }

    /** Walks through folders until the wanted one is chosen. */
    private void pickPlace(File at) {
        Sheet s = new Sheet(this, Places.name(at));
        if (!at.equals(Places.home()) && at.getParentFile() != null && at.getParentFile().canRead())
            s.item(R.drawable.ic_up, L.t("Up one level"), () -> pickPlace(at.getParentFile()));
        File[] inside = at.listFiles(f -> f.isDirectory() && !f.getName().startsWith("."));
        if (inside != null) {
            java.util.Arrays.sort(inside, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : inside) s.item(R.drawable.ic_folder, f.getName(), () -> pickPlace(f));
        }
        s.button(L.t("Cancel"), false, this::places);
        s.button(L.t("Add"), true, () -> { Places.add(this, at); places(); });
        s.show();
    }

    // ---------- operations ----------

    private interface Job { void run(AtomicBoolean cancel, FileOps.Progress p) throws Exception; }

    /** A short job that the next step waits for, shown in a box over the screen. */
    private void run(String name, Job job) { run(name, job, null); }

    private void run(String name, Job job, Runnable then) {
        if (busy) return;
        busy = true;
        AtomicBoolean cancel = new AtomicBoolean();
        Sheet sheet = new Sheet(this, name);
        sheet.dialog.setCancelable(false);
        ProgressBar bar = new ProgressBar(this);
        sheet.view(bar);
        sheet.addButton(L.t("Cancel"), false).setOnClickListener(v -> cancel.set(true));
        sheet.show();
        worker.execute(() -> {
            String error = null;
            try {
                job.run(cancel, n -> { });
            } catch (Throwable e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String message = error;
            main.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                sheet.dialog.dismiss();
                current().clearSelection();
                if (message != null) new Sheet(this, L.t("Not completed")).message(L.t(message)).button(L.t("OK"), true, null).show();
                else if (then != null && !cancel.get()) then.run();
            });
        });
    }

    /** A long job: it joins the task list and the phone stays free to use. */
    private Tasks.Task job(String title, String detail, Tasks.Job work) {
        current().clearSelection();
        if (Build.VERSION.SDK_INT >= 33 && !Ui.prefs(this).getBoolean("asked_notices", false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Ui.prefs(this).edit().putBoolean("asked_notices", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
        Tasks.Task t = Tasks.add(this, title, detail, work);
        showDock();
        return t;
    }

    private static String summary(List<File> files) {
        return files.size() == 1 ? files.get(0).getName() : L.f("%d items", files.size());
    }

    /** Copies or moves, asking only about names that already exist. */
    private void transfer(List<File> files, File dest, boolean move) {
        boolean here = true, clash = false;
        for (File f : files) {
            if (!dest.equals(f.getParentFile())) here = false;
            if (new File(dest, f.getName()).exists()) clash = true;
        }
        // Into the folder they are already in: a copy gets a new name, a move has nothing to do.
        if (here && move) { toast("They are already in this folder"); return; }
        if (!clash || here) { doTransfer(files, dest, move, FileOps.KEEP_BOTH); return; }
        new Sheet(this, L.t("Some names already exist"))
                .item(R.drawable.ic_copy, L.t("Keep both"), () -> doTransfer(files, dest, move, FileOps.KEEP_BOTH))
                .item(R.drawable.ic_check, L.t("Replace existing"), () -> doTransfer(files, dest, move, FileOps.REPLACE))
                .item(R.drawable.ic_next, L.t("Skip existing"), () -> doTransfer(files, dest, move, FileOps.SKIP))
                .item(R.drawable.ic_close, L.t("Cancel"), () -> { })
                .show();
    }

    private void doTransfer(List<File> files, File dest, boolean move, int conflict) {
        List<String> made = new ArrayList<>();
        List<File[]> back = new ArrayList<>();
        boolean far = Remote.is(dest);
        for (File f : files) far |= Remote.is(f);
        File room = getCacheDir();
        String title = L.f(move ? "Moving %s" : "Copying %s", summary(files));
        if (far) {
            Tasks.Task t = job(title, L.f("To: %s", shorten(dest)), (cancel, p) ->
                    RemoteOps.transfer(room, files, dest, move, conflict, cancel, p, made));
            t.where = dest;
            t.names = made;
            return;
        }
        Tasks.Task t = job(title, L.f("To: %s", shorten(dest)), (cancel, p) -> {
            long total = 0;
            for (File f : files) total += FileOps.sizeOf(f, cancel);
            p.total(total);
            for (File f : files) {
                boolean replaced = new File(dest, f.getName()).exists();
                File arrived = FileOps.transfer(f, dest, move, conflict, cancel, p);
                if (arrived == null) continue;
                made.add(arrived.getName());
                if (move && !(conflict == FileOps.REPLACE && replaced)) back.add(new File[]{arrived, f});
            }
        });
        t.where = dest;
        t.names = made;
        if (move) t.undo = putBack(back);
    }

    /** Takes moved files back to where they were, never over anything. */
    private static Tasks.Job putBack(List<File[]> moved) {
        return (cancel, p) -> {
            for (File[] pair : moved) {
                FileOps.check(cancel);
                File now = pair[0], was = pair[1];
                if (!now.exists()) continue;
                File to = FileOps.unique(was);
                if (to.getParentFile() != null && !to.getParentFile().isDirectory() && !to.getParentFile().mkdirs())
                    throw new IOException("Could not put it back");
                if (!now.renameTo(to)) throw new IOException("Could not put it back");
                FileTags.moved(now, to);
            }
        };
    }

    private void send(boolean move) {
        List<File> files = chosen();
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
            current().clearSelection();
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
        List<File> files = chosen();
        if (!files.isEmpty() && Remote.is(files.get(0))) {
            deleteThere(files);
            return;
        }
        String home = Places.home().getPath() + "/";
        boolean canTrash = true;
        for (File f : files) if (!f.getPath().startsWith(home) || f.getPath().startsWith(Places.trash().getPath())) canTrash = false;
        Sheet s = new Sheet(this, L.f("Delete %d item(s)?", files.size()));
        s.message(L.t("Trash keeps them recoverable. Deleting forever cannot be undone."));
        s.button(L.t("Cancel"), false, null);
        TextView forever = s.addButton(L.t("Delete forever"), !canTrash);
        if (canTrash) forever.setTextColor(0xFFE5707B);
        forever.setOnClickListener(v -> {
            s.dialog.dismiss();
            job(L.f("Deleting %s", summary(files)), "", (cancel, p) -> {
                for (File f : files) FileOps.delete(f, cancel, p);
            });
        });
        if (canTrash) s.button(L.t("To Trash"), true, () -> {
            List<File[]> back = new ArrayList<>();
            Tasks.Task t = job(L.f("Moving %s to Trash", summary(files)), "", (cancel, p) -> {
                File trash = Places.trash();
                if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create Trash");
                for (File f : files) {
                    File there = FileOps.transfer(f, trash, true, FileOps.KEEP_BOTH, cancel, p);
                    if (there != null) back.add(new File[]{there, f});
                }
            });
            t.undo = putBack(back);
        });
        s.show();
    }

    private static boolean validName(String n) {
        return !n.isEmpty() && !n.contains("/") && !n.equals(".") && !n.equals("..");
    }

    private void rename(File f) {
        Sheet.input(this, L.t("Rename"), f.getName(), false, value -> {
            String n = value.trim();
            if (Remote.is(f)) {
                Remote r = Remote.of(f);
                if (!validName(n)) toast("Invalid name");
                else run(L.t("Rename"), (cancel, p) -> Devices.requester(r.device).rename(r.rel, n), () -> {
                    History.add(this, L.f("Renamed %s", f.getName()), n + "  ·  " + Devices.name(r.device), "");
                    current().refresh();
                });
                return;
            }
            File to = new File(f.getParentFile(), n);
            boolean wasPinned = Places.isPinned(this, f);
            if (!validName(n)) toast("Invalid name");
            else if (to.exists() && !n.equalsIgnoreCase(f.getName())) toast("That name already exists");
            else if (!f.renameTo(to)) toast("Could not rename");
            else {
                History.add(this, L.f("Renamed %s", f.getName()), to.getName(), "");
                Places.moved(this, f, to);
                if (wasPinned) {
                    Places.toggle(this, f);
                    Places.toggle(this, to);
                }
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
        if (!Remote.is(current().dir))
            tiles.add(new Sheet.Tile(FileIcon.folder("", 0xFFB8C2CF, false, color), L.t("From a template"), this::fromTemplate, null));
        new Sheet(this, L.t("New")).tiles(tiles, tiles.size() == 4 ? 4 : 3).show();
    }

    private void createNamed(boolean folder, String suggestion, String hint) {
        Sheet.input(this, hint, suggestion, false, value -> {
            String n = value.trim();
            // A name typed without an ending keeps the kind that was chosen.
            if (!folder && !n.isEmpty() && !n.contains("."))
                n += suggestion.substring(suggestion.lastIndexOf('.'));
            if (Remote.is(current().dir)) {
                createThere(Remote.of(current().dir), n, folder);
                return;
            }
            File f = new File(current().dir, n);
            boolean ok = false;
            if (validName(n) && !f.exists()) {
                try { ok = folder ? f.mkdir() : f.createNewFile(); } catch (IOException ignored) { }
            }
            if (!ok) toast("Could not create it");
            else History.add(this, L.f("Created %s", f.getName()), Places.name(f.getParentFile()), "");
            current().refresh();
            if (ok && !folder) Opener.screen(this, new Intent(this, EditorActivity.class).putExtra("path", f.getPath()));
        });
    }

    // ---------- on another device ----------

    private void createThere(Remote where, String name, boolean folder) {
        if (!validName(name)) { toast("Invalid name"); return; }
        File room = new File(getCacheDir(), "new-" + System.nanoTime());
        run(L.t("New"), (cancel, p) -> {
            if (folder) {
                Devices.requester(where.device).mkdir(where.rel, name);
                return;
            }
            File empty = new File(room, name);
            try {
                if (!room.mkdirs() || !empty.createNewFile()) throw new IOException(L.t("Could not create it"));
                Devices.requester(where.device).upload(empty, where.rel, cancel, n -> { });
            } finally {
                empty.delete();
                room.delete();
            }
        }, () -> current().refresh());
    }

    private void deleteThere(List<File> files) {
        Sheet s = new Sheet(this, L.f("Delete %d item(s)?", files.size()));
        s.message(L.f("They go to the Trash of %s.", Devices.name(Remote.of(files.get(0)).device)));
        s.button(L.t("Cancel"), false, null);
        s.button(L.t("To Trash"), true, () -> {
            Panel from = current();
            job(L.f("Deleting %s", summary(files)), "", (cancel, p) -> {
                for (File f : files) {
                    FileOps.check(cancel);
                    Remote r = Remote.of(f);
                    p.on(r.getName());
                    Devices.requester(r.device).delete(r.rel);
                    main.post(() -> from.forget(f));
                }
            });
        });
        s.show();
    }

    /** A file over there is brought here first; what opens is a copy. */
    private void openThere(Remote file) {
        if (Ui.isArchive(file)) { toast("Copy it to this phone to open it"); return; }
        if (Ui.kind(file) == Ui.VIDEO && Ui.prefs(this).getBoolean("builtin", true)) {
            // A film is played from where it is, without fetching it first.
            startActivity(new Intent(this, VideoActivity.class).putExtra("path", file.getPath()));
            return;
        }
        File room = new File(getCacheDir(), "remote/" + Integer.toHexString(file.getPath().hashCode()));
        File copy = new File(room, file.getName());
        run(L.f("Getting %s", file.getName()), (cancel, p) -> {
            if (!room.isDirectory() && !room.mkdirs()) throw new IOException(L.t("Not enough space"));
            Devices.requester(file.device).download(file.rel, copy, cancel, n -> { });
        }, () -> {
            if (Ui.isText(copy)) {
                copyOpened = copy;
                copyFrom = file;
                copyStamp = copy.lastModified();
                copyLength = copy.length();
            }
            Opener.open(this, copy);
        });
    }

    /** After editing such a copy, the changes can go back; the old version stays in that device's Trash. */
    private void offerToSendBack() {
        File copy = copyOpened;
        Remote from = copyFrom;
        if (copy == null || !copy.isFile() || (copy.lastModified() == copyStamp && copy.length() == copyLength)) return;
        copyStamp = copy.lastModified();
        copyLength = copy.length();
        new Sheet(this, from.getName())
                .message(L.f("Save your changes to %s?", Devices.name(from.device)))
                .button(L.t("Not now"), false, null)
                .button(L.t("Save"), true, () -> run(L.t("Save"), (cancel, p) -> {
                    com.atlascompany.aura.link.Requester other = Devices.requester(from.device);
                    String folder = Remote.of(from.getParentFile()).rel;
                    // The new version arrives first; only then does the old one leave.
                    String sent = other.upload(copy, folder, cancel, n -> { });
                    if (!sent.equals(from.getName())) {
                        other.delete(from.rel);
                        other.rename(Remote.join(folder, sent), from.getName());
                    }
                }, () -> current().refresh()))
                .show();
    }

    private void gather(List<File> files) {
        Sheet.input(this, L.t("Folder name"), "", false, value -> {
            String n = value.trim();
            File folder = new File(current().dir, n);
            if (!validName(n) || folder.exists() || !folder.mkdir()) { toast("Could not create it"); return; }
            doTransfer(files, folder, true, FileOps.KEEP_BOTH);
        });
    }

    /** What was gathered, with everything that can be done to all of it at once. */
    private void dropZone() {
        List<File> files = DropZone.list(this);
        Sheet s = new Sheet(this, L.t("Drop Zone") + (files.isEmpty() ? "" : "   ·   " + files.size()));
        if (files.isEmpty()) {
            s.message(L.t("Select files anywhere, then More → Add to Drop Zone. Files shared to Aura from other apps land here too."));
            s.button(L.t("OK"), true, null).show();
            return;
        }
        File dir = current().dir;
        s.message(L.f("To: %s", shorten(dir)));
        s.item(R.drawable.ic_copy, L.t("Copy here"), () -> transfer(files, dir, false));
        s.item(R.drawable.ic_move, L.t("Move here"), () -> transfer(files, dir, true));
        s.item(R.drawable.ic_archive, L.t("Compress to ZIP"), () -> compress(files));
        s.item(R.drawable.ic_share, L.t("Share"), () -> share(files));
        for (String id : Devices.available())
            s.item(R.drawable.ic_computer, L.f("Send to %s", Devices.name(id)), () -> dropOn(files, id));
        s.item(R.drawable.ic_close, L.t("Empty the Drop Zone"), () -> DropZone.clear(this));
        for (File f : files)
            s.item(f.isDirectory() ? R.drawable.ic_folder : R.drawable.ic_file, f.getName(), () -> new Sheet(this, f.getName())
                    .item(R.drawable.ic_folder, L.t("Show in folder"), () -> showInFolder(f))
                    .item(R.drawable.ic_close, L.t("Take out"), () -> {
                        DropZone.remove(this, f);
                        dropZone();
                    })
                    .show());
        s.show();
    }

    /** Sends straight into the other device's "Aura Drop" folder, without opening it first. */
    private void dropOn(List<File> files, String device) {
        List<String> made = new ArrayList<>();
        File room = getCacheDir();
        job(L.f("Sending %s", summary(files)), L.f("To: %s", Devices.name(device)), (cancel, p) -> {
            com.atlascompany.aura.link.Requester other = Devices.requester(device);
            boolean there = false;
            for (com.atlascompany.aura.link.Requester.Item i : other.list("").items)
                there |= i.folder && i.name.equals(DropZone.FOLDER);
            if (!there) other.mkdir("", DropZone.FOLDER);
            RemoteOps.transfer(room, files, Remote.root(device).child(DropZone.FOLDER, true), false, FileOps.KEEP_BOTH, cancel, p, made);
        });
    }

    private void compress() { compress(new ArrayList<>(current().selected)); }

    private void compress(List<File> files) { compress(files, ".zip"); }

    private void compress(List<File> files, String type) {
        File dir = current().dir;
        String base = files.size() == 1 ? files.get(0).getName() : dir.getName();
        Sheet.input(this, L.t(type.equals(".7z") ? "7z name" : "ZIP name"), base + type, false, name ->
                Sheet.input(this, L.t("Password (leave empty for none)"), "", true, password -> {
                    String n = name.trim();
                    if (!validName(n)) { toast("Invalid name"); return; }
                    if (!n.toLowerCase().endsWith(type)) n += type;
                    if (Remote.is(dir)) {
                        compressThere(files, Remote.of(dir), n, password);
                        return;
                    }
                    File out = FileOps.unique(new File(dir, n));
                    Tasks.Task t = job(L.f("Compressing %s", summary(files)), out.getName(),
                            (cancel, p) -> Archives.pack(files, out, password, cancel, p));
                    t.where = dir;
                    t.names = java.util.Collections.singletonList(out.getName());
                }));
    }

    /** The files come here, are zipped, and the archive goes back beside them. */
    private void compressThere(List<File> files, Remote where, String name, String password) {
        File cache = getCacheDir();
        List<String> made = new ArrayList<>();
        Tasks.Task t = job(L.f("Compressing %s", summary(files)), name, (cancel, p) ->
                RemoteOps.compress(cache, files, where, name, password, cancel, p, made));
        t.where = where;
        t.names = made;
    }

    /** The archive comes here, is opened, and what was inside goes back beside it. */
    private void extractThere(Remote archive) {
        Sheet.input(this, L.t("Password (leave empty for none)"), "", true, password -> {
            File cache = getCacheDir();
            List<String> made = new ArrayList<>();
            Tasks.Task t = job(L.f("Extracting %s", archive.getName()), L.f("To: %s", archive.getParentFile().getName()),
                    (cancel, p) -> RemoteOps.extract(cache, archive, password, cancel, p, made));
            t.where = archive.getParentFile();
            t.names = made;
        });
    }

    private void imageTools(List<File> files) {
        new Sheet(this, L.t("Edit images"))
                .message(L.t("New copies are made; the originals stay as they are."))
                .item(R.drawable.ic_repeat, L.t("Rotate right"), () -> editImages(files, null, 0, 90))
                .item(R.drawable.ic_repeat, L.t("Rotate left"), () -> editImages(files, null, 0, 270))
                .item(R.drawable.ic_grid, L.t("Resize"), () -> {
                    Sheet sizes = new Sheet(this, L.t("Longest side"));
                    for (int side : new int[]{2560, 1920, 1280, 640})
                        sizes.item(R.drawable.ic_grid, side + " px", () -> editImages(files, null, side, 0));
                    sizes.show();
                })
                .item(R.drawable.ic_file, L.t("Convert to JPG"), () -> editImages(files, "jpg", 0, 0))
                .item(R.drawable.ic_file, L.t("Convert to PNG"), () -> editImages(files, "png", 0, 0))
                .item(R.drawable.ic_file, L.t("Convert to WebP"), () -> editImages(files, "webp", 0, 0))
                .show();
    }

    private void editImages(List<File> files, String format, int side, int turn) {
        File dir = current().dir;
        List<String> made = new ArrayList<>();
        android.content.Context app = getApplicationContext();
        Tasks.Task t = job(L.t("Edit images"), summary(files), (cancel, p) -> {
            p.total(files.size());
            List<String> paths = new ArrayList<>();
            try {
                for (File f : files) {
                    FileOps.check(cancel);
                    p.on(f.getName());
                    File out = Images.edit(f, format, side, turn);
                    made.add(out.getName());
                    paths.add(out.getPath());
                    p.add(1);
                }
            } finally {
                if (!paths.isEmpty()) android.media.MediaScannerConnection.scanFile(app, paths.toArray(new String[0]), null, null);
            }
        });
        t.where = dir;
        t.names = made;
    }

    private void organize(List<File> files) {
        new Sheet(this, L.t("Organize into folders"))
                .item(R.drawable.ic_grid, L.t("By type"), () -> organize(files, null))
                .item(R.drawable.ic_sort, L.t("By month"), () -> organize(files, "yyyy-MM"))
                .item(R.drawable.ic_sort, L.t("By year"), () -> organize(files, "yyyy"))
                .show();
    }

    /** by is a date pattern for the folder names, or null to sort by kind of file. */
    private void organize(List<File> files, String by) {
        File dir = current().dir;
        String other = L.t("Other");
        List<File[]> moved = new ArrayList<>();
        Tasks.Task t = job(L.t("Organize into folders"), summary(files), (cancel, p) -> {
            p.total(files.size());
            for (File f : files) {
                FileOps.check(cancel);
                p.on(f.getName());
                String name = by == null ? Automations.sortFolder(f)
                        : new java.text.SimpleDateFormat(by, java.util.Locale.ROOT).format(new java.util.Date(f.lastModified()));
                File to = new File(f.getParentFile(), name == null ? other : name);
                if (!to.isDirectory() && !to.mkdirs()) throw new java.io.IOException(L.t("Could not create it"));
                File arrived = FileOps.transfer(f, to, true, FileOps.KEEP_BOTH, cancel, x -> { });
                if (arrived != null) moved.add(new File[]{f, arrived});
                p.add(1);
            }
        });
        t.where = dir;
        t.undo = (cancel, p) -> {
            for (File[] pair : moved) {
                File back = FileOps.unique(pair[0]);
                if (pair[1].exists()) {
                    if (!pair[1].renameTo(back)) throw new java.io.IOException(L.t("Could not move it back"));
                    FileTags.moved(pair[1], back);
                }
                // The folder made for them goes too, once it is empty.
                pair[1].getParentFile().delete();
            }
        };
    }

    /** Shown once, the first time the files are on screen. */
    private void welcome() {
        if (Ui.prefs(this).getBoolean("welcomed", false)) return;
        Ui.prefs(this).edit().putBoolean("welcomed", true).apply();
        new Sheet(this, L.t("Welcome to Aura Explorer"))
                .message(L.t("Swipe to change panel.") + "\n\n" + L.t("Pinch to change between list and grid.")
                        + "\n\n" + L.t("Hold a file and slide to select several.") + "\n\n"
                        + L.t("Vault, clipboard, Drop Zone and automations are in the menu, under Tools."))
                .button(L.t("Start"), true, null)
                .show();
    }

    /** Files from another device are fetched first, then offered to the other apps. */
    private void share(List<File> files) {
        List<File> far = new ArrayList<>();
        for (File f : files) if (Remote.is(f) && f.isFile()) far.add(f);
        if (far.isEmpty()) {
            Opener.share(this, files);
            return;
        }
        File room = new File(getCacheDir(), "share");
        List<File> here = new ArrayList<>();
        run(L.f("Getting %s", summary(far)), (cancel, p) -> {
            // What was shared before has been read by now.
            FileOps.delete(room, new AtomicBoolean(), x -> { });
            RemoteOps.fetch(far, room, cancel, p, here);
        }, () -> Opener.share(this, here));
    }

    /** Shows what is inside, the way an archive manager does; nothing is extracted yet. */
    private void browse(File archive) {
        ArrayList<String> others = new ArrayList<>();
        ArrayList<Integer> numbers = new ArrayList<>();
        for (int i = 0; i < panels.length; i++) {
            if (i == active) continue;
            others.add(panels[i].dir.getPath());
            numbers.add(i + 1);
        }
        current().clearSelection();
        Opener.screen(this, new Intent(this, ArchiveActivity.class).putExtra("path", archive.getPath())
                .putExtra("fromPanels", true)
                .putStringArrayListExtra("panelDirs", others).putIntegerArrayListExtra("panelNumbers", numbers));
    }

    private void extract(File archive) {
        String folder = Archives.folderName(archive);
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
        Tasks.Task t = job(L.f("Extracting %s", archive.getName()), L.f("To: %s", shorten(dest)),
                (cancel, p) -> Archives.extract(archive, dest, password, cancel, p));
        t.where = parent;
        t.names = java.util.Collections.singletonList(dest.getName());
    }

    // ---------- the task list at the bottom ----------

    private void buildDock(LinearLayout root) {
        dock = Ui.column(this);
        dock.setBackground(Ui.round(this, Ui.surface, Ui.alpha(Ui.accent, 0x55), 16));
        dock.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        LinearLayout top = Ui.row(this);
        dockTitle = Ui.medium(this, "", 12.5f, Ui.text);
        dockTitle.setSingleLine();
        dockTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        top.addView(dockTitle, new LinearLayout.LayoutParams(0, -2, 1));
        dockState = Ui.label(this, "", 12, Ui.subtext);
        dockState.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 4), 0);
        top.addView(dockState);
        dockAction = Ui.medium(this, "", 12.5f, Ui.accent);
        dockAction.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        top.addView(dockAction);
        dock.addView(top);
        dockBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        dockBar.setMax(100);
        dock.addView(dockBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 10)));
        dock.setOnClickListener(v -> TasksSheet.show(this));
        dock.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 14), Ui.dp(this, 4));
        root.addView(dock, lp);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() { showDock(); }
    };

    private final Runnable forget = () -> { snack = null; showDock(); };

    /** Progress while there is work; for a few seconds afterwards, how it ended. */
    private void showDock() {
        if (dock == null) return;
        main.removeCallbacks(tick);
        Tasks.Task t = Tasks.current();
        if (t != null) {
            dock.setVisibility(View.VISIBLE);
            dockTitle.setText(t.title);
            int percent = t.percent(), more = Tasks.waiting() - (t.state == Tasks.WAITING ? 1 : 0);
            dockState.setText((t.paused ? L.t("Paused") + "  " : "") + (percent < 0 ? "" : percent + "%") + (more > 0 ? "  +" + more : ""));
            dockAction.setText(L.t("Cancel"));
            dockAction.setOnClickListener(v -> t.cancel.set(true));
            dockBar.setVisibility(View.VISIBLE);
            dockBar.setIndeterminate(percent < 0);
            if (percent >= 0) dockBar.setProgress(percent);
            if (resumed) main.postDelayed(tick, 250);
        } else if (snack != null) {
            Tasks.Task done = snack;
            dock.setVisibility(View.VISIBLE);
            dockBar.setVisibility(View.GONE);
            dockTitle.setText((done.state == Tasks.DONE ? "✓  " : "") + done.title);
            dockState.setText(done.state == Tasks.CANCELLED ? L.t("Cancelled") : "");
            boolean undo = done.state == Tasks.DONE && done.undo != null;
            dockAction.setText(undo ? L.t("Undo") : "");
            dockAction.setOnClickListener(undo ? v -> {
                Tasks.Job back = done.undo;
                done.undo = null;
                snack = null;
                if (back != null) job(L.t("Undo"), done.detail, back);
            } : null);
            dockAction.setClickable(undo);
        } else dock.setVisibility(View.GONE);
    }

    /** Tells about jobs that ended since the last look and shows their results. */
    private void report() {
        if (!resumed) return;
        List<Tasks.Task> ended = new ArrayList<>();
        for (Tasks.Task t : Tasks.list()) if (t.finished() && !t.told) {
            t.told = true;
            ended.add(t);
        }
        if (!ended.isEmpty()) {
            Panel.FOLDER_SIZES.clear();
            for (Panel p : panels) {
                if (p.searching) {
                    p.dropGone();
                    continue;
                }
                List<String> arrived = new ArrayList<>();
                for (Tasks.Task t : ended) if (t.names != null && p.dir.equals(t.where)) arrived.addAll(t.names);
                p.selected.removeIf(f -> !f.exists());
                if (arrived.isEmpty()) p.refresh();
                else p.flash(arrived);
            }
            for (Tasks.Task t : ended) {
                if (t.state == Tasks.FAILED) new Sheet(this, L.t("Not completed")).message(t.title + "\n\n" + L.t(t.error))
                        .button(L.t("OK"), true, null).show();
                else snack = t;
            }
            main.removeCallbacks(forget);
            main.postDelayed(forget, 5000);
            update();
        }
        showDock();
    }

    // ---------- the music that is playing ----------

    private void buildMini(LinearLayout root) {
        mini = Ui.row(this);
        mini.setBackground(Ui.round(this, Ui.raised, Ui.alpha(Ui.accent, 0x55), 18));
        mini.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        ImageView note = new ImageView(this);
        note.setImageResource(R.drawable.ic_audio);
        note.setColorFilter(Ui.on(Ui.accent));
        note.setBackground(Ui.round(this, Ui.accent, 0, 12));
        int p = Ui.dp(this, 8);
        note.setPadding(p, p, p, p);
        mini.addView(note, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
        LinearLayout words = Ui.column(this);
        words.setPadding(Ui.dp(this, 10), 0, 0, 0);
        miniTitle = Ui.medium(this, "", 12.5f, Ui.text);
        miniTitle.setSingleLine();
        miniTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        miniSub = Ui.label(this, "", 11, Ui.subtext);
        miniSub.setSingleLine();
        words.addView(miniTitle);
        words.addView(miniSub);
        mini.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        miniPlay = Ui.iconButton(this, R.drawable.ic_pause, "Play or pause", v -> {
            if (media == null) return;
            if (media.isPlaying()) media.pause();
            else media.play();
        });
        ImageView next = Ui.iconButton(this, R.drawable.ic_next, "Next song", v -> { if (media != null) media.seekToNext(); });
        ImageView stop = Ui.iconButton(this, R.drawable.ic_close, "Stop music", v -> {
            if (media == null) return;
            media.stop();
            media.clearMediaItems();
        });
        for (ImageView b : new ImageView[]{miniPlay, next, stop}) mini.addView(b, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        mini.setContentDescription(L.t("Now playing"));
        mini.setOnClickListener(v -> Opener.screen(this, new Intent(this, AudioActivity.class)));
        mini.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 14), Ui.dp(this, 4));
        root.addView(mini, lp);
    }

    private void connectPlayer() {
        if (mediaFuture != null || !AudioService.active) return;
        mediaFuture = new MediaController.Builder(this, new SessionToken(this, new ComponentName(this, AudioService.class))).buildAsync();
        mediaFuture.addListener(() -> {
            if (isDestroyed() || mediaFuture.isCancelled()) return;
            try {
                media = mediaFuture.get();
            } catch (Exception gone) {
                return;
            }
            media.addListener(new Player.Listener() {
                @Override public void onEvents(Player player, Player.Events events) { paintMini(); }
            });
            paintMini();
        }, ContextCompat.getMainExecutor(this));
    }

    private void paintMini() {
        if (mini == null) return;
        boolean show = media != null && media.getMediaItemCount() > 0 && media.getCurrentMediaItem() != null
                && !searchOpen && !current().selecting();
        mini.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        CharSequence name = media.getMediaMetadata().title;
        miniTitle.setText(name != null ? name : new File(media.getCurrentMediaItem().mediaId).getName());
        miniSub.setText((media.getCurrentMediaItemIndex() + 1) + " / " + media.getMediaItemCount());
        miniPlay.setImageResource(media.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    // ---------- opening ----------

    @Override public void openFile(File f) {
        if (Remote.is(f)) openThere(Remote.of(f));
        else if (Ui.isArchive(f)) {
            if (Archives.browsable(f)) browse(f);
            else extract(f);
        } else Opener.open(this, f);
    }

    private void toast(String s) { Toast.makeText(this, L.t(s), Toast.LENGTH_SHORT).show(); }
}
