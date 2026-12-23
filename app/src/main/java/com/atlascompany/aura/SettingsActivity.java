package com.atlascompany.aura;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, R.drawable.ic_up, "Back", v -> finish()));
        bar.addView(Ui.title(this, "SETTINGS"));
        page.addView(bar);
        page.addView(Ui.divider(this));

        page.addView(choice("Theme", "mode", Ui.MODES));
        page.addView(choice("Accent color", "accent", Ui.ACCENTS));

        Switch hidden = new Switch(this);
        hidden.setText("Show hidden files");
        hidden.setTextColor(Ui.text);
        hidden.setTextSize(15);
        int p = Ui.dp(this, 18);
        hidden.setPadding(p, p, p, p);
        hidden.setChecked(Ui.prefs(this).getBoolean("hidden", false));
        hidden.setOnCheckedChangeListener((b, on) -> Ui.prefs(this).edit().putBoolean("hidden", on).apply());
        page.addView(hidden);

        LinearLayout space = Ui.column(this);
        page.addView(space, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(Ui.footer(this));
        setContentView(page);
    }

    private TextView choice(String title, String key, String[] options) {
        int value = Ui.prefs(this).getInt(key, 0);
        TextView t = Ui.label(this, title + "\n" + options[value], 15, Ui.text);
        int p = Ui.dp(this, 18);
        t.setPadding(p, p, p, p);
        t.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(options, value, (d, w) -> {
                    Ui.prefs(this).edit().putInt(key, w).apply();
                    d.dismiss();
                    recreate();
                }).show());
        return t;
    }
}
