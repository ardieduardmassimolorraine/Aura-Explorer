package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Text to and from the paired devices, and what went back and forth lately. */
public class ClipActivity extends Activity {
    private LinearLayout box;
    private EditText input;
    private boolean filled;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.header(this, L.t("CLIPBOARD"));
        bar.addView(Ui.iconButton(this, R.drawable.ic_delete, "Clear clipboard list", v -> {
            Clips.clear(this);
            show();
        }));
        page.addView(bar);
        input = new EditText(this);
        input.setHint(L.t("Text to send"));
        input.setTextColor(Ui.text);
        input.setHintTextColor(Ui.subtext);
        input.setTextSize(15);
        input.setMinLines(2);
        input.setMaxLines(5);
        input.setGravity(Gravity.TOP);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Clips.LONGEST)});
        input.setBackground(Ui.round(this, Ui.raised, Ui.line, 8));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        page.addView(input, lp);
        box = Ui.column(this);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        setContentView(page);
    }

    @Override protected void onResume() {
        super.onResume();
        Clips.watcher = this::show;
        Devices.watcher = this::show;
        show();
    }

    @Override protected void onPause() {
        Clips.watcher = null;
        Devices.watcher = null;
        super.onPause();
    }

    /** The clipboard can be read only once the window is the one in front. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && !filled && input.length() == 0) {
            filled = true;
            input.setText(Clips.current(this));
        }
    }

    private void button(String name, boolean primary, Runnable action) {
        TextView t = Ui.medium(this, name, 14, primary ? Ui.on(Ui.accent) : Ui.text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
        t.setBackground(Ui.round(this, primary ? Ui.accent : Ui.raised, primary ? 0 : Ui.line, 8));
        Ui.ripple(t, false);
        t.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        box.addView(t, lp);
    }

    private void show() {
        box.removeAllViews();
        java.util.List<String> devices = Devices.available();
        for (String id : devices)
            button(L.f("Send to %s", Devices.name(id)), true, () -> {
                String text = input.getText().toString();
                if (!text.isEmpty()) Clips.send(this, id, text);
            });
        if (devices.isEmpty()) button(L.t("Connect a PC or phone"), true, () ->
                Opener.screen(this, new android.content.Intent(this, LinkActivity.class)));
        for (Clips.Clip clip : Clips.list(this)) {
            TextView text = Ui.label(this, clip.text.length() > 300 ? clip.text.substring(0, 300) + "…" : clip.text, 14.5f, Ui.text);
            text.setMaxLines(3);
            text.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), 0);
            TextView under = Ui.label(this, clip.from + "  ·  " + Ui.date(this, clip.when), 11.5f, Ui.subtext);
            under.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 10));
            LinearLayout row = Ui.column(this);
            row.addView(text);
            row.addView(under);
            Ui.ripple(row, false);
            row.setOnClickListener(v -> {
                Clips.copy(this, clip.text);
                android.widget.Toast.makeText(this, L.t("Copied"), android.widget.Toast.LENGTH_SHORT).show();
            });
            row.setOnLongClickListener(v -> {
                new Sheet(this, L.t("Clipboard"))
                        .item(R.drawable.ic_edit, L.t("Edit before sending"), () -> input.setText(clip.text))
                        .item(R.drawable.ic_delete, L.t("Delete"), () -> Clips.remove(this, clip.text))
                        .show();
                return true;
            });
            box.addView(row);
        }
        box.addView(Ui.footer(this));
    }
}
