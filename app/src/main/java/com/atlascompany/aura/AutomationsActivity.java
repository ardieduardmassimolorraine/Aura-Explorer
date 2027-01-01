package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** The rules, and the screen where one is made or changed. */
public class AutomationsActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout bar, box;
    /** The rule being edited, a copy until it is saved; null while the list shows. */
    private Automations.Rule editing;
    private EditText name, contains;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        LinearLayout page = Ui.column(this);
        Ui.page(page);
        page.addView(Ui.header(this, L.t("AUTOMATIONS")));
        box = Ui.column(this);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        setContentView(page);
        show();
    }

    @Override public void onBackPressed() {
        if (editing != null) {
            editing = null;
            show();
        } else super.onBackPressed();
    }

    private void show() {
        box.removeAllViews();
        if (editing != null) editor();
        else rules();
    }

    private void rules() {
        List<Automations.Rule> all = Automations.list(this);
        for (Automations.Rule r : all) {
            LinearLayout row = Ui.column(this);
            row.setPadding(Ui.dp(this, 18), Ui.dp(this, 11), Ui.dp(this, 18), Ui.dp(this, 11));
            row.addView(Ui.medium(this, r.name, 15, Ui.text));
            row.addView(Ui.label(this, describe(r), 12.5f, Ui.subtext));
            row.addView(Ui.label(this, L.t(r.auto ? "Runs by itself" : "Runs when you ask"), 12, r.auto ? Ui.accent : Ui.subtext));
            Ui.ripple(row, false);
            row.setOnClickListener(v -> actions(r));
            box.addView(row);
        }
        if (all.isEmpty()) text(L.t("A rule moves, copies, sorts or trashes files for you. Nothing is ever erased for good."), Ui.subtext);
        button(L.t("New rule"), true, () -> edit(new Automations.Rule()));
        if (all.isEmpty()) {
            String home = Places.home().getPath();
            button(L.t("Sort Downloads by type"), false, () -> {
                Automations.Rule r = new Automations.Rule();
                r.name = L.t("Sort Downloads by type");
                r.folder = home + "/Download";
                r.action = Automations.SORT;
                edit(r);
            });
            button(L.t("Old screenshots to Trash"), false, () -> {
                Automations.Rule r = new Automations.Rule();
                r.name = L.t("Old screenshots to Trash");
                File pictures = new File(home, "Pictures/Screenshots"), camera = new File(home, "DCIM/Screenshots");
                r.folder = (pictures.isDirectory() || !camera.isDirectory() ? pictures : camera).getPath();
                r.type = Ui.IMAGE;
                r.days = 30;
                r.action = Automations.TRASH;
                edit(r);
            });
        }
        box.addView(Ui.footer(this));
    }

    private String describe(Automations.Rule r) {
        String what = L.t(Automations.ACTIONS[r.action]);
        if (r.action == Automations.MOVE || r.action == Automations.COPY || r.action == Automations.BACKUP) what += " " + shorten(r.target);
        if (r.action == Automations.BACKUP) what += "  ·  " + L.f("every %d days", r.every);
        return shorten(r.folder) + "  →  " + what;
    }

    private static String shorten(String path) {
        return path.replace(Places.home().getPath(), L.t("Internal"));
    }

    private void actions(Automations.Rule r) {
        new Sheet(this, r.name)
                .item(R.drawable.ic_play, L.t("Run now"), () -> preview(r))
                .item(R.drawable.ic_edit, L.t("Edit"), () -> edit(r))
                .item(R.drawable.ic_delete, L.t("Delete rule"), () -> {
                    Automations.remove(this, r.id);
                    show();
                })
                .show();
    }

    private void edit(Automations.Rule r) {
        editing = r;
        show();
    }

    /** Nothing moves before the person has seen which files would. */
    private void preview(Automations.Rule r) {
        String wrong = Automations.problem(r);
        if (wrong != null) {
            toast(L.t(wrong));
            return;
        }
        List<File> found = Automations.matches(r);
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < Math.min(8, found.size()); i++) names.append(found.get(i).getName()).append('\n');
        if (found.size() > 8) names.append("…");
        Sheet s = new Sheet(this, L.f("Matching files: %d", found.size()));
        if (found.isEmpty()) s.message(L.t("Nothing to do right now.")).button(L.t("OK"), true, null);
        else s.message(names.toString().trim()).button(L.t("Cancel"), false, null).button(L.t("Run now"), true, () -> run(r));
        s.show();
    }

    private void run(Automations.Rule r) {
        AtomicBoolean cancel = new AtomicBoolean();
        Sheet sheet = new Sheet(this, r.name);
        sheet.dialog.setCancelable(false);
        sheet.view(new android.widget.ProgressBar(this));
        sheet.addButton(L.t("Cancel"), false).setOnClickListener(v -> cancel.set(true));
        sheet.show();
        new Thread(() -> {
            String said;
            try {
                said = L.f("Done: %d", Automations.run(getApplicationContext(), r, cancel));
            } catch (Exception e) {
                said = L.t(String.valueOf(e.getMessage()));
            }
            String words = said;
            main.post(() -> {
                if (isDestroyed()) return;
                sheet.dialog.dismiss();
                toast(words);
            });
        }).start();
    }

    private void editor() {
        Automations.Rule r = editing;
        label(L.t("Name"));
        name = field(r.name);
        label(L.t("Folder to watch"));
        button(r.folder.isEmpty() ? L.t("Choose folder") : shorten(r.folder), false, () -> pick(path -> r.folder = path, r.folder));
        label(L.t("Which files"));
        String[] types = new String[Automations.TYPE_NAMES.length];
        int chosen = 0;
        for (int i = 0; i < types.length; i++) {
            types[i] = L.t(Automations.TYPE_NAMES[i]);
            if (Automations.TYPES[i] == r.type) chosen = i;
        }
        chips(types, chosen, i -> r.type = Automations.TYPES[i]);
        label(L.t("Name contains (optional)"));
        contains = field(r.contains);
        label(L.t("Older than"));
        int[] days = {0, 1, 7, 30, 90, 365};
        String[] ages = new String[days.length];
        int age = 0;
        for (int i = 0; i < days.length; i++) {
            ages[i] = days[i] == 0 ? L.t("Any age") : days[i] == 1 ? L.t("1 day") : L.f("%d days", days[i]);
            if (days[i] == r.days) age = i;
        }
        chips(ages, age, i -> r.days = days[i]);
        label(L.t("What to do"));
        String[] actions = new String[Automations.ACTIONS.length];
        for (int i = 0; i < actions.length; i++) actions[i] = L.t(Automations.ACTIONS[i]);
        chips(actions, r.action, i -> r.action = i);
        if (r.action == Automations.BACKUP) {
            label(L.t("How often"));
            int[] gaps = {1, 7, 30, 90};
            String[] names = new String[gaps.length];
            int chosenGap = 2;
            for (int i = 0; i < gaps.length; i++) {
                names[i] = gaps[i] == 1 ? L.t("1 day") : L.f("%d days", gaps[i]);
                if (gaps[i] == r.every) chosenGap = i;
            }
            chips(names, chosenGap, i -> r.every = gaps[i]);
        }
        if (r.action == Automations.MOVE || r.action == Automations.COPY || r.action == Automations.BACKUP)
            button(r.target.isEmpty() ? L.t("Choose destination") : shorten(r.target), false, () -> pick(path -> r.target = path, r.target));
        label(L.t("When"));
        chips(new String[]{L.t("When you ask"), L.t("By itself")}, r.auto ? 1 : 0, i -> r.auto = i == 1);
        if (r.auto) text(L.t("It runs when Aura opens and about every 15 minutes; Android decides the exact moment."), Ui.subtext);
        button(L.t("Save rule"), true, () -> {
            keep();
            if (r.name.isEmpty()) r.name = L.t(Automations.ACTIONS[r.action]);
            String wrong = Automations.problem(r);
            if (wrong != null) {
                toast(L.t(wrong));
                return;
            }
            Runnable save = () -> {
                Automations.save(this, r);
                editing = null;
                show();
            };
            if (r.auto && r.action == Automations.TRASH)
                new Sheet(this, L.t("Trash files by itself?"))
                        .message(L.f("Matching files now: %d. They can be taken back from the Trash.", Automations.matches(r).size()))
                        .button(L.t("Cancel"), false, null)
                        .button(L.t("Save rule"), true, save)
                        .show();
            else save.run();
        });
    }

    /** What has been typed, before the screen is drawn again. */
    private void keep() {
        editing.name = name.getText().toString().trim();
        editing.contains = contains.getText().toString().trim();
    }

    private interface Pick { void accept(String path); }

    private interface Choice { void accept(int i); }

    /** Walks the folders of the phone until one is taken. */
    private void pick(Pick result, String from) {
        keep();
        File start = new File(from);
        browse(start.isDirectory() ? start : Places.home(), result);
    }

    private void browse(File folder, Pick result) {
        Sheet s = new Sheet(this, folder.equals(Places.home()) ? L.t("Internal") : folder.getName());
        s.item(R.drawable.ic_check, L.t("Choose this folder"), () -> {
            result.accept(folder.getPath());
            show();
        });
        if (!folder.equals(Places.home())) s.item(R.drawable.ic_up, L.t("Up"), () -> browse(folder.getParentFile(), result));
        s.item(R.drawable.ic_add, L.t("New folder"), () -> Sheet.input(this, L.t("Folder name"), "", false, typed -> {
            String n = typed.trim();
            File made = new File(folder, n);
            if (n.isEmpty() || n.contains("/") || n.startsWith(".") || !made.isDirectory() && !made.mkdir()) toast(L.t("Could not create it"));
            else browse(made, result);
        }));
        File[] inside = folder.listFiles();
        if (inside != null) {
            java.util.Arrays.sort(inside, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : inside)
                if (f.isDirectory() && !f.getName().startsWith("."))
                    s.item(R.drawable.ic_folder, f.getName(), () -> browse(f, result));
        }
        s.show();
    }

    private void label(String s) {
        TextView t = Ui.medium(this, s, 12.5f, Ui.accent);
        t.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 4));
        box.addView(t);
    }

    private void text(String s, int color) {
        TextView t = Ui.label(this, s, 13, color);
        t.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 8));
        box.addView(t);
    }

    private EditText field(String value) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine();
        e.setTextColor(Ui.text);
        e.setTextSize(15);
        e.setBackground(Ui.round(this, Ui.raised, Ui.line, 8));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        box.addView(e, lp);
        return e;
    }

    /** Choices side by side, wrapping onto more lines. */
    private void chips(String[] names, int on, Choice chosen) {
        LinearLayout line = null;
        int used = 0, room = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 36);
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            TextView chip = Ui.chip(this, names[i], i == on);
            chip.setOnClickListener(v -> {
                keep();
                chosen.accept(index);
                show();
            });
            chip.measure(0, 0);
            int width = chip.getMeasuredWidth() + Ui.dp(this, 6);
            if (line == null || used + width > room) {
                line = Ui.row(this);
                line.setPadding(Ui.dp(this, 18), Ui.dp(this, 3), Ui.dp(this, 18), Ui.dp(this, 3));
                box.addView(line);
                used = 0;
            }
            line.addView(chip);
            used += width;
        }
    }

    private void button(String s, boolean primary, Runnable action) {
        TextView t = Ui.medium(this, s, 14, primary ? Ui.on(Ui.accent) : Ui.text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        t.setBackground(Ui.round(this, primary ? Ui.accent : Ui.raised, primary ? 0 : Ui.line, 8));
        Ui.ripple(t, false);
        t.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 18), Ui.dp(this, 5), Ui.dp(this, 18), Ui.dp(this, 5));
        box.addView(t, lp);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
