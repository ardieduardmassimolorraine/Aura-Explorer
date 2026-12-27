package com.atlascompany.aura;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small UTF-8 text editor. */
public class EditorActivity extends Activity {
    static final long LIMIT = 512 * 1024;
    private File file;
    private EditText editor;
    private boolean changed;
    private LinearLayout findBar;
    private EditText needle, other;
    private TextView found, status, wrapButton;
    private final List<Integer> matches = new ArrayList<>();
    private int at;
    private boolean wrap;
    private float size;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        file = new File(getIntent().getStringExtra("path"));
        String content;
        try {
            if (file.length() > LIMIT) throw new IOException("too large");
            // Strict decoding: a non-UTF-8 file must not be silently rewritten.
            content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(file.toPath()))).toString();
        } catch (CharacterCodingException e) {
            fail("This is not a UTF-8 text file");
            return;
        } catch (IOException e) {
            fail("Cannot open this file here (limit 512 KB)");
            return;
        }

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, R.drawable.ic_close, "Close", v -> onBackPressed()));
        TextView name = Ui.label(this, file.getName(), 16, Ui.text);
        name.setSingleLine();
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Ui.iconButton(this, R.drawable.ic_search, "Find in text", v -> toggleFind()));
        bar.addView(Ui.iconButton(this, R.drawable.ic_check, "Save", v -> save()));
        root.addView(bar);
        LinearLayout tools = Ui.row(this);
        tools.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 6));
        tools.addView(tool("A−", v -> resize(-1)));
        tools.addView(tool("A+", v -> resize(1)));
        wrapButton = tool("", v -> {
            wrap = !wrap;
            Ui.prefs(this).edit().putBoolean("wrap", wrap).apply();
            applyWrap();
        });
        tools.addView(wrapButton);
        tools.addView(tool(L.t("Top"), v -> { editor.setSelection(0); editor.bringPointIntoView(0); }));
        tools.addView(tool(L.t("End"), v -> {
            editor.setSelection(editor.length());
            editor.bringPointIntoView(editor.length());
        }));
        status = Ui.label(this, "", 11, Ui.subtext);
        status.setGravity(Gravity.END);
        status.setSingleLine();
        tools.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(tools);
        buildFind(root);
        root.addView(Ui.divider(this));

        editor = new EditText(this);
        editor.setText(content);
        editor.setTextColor(Ui.text);
        size = Ui.prefs(this).getFloat("text_size", 13);
        wrap = Ui.prefs(this).getBoolean("wrap", true);
        editor.setTextSize(size);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP);
        editor.setBackgroundColor(Ui.bg);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int p = Ui.dp(this, 14);
        editor.setPadding(p, p, p, p);
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { changed = true; }
            public void afterTextChanged(Editable e) {
                count();
                if (findBar.getVisibility() == View.VISIBLE) search(false);
            }
        });
        root.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);
        applyWrap();
        count();
    }

    private TextView tool(String text, View.OnClickListener action) {
        TextView t = Ui.chip(this, text, false);
        t.setOnClickListener(action);
        return t;
    }

    private void resize(int by) {
        size = Math.max(9, Math.min(26, size + by));
        editor.setTextSize(size);
        Ui.prefs(this).edit().putFloat("text_size", size).apply();
    }

    private void applyWrap() {
        editor.setHorizontallyScrolling(!wrap);
        wrapButton.setText(L.t(wrap ? "Wrap: on" : "Wrap: off"));
    }

    private void count() {
        CharSequence text = editor.getText();
        int lines = 1, words = 0;
        boolean inside = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\n') lines++;
            boolean blank = Character.isWhitespace(ch);
            if (!blank && !inside) words++;
            inside = !blank;
        }
        status.setText(L.f("%d lines · %d words", lines, words));
    }

    private void buildFind(LinearLayout root) {
        findBar = Ui.column(this);
        findBar.setBackground(Ui.round(this, Ui.surface, Ui.line, 14));
        findBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        LinearLayout first = Ui.row(this);
        needle = field("Find");
        first.addView(needle, new LinearLayout.LayoutParams(0, -2, 1));
        found = Ui.label(this, "", 12, Ui.subtext);
        found.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        first.addView(found);
        first.addView(tool("↑", v -> step(-1)));
        first.addView(tool("↓", v -> step(1)));
        findBar.addView(first);
        LinearLayout second = Ui.row(this);
        second.setPadding(0, Ui.dp(this, 6), 0, 0);
        other = field("Replace with");
        second.addView(other, new LinearLayout.LayoutParams(0, -2, 1));
        second.addView(tool(L.t("Replace"), v -> replace(false)));
        second.addView(tool(L.t("All"), v -> replace(true)));
        findBar.addView(second);
        needle.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { at = 0; search(true); }
            public void afterTextChanged(Editable e) { }
        });
        findBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 6));
        root.addView(findBar, lp);
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(L.t(hint));
        e.setSingleLine();
        e.setTextSize(14);
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.subtext);
        e.setBackground(Ui.round(this, Ui.raised, 0, 10));
        e.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        return e;
    }

    private void toggleFind() {
        boolean open = findBar.getVisibility() != View.VISIBLE;
        findBar.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            needle.requestFocus();
            search(true);
        } else clearMarks();
    }

    private void clearMarks() {
        Editable text = editor.getText();
        for (BackgroundColorSpan mark : text.getSpans(0, text.length(), BackgroundColorSpan.class)) text.removeSpan(mark);
    }

    private void search(boolean move) {
        clearMarks();
        matches.clear();
        String wanted = needle.getText().toString().toLowerCase(Locale.ROOT);
        // Lower-casing keeps the length in all but a few rare letters; those are searched as written.
        String all = editor.getText().toString();
        String lower = all.toLowerCase(Locale.ROOT);
        if (lower.length() != all.length()) lower = all;
        if (!wanted.isEmpty())
            for (int i = lower.indexOf(wanted); i >= 0 && matches.size() < 2000; i = lower.indexOf(wanted, i + wanted.length()))
                matches.add(i);
        if (at >= matches.size()) at = 0;
        mark(move);
    }

    private void mark(boolean move) {
        found.setText(matches.isEmpty() ? "0" : (at + 1) + "/" + matches.size());
        int length = needle.length();
        for (int i = 0; i < matches.size() && i < 400; i++) paint(matches.get(i), length, Ui.alpha(Ui.accent, 0x44));
        if (matches.isEmpty()) return;
        paint(matches.get(at), length, Ui.alpha(Ui.accent, 0x99));
        if (move) editor.bringPointIntoView(matches.get(at));
    }

    private void paint(int start, int length, int color) {
        if (start + length <= editor.length())
            editor.getText().setSpan(new BackgroundColorSpan(color), start, start + length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void step(int by) {
        if (matches.isEmpty()) return;
        at = (at + by + matches.size()) % matches.size();
        clearMarks();
        mark(true);
    }

    private void replace(boolean all) {
        if (matches.isEmpty()) return;
        List<Integer> where = new ArrayList<>(all ? matches : matches.subList(at, at + 1));
        int length = needle.length();
        String with = other.getText().toString();
        // From the end, so the earlier places do not move.
        for (int i = where.size() - 1; i >= 0; i--) editor.getText().replace(where.get(i), where.get(i) + length, with);
        if (all) Toast.makeText(this, L.f("%d replaced", where.size()), Toast.LENGTH_SHORT).show();
    }

    private void fail(String message) {
        Toast.makeText(this, L.t(message), Toast.LENGTH_LONG).show();
        finish();
    }

    private boolean save() {
        File part = new File(file.getParentFile(), ".aura-edit-" + System.nanoTime());
        try {
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(editor.getText().toString().getBytes(StandardCharsets.UTF_8));
            }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            changed = false;
            Toast.makeText(this, L.t("Saved"), Toast.LENGTH_SHORT).show();
            return true;
        } catch (IOException e) {
            part.delete();
            Toast.makeText(this, L.t("Could not save"), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Override public void onBackPressed() {
        if (!changed) { finish(); return; }
        new Sheet(this, L.t("Unsaved changes"))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Discard"), false, this::finish)
                .button(L.t("Save"), true, () -> { if (save()) finish(); })
                .show();
    }
}
