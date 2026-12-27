package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.atlascompany.aura.link.Renamer;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Renames many files at once, showing every new name before anything changes. */
public class RenameActivity extends Activity {
    private final List<File> files = new ArrayList<>();
    private final Renamer.Rules rules = new Renamer.Rules();
    private final Adapter adapter = new Adapter();
    private List<String> names = new ArrayList<>();
    private boolean[] bad = new boolean[0];
    private TextView apply, problem;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        ArrayList<String> paths = getIntent().getStringArrayListExtra("paths");
        if (paths != null) for (String p : paths) if (new File(p).exists()) files.add(new File(p));
        if (files.isEmpty()) {
            finish();
            return;
        }
        files.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, L.f("RENAME %d ITEMS", files.size())));

        LinearLayout form = Ui.column(this);
        form.setBackground(Ui.round(this, Ui.surface, Ui.line, 16));
        int p = Ui.dp(this, 10);
        form.setPadding(p, p, p, p);
        form.addView(field("New name (optional), e.g. Trip {n}", v -> rules.pattern = v));
        LinearLayout find = Ui.row(this);
        find.addView(field("Find", v -> rules.find = v), new LinearLayout.LayoutParams(0, -2, 1));
        find.addView(field("Replace with", v -> rules.replace = v), new LinearLayout.LayoutParams(0, -2, 1));
        form.addView(find);
        LinearLayout ends = Ui.row(this);
        ends.addView(field("Add before", v -> rules.prefix = v), new LinearLayout.LayoutParams(0, -2, 1));
        ends.addView(field("Add after", v -> rules.suffix = v), new LinearLayout.LayoutParams(0, -2, 1));
        form.addView(ends);
        toggles(form);
        chips(form, "Apply to", new String[]{"Name", "Extension", "Both"}, 0, i -> rules.scope = i);
        chips(form, "Letters", new String[]{"As is", "lower", "UPPER", "Title"}, 0, i -> rules.letters = i);
        chips(form, "{n} digits", new String[]{"1", "2", "3", "4"}, 0, i -> rules.digits = i + 1);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        root.addView(form, fp);

        problem = Ui.label(this, "", 12, 0xFFE5707B);
        problem.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18), 0);
        root.addView(problem);
        RecyclerView list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        apply = Ui.medium(this, "", 15, Ui.on(Ui.accent));
        apply.setGravity(Gravity.CENTER);
        apply.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        apply.setBackground(Ui.round(this, Ui.accent, 0, 16));
        Ui.ripple(apply, false);
        apply.setOnClickListener(v -> rename());
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.setMargins(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 12));
        root.addView(apply, ap);
        setContentView(root);
        update();
    }

    private EditText field(String hint, java.util.function.Consumer<String> set) {
        EditText e = new EditText(this);
        e.setHint(L.t(hint));
        e.setSingleLine();
        e.setTextSize(14);
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.subtext);
        e.setBackground(Ui.round(this, Ui.raised, 0, 10));
        e.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                set.accept(s.toString());
                if (apply != null) update();
            }
            public void afterTextChanged(Editable x) { }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
        e.setLayoutParams(lp);
        // Inside a row the width is shared, so the weight is set by the caller.
        return e;
    }

    private void toggles(LinearLayout form) {
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 3), Ui.dp(this, 4), 0, 0);
        form.addView(row);
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            row.removeAllViews();
            TextView regex = Ui.chip(this, "Regex", rules.regex);
            regex.setOnClickListener(v -> { rules.regex = !rules.regex; draw[0].run(); update(); });
            row.addView(regex);
            TextView match = Ui.chip(this, L.t("Match case"), rules.matchCase);
            match.setOnClickListener(v -> { rules.matchCase = !rules.matchCase; draw[0].run(); update(); });
            row.addView(match);
        };
        draw[0].run();
    }

    private void chips(LinearLayout form, String title, String[] options, int chosen, IntConsumer set) {
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 3), Ui.dp(this, 6), 0, 0);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        form.addView(scroll);
        IntConsumer[] draw = new IntConsumer[1];
        draw[0] = on -> {
            row.removeAllViews();
            TextView name = Ui.label(this, L.t(title), 12, Ui.subtext);
            name.setMinWidth(Ui.dp(this, 72));
            row.addView(name);
            for (int i = 0; i < options.length; i++) {
                final int index = i;
                TextView chip = Ui.chip(this, L.t(options[i]), i == on);
                chip.setOnClickListener(v -> {
                    set.accept(index);
                    draw[0].accept(index);
                    update();
                });
                row.addView(chip);
            }
        };
        draw[0].accept(chosen);
    }

    private void update() {
        String error = "";
        try {
            names = Renamer.preview(files, rules);
        } catch (IllegalArgumentException e) {
            names = new ArrayList<>();
            for (File f : files) names.add(f.getName());
            error = L.t("That expression is not valid");
        }
        bad = Renamer.problems(files, names);
        int changes = 0, wrong = 0;
        for (int i = 0; i < files.size(); i++) {
            if (!names.get(i).equals(files.get(i).getName())) changes++;
            if (bad[i]) wrong++;
        }
        if (error.isEmpty() && wrong > 0) error = L.f("%d names are repeated or not valid", wrong);
        problem.setText(error);
        boolean ready = changes > 0 && wrong == 0 && error.isEmpty();
        apply.setEnabled(ready);
        apply.setAlpha(ready ? 1f : 0.4f);
        apply.setText(L.f("Rename %d", changes));
        adapter.notifyDataSetChanged();
    }

    private void rename() {
        List<File> before = new ArrayList<>(files);
        List<String> old = new ArrayList<>();
        for (File f : before) old.add(f.getName());
        try {
            List<File> after = Renamer.apply(before, names);
            for (int i = 0; i < before.size(); i++) Places.moved(this, before.get(i), after.get(i));
            Tasks.record(L.f("Renamed %d items", files.size()), before.get(0).getParentFile().getName(),
                    (cancel, p) -> Renamer.apply(after, old));
            finish();
        } catch (IOException e) {
            Toast.makeText(this, L.t(e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout row = Ui.column(RenameActivity.this);
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setPadding(Ui.dp(RenameActivity.this, 18), Ui.dp(RenameActivity.this, 7),
                    Ui.dp(RenameActivity.this, 18), Ui.dp(RenameActivity.this, 7));
            for (int i = 0; i < 2; i++) {
                TextView t = Ui.label(RenameActivity.this, "", i == 0 ? 11.5f : 14, i == 0 ? Ui.subtext : Ui.text);
                t.setSingleLine();
                t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                row.addView(t);
            }
            return new RecyclerView.ViewHolder(row) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int i) {
            LinearLayout row = (LinearLayout) h.itemView;
            ((TextView) row.getChildAt(0)).setText(files.get(i).getName());
            TextView to = (TextView) row.getChildAt(1);
            to.setText("→  " + names.get(i));
            to.setTextColor(i < bad.length && bad[i] ? 0xFFE5707B
                    : names.get(i).equals(files.get(i).getName()) ? Ui.subtext : Ui.accent);
        }

        @Override public int getItemCount() { return names.size(); }
    }
}
