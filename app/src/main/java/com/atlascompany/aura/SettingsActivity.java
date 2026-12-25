package com.atlascompany.aura;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;

public class SettingsActivity extends Activity {
    private LinearLayout page;
    private ScrollView scroll;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, L.t("SETTINGS")));
        scroll = new ScrollView(this);
        page = Ui.column(this);
        page.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 16));
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);

        section("Appearance");
        choice("Theme", "mode", Ui.MODES);
        accents();
        choice("Language", "lang", new String[]{"Automatic", "English", "Español"});
        toggle("Animations", "anim", true);
        toggle("Compact list", "compact", false);

        section("Panels");
        choice("Panels", "panels", new String[]{"2", "3", "4"}, 1);
        choice("Start panels in", "start", new String[]{"Last folder used", "Internal storage"});
        toggle("Ask before copy or move", "ask_transfer", true);
        choice("When you drop files", "drop", new String[]{"Ask", "Copy", "Move"});

        section("Files");
        toggle("Show hidden files", "hidden", false);
        toggle("Show folder sizes", "folder_sizes", true);
        toggle("Thumbnails", "thumbs", true);
        toggle("Use built-in viewers and players", "builtin", true);
        action("Restore default places", () -> {
            Ui.prefs(this).edit().putStringSet("hidden_places", new HashSet<>()).apply();
            Toast.makeText(this, L.t("Done"), Toast.LENGTH_SHORT).show();
        });
        action("Empty Trash", this::emptyTrash);

        section("About");
        TextView about = Ui.label(this, "Aura Explorer " + BuildConfig.VERSION_NAME + "\nAtlas Company", 14, Ui.subtext);
        about.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14));
        page.addView(about);

        int y = state == null ? 0 : state.getInt("scroll");
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("scroll", scroll.getScrollY());
    }

    private void section(String name) {
        TextView t = Ui.medium(this, L.t(name), 13, Ui.accent);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 16), 0, Ui.dp(this, 6));
        page.addView(t);
    }

    /** Flat rows separated by hairlines, the same as the file list. */
    private void add(View v) {
        v.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14));
        page.addView(v, new LinearLayout.LayoutParams(-1, -2));
        page.addView(Ui.divider(this));
    }

    private void choice(String title, String key, String[] options) { choice(title, key, options, 0); }

    private void choice(String title, String key, String[] options, int fallback) {
        int value = Ui.prefs(this).getInt(key, fallback);
        LinearLayout row = Ui.row(this);
        row.addView(Ui.label(this, L.t(title), 15, Ui.text), new LinearLayout.LayoutParams(0, -2, 1));
        TextView current = Ui.medium(this, L.t(options[value]), 13, Ui.accent);
        current.setGravity(Gravity.END);
        row.addView(current);
        Ui.ripple(row, false);
        row.setOnClickListener(v -> {
            Sheet s = new Sheet(this, L.t(title));
            for (int i = 0; i < options.length; i++) {
                final int index = i;
                s.choice(L.t(options[i]), i == value, () -> {
                    Ui.prefs(this).edit().putInt(key, index).apply();
                    recreate();
                });
            }
            s.show();
        });
        add(row);
    }

    private void accents() {
        LinearLayout box = Ui.column(this);
        box.addView(Ui.label(this, L.t("Accent color"), 15, Ui.text));
        LinearLayout row = null;
        int current = Ui.prefs(this).getInt("accent", 0);
        for (int i = 0; i < Ui.ACCENT_COLORS.length; i++) {
            if (i % 4 == 0) {
                row = Ui.row(this);
                row.setPadding(0, Ui.dp(this, 10), 0, 0);
                box.addView(row);
            }
            final int index = i;
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable d = Ui.round(this, Ui.ACCENT_COLORS[i], 0, 20);
            if (i == current) d.setStroke(Ui.dp(this, 3), Ui.text);
            dot.setBackground(d);
            dot.setContentDescription(L.t(Ui.ACCENTS[i]));
            dot.setOnClickListener(v -> {
                Ui.prefs(this).edit().putInt("accent", index).apply();
                recreate();
            });
            android.widget.FrameLayout cell = new android.widget.FrameLayout(this);
            cell.addView(dot, new android.widget.FrameLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36), Gravity.CENTER));
            row.addView(cell, new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1));
        }
        add(box);
    }

    private void toggle(String title, String key, boolean fallback) {
        Switch s = new Switch(this);
        s.setText(L.t(title));
        s.setTextColor(Ui.text);
        s.setTextSize(15);
        ColorStateList tint = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.accent, Ui.subtext});
        s.setThumbTintList(tint);
        s.setTrackTintList(tint);
        s.setChecked(Ui.prefs(this).getBoolean(key, fallback));
        s.setOnCheckedChangeListener((b, on) -> Ui.prefs(this).edit().putBoolean(key, on).apply());
        add(s);
    }

    private void action(String title, Runnable run) {
        TextView t = Ui.label(this, L.t(title), 15, Ui.text);
        Ui.ripple(t, false);
        t.setOnClickListener(v -> run.run());
        add(t);
    }

    private void emptyTrash() {
        File[] files = Places.trash().listFiles();
        if (files == null || files.length == 0) {
            Toast.makeText(this, L.t("Trash is empty"), Toast.LENGTH_SHORT).show();
            return;
        }
        new Sheet(this, L.t("Empty Trash"))
                .message(Ui.items(files.length) + ". " + L.t("This cannot be undone."))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Delete forever"), true, () -> new Thread(() -> {
                    for (File f : files) {
                        try { FileOps.delete(f, new AtomicBoolean(), n -> { }); } catch (Exception ignored) { }
                    }
                    runOnUiThread(() -> Toast.makeText(this, L.t("Done"), Toast.LENGTH_SHORT).show());
                }).start())
                .show();
    }
}
