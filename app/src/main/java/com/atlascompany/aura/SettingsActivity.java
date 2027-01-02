package com.atlascompany.aura;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.function.IntConsumer;

/** Settings on one page: every choice is visible and one tap away. */
public class SettingsActivity extends Activity {
    private LinearLayout page, card;
    private ScrollView scroll;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        make(state == null ? 0 : state.getInt("scroll"));
    }

    /** A new look or language, made in place so the screen never goes black in between. */
    void rebuild() {
        Themes.fadeFrom(this);
        int y = scroll.getScrollY();
        Ui.apply(this);
        make(y);
    }

    private void make(int y) {
        LinearLayout root = Ui.column(this);
        Ui.page(root);
        root.addView(Ui.header(this, L.t("SETTINGS")));
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        page = Ui.column(this);
        page.setPadding(Ui.dp(this, 22), 0, Ui.dp(this, 22), Ui.dp(this, 24));
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        section("Theme");
        themes();

        section("Appearance");
        choice("Language", null, "lang", new String[]{"Automatic", "English", "Español"}, 0, true);
        choice("View", "You can also pinch the files", "zoom",
                new String[]{"Compact", "List", "Small", "Medium", "Large"}, 3, false);
        toggle("Animations", null, "anim", true);

        section("Panels");
        choice("Panels", null, "panels", new String[]{"2", "3", "4"}, 0, false);
        choice("Start panels in", null, "start", new String[]{"Last folder used", "Internal storage"}, 0, false);
        choice("When you drop files", null, "drop", new String[]{"Ask", "Copy", "Move"}, 0, false);
        toggle("Ask before copy or move", "When you use Copy to or Move to", "ask_transfer", true);

        section("Files");
        toggle("Show hidden files", null, "hidden", false);
        toggle("Show folder sizes", null, "folder_sizes", true);
        toggle("Thumbnails", "Small pictures of photos and videos", "thumbs", true);
        toggle("Use built-in viewers and players", null, "builtin", true);
        action("Restore default places", () -> {
            Places.restore(this);
            Toast.makeText(this, L.t("Done"), Toast.LENGTH_SHORT).show();
        });
        action("Empty Trash", this::emptyTrash);

        section("Backup");
        action("Back up my settings", () -> {
            try {
                java.io.File made = Backup.save(this);
                new Sheet(this, L.t("Backup saved"))
                        .message("Download/Aura backups/" + made.getName() + "\n\n" + L.t("Send a copy to Drive or to another phone to keep it safe."))
                        .button(L.t("Share"), false, () -> Opener.share(this, java.util.Collections.singletonList(made)))
                        .button(L.t("OK"), true, null).show();
            } catch (java.io.IOException e) {
                Toast.makeText(this, L.t("Could not make the backup"), Toast.LENGTH_LONG).show();
            }
        });
        action("Restore settings from a backup", () -> {
            android.content.Intent pick = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT)
                    .setType("*/*").addCategory(android.content.Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(pick, 61);
            } catch (android.content.ActivityNotFoundException none) {
                Toast.makeText(this, L.t("This is not an Aura backup"), Toast.LENGTH_LONG).show();
            }
        });

        section("Cloud");
        java.util.List<String> on = CloudAccounts.connected(this);
        action(on.contains(CloudAccounts.DROPBOX) ? "Disconnect Dropbox" : "Connect Dropbox", () -> CloudAccounts.dropbox(this, this::rebuild));
        action(on.contains(CloudAccounts.DRIVE) ? "Disconnect Google Drive" : "Connect Google Drive", () -> CloudAccounts.drive(this, this::rebuild));
        if (!on.isEmpty()) {
            android.widget.CheckBox auto = new android.widget.CheckBox(this);
            auto.setText(L.t("Also upload automatic backups"));
            auto.setTextColor(Ui.text);
            auto.setChecked(Ui.prefs(this).getBoolean("cloud_auto", false));
            auto.setOnCheckedChangeListener((v, checked) -> Ui.prefs(this).edit().putBoolean("cloud_auto", checked).apply());
            card.addView(auto);
        }

        section("About");
        TextView about = Ui.label(this, "Aura Explorer " + BuildConfig.VERSION_NAME + "\nAtlas Company  ·  "
                + L.t("Free, with everything included"), 13, Ui.subtext);
        about.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        card.addView(about);

        Themes.fadeIn(this);
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 61 || result != RESULT_OK || data == null || data.getData() == null) return;
        String said;
        try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                all.write(buf, 0, n);
                if (all.size() > 1 << 20) throw new java.io.IOException("This is not an Aura backup");
            }
            Backup.restore(this, all.toString("UTF-8"));
            said = "Settings restored";
        } catch (java.io.IOException | RuntimeException e) {
            said = "This is not an Aura backup";
        }
        Toast.makeText(this, L.t(said), Toast.LENGTH_LONG).show();
        rebuild();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("scroll", scroll.getScrollY());
    }

    private void section(String name) {
        if (page.getChildCount() > 0) {
            View rule = Ui.divider(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
            lp.setMargins(0, Ui.dp(this, 8), 0, 0);
            page.addView(rule, lp);
        }
        TextView t = Ui.medium(this, L.t(name), 12.5f, Ui.accent);
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 4));
        page.addView(t);
        card = Ui.column(this);
        page.addView(card);
    }

    private void themes() {
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        strip.addView(row);
        for (int i = 0; i < Ui.THEMES.length; i++) {
            final int index = i;
            View picture = Themes.card(this, i);
            picture.setOnClickListener(v -> Themes.apply(this, index));
            row.addView(picture);
        }
        card.addView(strip);
        int chosen = Ui.themeIndex(this);
        strip.post(() -> {
            View child = row.getChildAt(chosen);
            if (child != null) strip.scrollTo(child.getLeft() - Ui.dp(this, 90), 0);
        });
    }

    private void add(View v) {
        v.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
        card.addView(v, new LinearLayout.LayoutParams(-1, -2));
    }

    private void choice(String title, String note, String key, String[] options, int fallback, boolean rebuild) {
        LinearLayout row = Ui.column(this);
        row.addView(Ui.label(this, L.t(title), 15, Ui.text));
        if (note != null) row.addView(Ui.label(this, L.t(note), 11.5f, Ui.subtext));
        LinearLayout chips = Ui.row(this);
        chips.setPadding(0, Ui.dp(this, 8), 0, 0);
        HorizontalScrollView sideways = new HorizontalScrollView(this);
        sideways.setHorizontalScrollBarEnabled(false);
        sideways.addView(chips);
        row.addView(sideways);
        IntConsumer[] draw = new IntConsumer[1];
        draw[0] = chosen -> {
            chips.removeAllViews();
            for (int i = 0; i < options.length; i++) {
                final int index = i;
                TextView chip = Ui.chip(this, L.t(options[i]), i == chosen);
                chip.setOnClickListener(v -> {
                    Ui.prefs(this).edit().putInt(key, index).apply();
                    if (rebuild) rebuild();
                    else draw[0].accept(index);
                });
                chips.addView(chip);
            }
        };
        draw[0].accept(Math.max(0, Math.min(options.length - 1, Ui.prefs(this).getInt(key, fallback))));
        add(row);
    }

    private void toggle(String title, String note, String key, boolean fallback) {
        Switch s = new Switch(this);
        String text = L.t(title);
        if (note == null) s.setText(text);
        else {
            android.text.SpannableString both = new android.text.SpannableString(text + "\n" + L.t(note));
            both.setSpan(new android.text.style.RelativeSizeSpan(0.76f), text.length(), both.length(), 0);
            both.setSpan(new android.text.style.ForegroundColorSpan(Ui.subtext), text.length(), both.length(), 0);
            s.setText(both);
        }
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
                .button(L.t("Delete forever"), true, () -> Tasks.add(this, L.t("Empty Trash"), "", (cancel, p) -> {
                    for (File f : files) FileOps.delete(f, cancel, p);
                }))
                .show();
    }
}
