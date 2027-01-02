package com.atlascompany.aura;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;

/**
 * UTF-8 text. Notes (.txt, .md) open as a notepad that styles Markdown and saves by itself;
 * every other text file is edited as code and saved only when asked.
 */
public class EditorActivity extends Activity {
    static final long LIMIT = 512 * 1024;
    /** Above this the text stays unstyled, so typing never slows down. */
    private static final int STYLE_LIMIT = 120_000;

    private File file;
    private EditText editor;
    private boolean note, changed, crlf, bom;
    private String saved = "";
    private long stamp, length;
    private LinearLayout findBar;
    private EditText needle, other;
    private TextView found, status, wrapButton, title;
    private View toolbar;
    private ScrollView reading;
    private TextView page;
    private ImageView mode;
    private final List<Integer> matches = new ArrayList<>();
    private int at;
    private boolean wrap;
    private float size;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autosave = () -> save(false);

    /** One step that can be taken back. */
    private static final class Edit {
        final int at;
        final String before;
        String after;
        long time;
        Edit(int at, String before, String after) { this.at = at; this.before = before; this.after = after; time = System.currentTimeMillis(); }
    }
    private final List<Edit> done = new ArrayList<>(), undone = new ArrayList<>();
    private boolean replaying, continuing;

    static boolean isNote(File f) {
        String e = Ui.ext(f).toLowerCase(Locale.ROOT);
        return e.equals("txt") || e.equals("md") || e.equals("markdown");
    }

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
        stamp = file.lastModified();
        length = file.length();
        // Windows line ends and the byte order mark are put back exactly as they were on saving.
        if (content.startsWith("\uFEFF")) { bom = true; content = content.substring(1); }
        int ends = content.length() - content.replace("\n", "").length();
        int windows = (content.length() - content.replace("\r\n", "").length()) / 2;
        if (ends > 0 && ends == windows) { crlf = true; content = content.replace("\r\n", "\n"); }
        saved = content;
        note = isNote(file);
        size = Ui.prefs(this).getFloat(note ? "note_size" : "text_size", note ? 16 : 13);
        wrap = note || Ui.prefs(this).getBoolean("wrap", true);

        LinearLayout root = Ui.column(this);
        Ui.page(root);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, note ? R.drawable.ic_back : R.drawable.ic_close, "Close", v -> onBackPressed()));
        LinearLayout names = Ui.column(this);
        title = Ui.medium(this, "", note ? 18 : 16, Ui.text);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        names.addView(title);
        status = Ui.label(this, "", 11, Ui.subtext);
        status.setSingleLine();
        names.addView(status);
        names.setOnClickListener(v -> rename());
        bar.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        if (note) {
            mode = Ui.iconButton(this, R.drawable.ic_read, "Read", v -> setReading(reading.getVisibility() != View.VISIBLE));
            bar.addView(mode);
        }
        bar.addView(Ui.iconButton(this, R.drawable.ic_search, "Find in text", v -> toggleFind()));
        if (note) bar.addView(Ui.iconButton(this, R.drawable.ic_more, "More", v -> more()));
        else bar.addView(Ui.iconButton(this, R.drawable.ic_check, "Save", v -> save(true)));
        root.addView(bar);
        showName();

        if (!note) {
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
            root.addView(tools);
        }
        buildFind(root);
        root.addView(Ui.divider(this));
        if (note) buildTitle(root);

        editor = new EditText(this);
        editor.setTextColor(Ui.text);
        editor.setHintTextColor(Ui.alpha(Ui.subtext, 0x88));
        editor.setTextSize(size);
        editor.setGravity(Gravity.TOP);
        Ui.page(editor);
        if (note) {
            editor.setHint(L.t("Write here…"));
            editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
            editor.setLineSpacing(0, 1.22f);
            editor.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 40));
            SpannableString styled = new SpannableString(content);
            if (content.length() <= STYLE_LIMIT) Markdown.style(styled, 0, content.length());
            editor.setText(styled, TextView.BufferType.EDITABLE);
        } else {
            editor.setTypeface(Typeface.MONOSPACE);
            editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            int p = Ui.dp(this, 14);
            editor.setPadding(p, p, p, p);
            editor.setText(content);
        }
        editor.addTextChangedListener(watcher());
        root.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1));

        if (note) {
            reading = new ScrollView(this);
            page = Ui.label(this, "", size, Ui.text);
            page.setLineSpacing(0, 1.25f);
            page.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 40));
            page.setMovementMethod(LinkMovementMethod.getInstance());
            page.setHighlightColor(0);
            reading.addView(page);
            reading.setVisibility(View.GONE);
            root.addView(reading, new LinearLayout.LayoutParams(-1, 0, 1));
            toolbar = buildToolbar();
            root.addView(toolbar);
        } else root.addView(Ui.footer(this));
        setContentView(root);
        if (!note) applyWrap();
        count();

        // A new note is ready for typing at once; an old one opens calm, to be read first.
        if (note && content.isEmpty()) {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            editor.requestFocus();
            editor.postDelayed(this::showKeys, 250);
        } else getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void showKeys() {
        InputMethodManager keys = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keys != null && !isFinishing()) keys.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
    }

    /** In a note the name is a title on the page, as in Obsidian; the bar says where the note lives. */
    private EditText heading;

    private void showName() {
        if (note) {
            title.setText(Places.name(file.getParentFile()));
            if (heading != null) heading.setText(bareName());
        } else title.setText(file.getName());
    }

    private String bareName() {
        String n = file.getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    private void buildTitle(LinearLayout root) {
        heading = new EditText(this);
        heading.setText(bareName());
        heading.setHint(L.t("Title"));
        heading.setContentDescription(L.t("Title"));
        heading.setTextColor(Ui.text);
        heading.setHintTextColor(Ui.alpha(Ui.subtext, 0x80));
        heading.setTextSize(24);
        heading.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        heading.setBackground(null);
        heading.setSingleLine();
        heading.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        heading.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        heading.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 2));
        heading.setOnFocusChangeListener((v, has) -> { if (!has) commitTitle(); });
        heading.setOnEditorActionListener((v, action, event) -> {
            editor.requestFocus();
            return true;
        });
        root.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        // Opening a note starts on its text, not on its title.
        root.setFocusableInTouchMode(true);
    }

    /** The file takes the name written as the title, if that name is free. */
    private void commitTitle() {
        if (heading == null) return;
        String wanted = heading.getText().toString().trim();
        if (wanted.equals(bareName())) return;
        String end = file.getName().substring(bareName().length());
        File to = new File(file.getParentFile(), wanted + end);
        save(false);
        if (wanted.isEmpty() || wanted.startsWith(".") || wanted.contains("/") || wanted.contains("\\")
                || (to.exists() && !to.getName().equalsIgnoreCase(file.getName())) || !file.renameTo(to)) {
            Toast.makeText(this, L.t("Could not rename"), Toast.LENGTH_SHORT).show();
            heading.setText(bareName());
            return;
        }
        History.add(this, L.f("Renamed %s", file.getName()), to.getName(), "");
        Places.moved(this, file, to);
        file = to;
        stamp = file.lastModified();
    }

    private TextWatcher watcher() {
        return new TextWatcher() {
            private String removed = "";
            private int from, added;

            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                removed = s.subSequence(start, start + count).toString();
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
                from = start;
                added = count;
                String now = s.subSequence(start, start + count).toString();
                if (now.equals(removed)) return;
                changed = true;
                if (!replaying) remember(start, removed, now);
            }

            public void afterTextChanged(Editable e) {
                boolean enter = note && !replaying && !continuing && added == 1 && removed.isEmpty()
                        && from < e.length() && e.charAt(from) == '\n';
                if (enter) continueList(e, from);
                if (note) restyle(e, from, added, removed);
                count();
                if (findBar.getVisibility() == View.VISIBLE) search(false);
                if (note && changed) {
                    handler.removeCallbacks(autosave);
                    handler.postDelayed(autosave, 1200);
                }
            }
        };
    }

    private void restyle(Editable e, int from, int added, String removed) {
        if (e.length() > STYLE_LIMIT) return;
        int to = Math.min(e.length(), from + added);
        String all = e.toString();
        int a = all.lastIndexOf('\n', Math.min(from, all.length()) - 1) + 1;
        int b = all.indexOf('\n', to);
        String lines = all.substring(a, b < 0 ? all.length() : b);
        // A code fence changes everything under it.
        if (removed.contains("`") || lines.contains("```")) to = all.length();
        Markdown.style(e, from, to);
    }

    /** Enter inside a list starts the next item; Enter on an empty item ends the list. */
    private void continueList(Editable e, int newline) {
        String all = e.toString();
        int start = all.lastIndexOf('\n', newline - 1) + 1;
        String line = all.substring(start, newline);
        String next;
        Matcher m;
        int mark;
        if ((m = Markdown.TASK.matcher(line)).find()) {
            mark = m.end();
            next = m.group(1) + "- [ ] ";
        } else if ((m = Markdown.BULLET.matcher(line)).find()) {
            mark = m.end();
            next = line.substring(0, mark);
        } else if ((m = Markdown.NUMBER.matcher(line)).find()) {
            mark = m.end();
            next = m.group(1) + (Long.parseLong(m.group(2)) + 1) + m.group(3) + " ";
        } else return;
        continuing = true;
        if (line.substring(mark).trim().isEmpty()) e.delete(start, newline + 1);
        else e.insert(newline + 1, next);
        continuing = false;
    }

    private void remember(int start, String before, String after) {
        undone.clear();
        long now = System.currentTimeMillis();
        if (!done.isEmpty()) {
            Edit last = done.get(done.size() - 1);
            // Letters typed one after another are taken back together.
            if (now - last.time < 900 && start >= last.at && start + before.length() == last.at + last.after.length()
                    && !after.contains("\n") && !last.after.contains("\n")) {
                last.after = last.after.substring(0, start - last.at) + after;
                last.time = now;
                return;
            }
        }
        done.add(new Edit(start, before, after));
        if (done.size() > 300) done.remove(0);
    }

    private void undo(boolean redo) {
        List<Edit> from = redo ? undone : done, to = redo ? done : undone;
        if (from.isEmpty()) return;
        Edit x = from.remove(from.size() - 1);
        String out = redo ? x.before : x.after, in = redo ? x.after : x.before;
        if (x.at + out.length() > editor.length()) return;
        replaying = true;
        editor.getText().replace(x.at, x.at + out.length(), in);
        replaying = false;
        editor.setSelection(Math.min(editor.length(), x.at + in.length()));
        x.time = 0;
        to.add(x);
    }

    // ---------- the writing bar ----------

    private View buildToolbar() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setBackgroundColor(Ui.surface);
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        key(row, "↶", "Undo", () -> undo(false)).setTextSize(24);
        key(row, "↷", "Redo", () -> undo(true)).setTextSize(24);
        key(row, "H", "Heading", this::heading);
        key(row, "B", "Bold", () -> around("**")).setTypeface(Typeface.DEFAULT_BOLD);
        key(row, "I", "Italic", () -> around("*")).setTypeface(Typeface.SERIF, Typeface.ITALIC);
        SpannableString struck = new SpannableString("S");
        struck.setSpan(new StrikethroughSpan(), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key(row, "S", "Strikethrough", () -> around("~~")).setText(struck);
        key(row, "☐", "Checkbox", this::checkbox);
        key(row, "•", "Bullet list", () -> prefix("- ", Markdown.BULLET));
        key(row, "1.", "Numbered list", this::numbered);
        key(row, "❝", "Quote", () -> prefix("> ", Markdown.QUOTE));
        key(row, "</>", "Code", this::code);
        key(row, "[[ ]]", "Link to a note", () -> insert("[[", "]]"));
        key(row, "URL", "Web link", () -> insert("[", "](https://)"));
        scroll.addView(row);
        return scroll;
    }

    private TextView key(LinearLayout row, String face, String name, Runnable action) {
        TextView t = Ui.medium(this, face, 17, Ui.text);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(Ui.dp(this, 46));
        t.setMinHeight(Ui.dp(this, 46));
        t.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        t.setContentDescription(L.t(name));
        Ui.ripple(t, false);
        t.setOnClickListener(v -> action.run());
        row.addView(t);
        return t;
    }

    private void insert(String open, String close) {
        int a = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int b = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        String chosen = editor.getText().toString().substring(a, b);
        editor.getText().replace(a, b, open + chosen + close);
        if (chosen.isEmpty()) editor.setSelection(a + open.length());
        else editor.setSelection(a + open.length(), a + open.length() + chosen.length());
    }

    /** Puts the marks around the chosen words, or takes them off when they are already there. */
    private void around(String mark) {
        int a = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int b = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        String all = editor.getText().toString();
        int n = mark.length();
        if (a >= n && b + n <= all.length() && all.startsWith(mark, a - n) && all.startsWith(mark, b)) {
            editor.getText().delete(b, b + n);
            editor.getText().delete(a - n, a);
            editor.setSelection(a - n, b - n);
        } else insert(mark, mark);
    }

    /** The starts of every line the selection touches. */
    private List<Integer> lineStarts() {
        String all = editor.getText().toString();
        int a = Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd()));
        int b = Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd()));
        List<Integer> out = new ArrayList<>();
        out.add(all.lastIndexOf('\n', a - 1) + 1);
        for (int i = all.indexOf('\n', a); i >= 0 && i < b; i = all.indexOf('\n', i + 1)) out.add(i + 1);
        return out;
    }

    private String lineAt(int start) {
        String all = editor.getText().toString();
        int end = all.indexOf('\n', start);
        return all.substring(start, end < 0 ? all.length() : end);
    }

    /** Changes the start of a line and leaves the cursor after the new mark when it stood before it. */
    private void swap(int start, int old, String fresh) {
        int cursor = editor.getSelectionStart();
        boolean single = cursor == editor.getSelectionEnd();
        editor.getText().replace(start, start + old, fresh);
        if (single && cursor >= start && cursor <= start + old) editor.setSelection(start + fresh.length());
    }

    private void prefix(String mark, java.util.regex.Pattern kind) {
        List<Integer> starts = lineStarts();
        boolean all = true;
        for (int start : starts) all &= kind.matcher(lineAt(start)).find() && !Markdown.TASK.matcher(lineAt(start)).find();
        Collections.reverse(starts);
        for (int start : starts) {
            String line = lineAt(start);
            Matcher m = kind.matcher(line);
            if (all && m.find()) swap(start, m.end(), "");
            else if (!m.find()) swap(start, 0, mark);
        }
    }

    private void numbered() {
        List<Integer> starts = lineStarts();
        boolean all = true;
        for (int start : starts) all &= Markdown.NUMBER.matcher(lineAt(start)).find();
        for (int i = starts.size() - 1; i >= 0; i--) {
            String line = lineAt(starts.get(i));
            Matcher m = Markdown.NUMBER.matcher(line);
            boolean has = m.find();
            if (all) swap(starts.get(i), m.end(), "");
            else swap(starts.get(i), has ? m.end() : 0, (i + 1) + ". ");
        }
    }

    /** Nothing, then an empty box, then a ticked box, then nothing again. */
    private void checkbox() {
        List<Integer> starts = lineStarts();
        Collections.reverse(starts);
        for (int start : starts) {
            String line = lineAt(start);
            Matcher task = Markdown.TASK.matcher(line);
            if (!task.find()) {
                Matcher bullet = Markdown.BULLET.matcher(line);
                swap(start, bullet.find() ? bullet.end() : 0, "- [ ] ");
            } else if (task.group(2).equals(" ")) editor.getText().replace(start + task.start(2), start + task.end(2), "x");
            else swap(start, task.end(), "");
        }
    }

    private void heading() {
        int start = lineStarts().get(0);
        Matcher m = Markdown.HEADING.matcher(lineAt(start));
        if (!m.find()) swap(start, 0, "# ");
        else if (m.group(1).length() < 3) swap(start, m.end(), m.group(1) + "# ");
        else swap(start, m.end(), "");
    }

    private void code() {
        int a = editor.getSelectionStart(), b = editor.getSelectionEnd();
        if (a != b && editor.getText().toString().substring(Math.min(a, b), Math.max(a, b)).contains("\n")) insert("```\n", "\n```");
        else around("`");
    }

    // ---------- reading ----------

    private void setReading(boolean on) {
        if (on) {
            commitTitle();
            save(false);
            InputMethodManager keys = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keys != null) keys.hideSoftInputFromWindow(editor.getWindowToken(), 0);
            if (findBar.getVisibility() == View.VISIBLE) toggleFind();
            render();
        }
        reading.setVisibility(on ? View.VISIBLE : View.GONE);
        editor.setVisibility(on ? View.GONE : View.VISIBLE);
        toolbar.setVisibility(on ? View.GONE : View.VISIBLE);
        mode.setImageResource(on ? R.drawable.ic_edit : R.drawable.ic_read);
        mode.setContentDescription(L.t(on ? "Write" : "Read"));
    }

    private void render() {
        page.setTextSize(size);
        page.setText(Markdown.render(this, editor.getText().toString(), new Markdown.Reader() {
            @Override public void box(int where) {
                if (where >= editor.length()) return;
                char now = editor.getText().charAt(where);
                editor.getText().replace(where, where + 1, now == ' ' ? "x" : " ");
                save(false);
                render();
            }
            @Override public void wiki(String name) { openNote(name); }
            @Override public void web(String url) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url.contains("://") ? url : "https://" + url)));
                } catch (Exception e) {
                    Toast.makeText(EditorActivity.this, L.t("No app can open this file"), Toast.LENGTH_SHORT).show();
                }
            }
        }));
    }

    /** [[Name]] opens the note of that name in the same folder, and starts it when there is none. */
    private void openNote(String wanted) {
        String name = wanted.trim();
        int bar = name.indexOf('|');
        if (bar > 0) name = name.substring(0, bar).trim();
        if (name.isEmpty() || name.contains("/") || name.equals("..")) return;
        File folder = file.getParentFile();
        File to = null;
        for (String ending : new String[]{"", ".md", ".txt"}) {
            File f = new File(folder, name + ending);
            if (f.isFile() && Ui.isText(f)) { to = f; break; }
        }
        if (to == null) {
            to = new File(folder, name + ".md");
            try {
                if (!to.createNewFile() && !to.isFile()) return;
            } catch (IOException e) {
                Toast.makeText(this, L.t("Could not create it"), Toast.LENGTH_SHORT).show();
                return;
            }
        }
        save(false);
        Opener.screen(this, new Intent(this, EditorActivity.class).putExtra("path", to.getPath()));
    }

    // ---------- menu ----------

    private void more() {
        Sheet s = new Sheet(this, file.getName());
        s.item(R.drawable.ic_info, L.t("Details"), () -> { save(false); Details.show(this, file); });
        s.item(R.drawable.ic_share, L.t("Share"), () -> { save(false); Opener.share(this, Collections.singletonList(file)); });
        s.item(R.drawable.ic_edit, L.t("Rename"), this::rename);
        s.item(R.drawable.ic_text, L.t("Larger text"), () -> resize(1));
        s.item(R.drawable.ic_text, L.t("Smaller text"), () -> resize(-1));
        s.show();
    }

    private void rename() {
        Sheet.input(this, L.t("File name"), file.getName(), false, value -> {
            String n = value.trim();
            if (n.isEmpty() || n.equals(file.getName())) return;
            if (!n.contains(".")) n += "." + Ui.ext(file);
            File to = new File(file.getParentFile(), n);
            if (note) save(false);
            if (n.contains("/") || n.equals("..") || to.exists() || !file.renameTo(to)) {
                Toast.makeText(this, L.t("Could not rename"), Toast.LENGTH_SHORT).show();
                return;
            }
            file = to;
            stamp = file.lastModified();
            showName();
        });
    }

    private TextView tool(String text, View.OnClickListener action) {
        TextView t = Ui.chip(this, text, false);
        t.setOnClickListener(action);
        return t;
    }

    private void resize(int by) {
        size = Math.max(9, Math.min(30, size + by));
        editor.setTextSize(size);
        if (page != null) page.setTextSize(size);
        Ui.prefs(this).edit().putFloat(note ? "note_size" : "text_size", size).apply();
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
        status.setText(note ? L.f("Words: %d", words) : L.f("%d lines · %d words", lines, words));
    }

    // ---------- find and replace ----------

    private static final class Mark extends BackgroundColorSpan {
        Mark(int color) { super(color); }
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
        if (reading != null && reading.getVisibility() == View.VISIBLE) setReading(false);
        boolean open = findBar.getVisibility() != View.VISIBLE;
        findBar.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            needle.requestFocus();
            search(true);
        } else clearMarks();
    }

    private void clearMarks() {
        Editable text = editor.getText();
        for (Mark mark : text.getSpans(0, text.length(), Mark.class)) text.removeSpan(mark);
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
        int wide = needle.length();
        for (int i = 0; i < matches.size() && i < 400; i++) paint(matches.get(i), wide, Ui.alpha(Ui.accent, 0x44));
        if (matches.isEmpty()) return;
        paint(matches.get(at), wide, Ui.alpha(Ui.accent, 0x99));
        if (move) editor.bringPointIntoView(matches.get(at));
    }

    private void paint(int start, int wide, int color) {
        if (start + wide <= editor.length())
            editor.getText().setSpan(new Mark(color), start, start + wide, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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
        int wide = needle.length();
        String with = other.getText().toString();
        // From the end, so the earlier places do not move.
        for (int i = where.size() - 1; i >= 0; i--) editor.getText().replace(where.get(i), where.get(i) + wide, with);
        if (all) Toast.makeText(this, L.f("%d replaced", where.size()), Toast.LENGTH_SHORT).show();
    }

    // ---------- saving ----------

    private void fail(String message) {
        Toast.makeText(this, L.t(message), Toast.LENGTH_LONG).show();
        finish();
    }

    private File beside() {
        String n = file.getName();
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n, ending = dot > 0 ? n.substring(dot) : "";
        for (int i = 2; ; i++) {
            File f = new File(file.getParentFile(), base + " (" + i + ")" + ending);
            if (!f.exists()) return f;
        }
    }

    private boolean save(boolean tell) {
        handler.removeCallbacks(autosave);
        if (editor == null) return true;
        String text = editor.getText().toString();
        if (text.equals(saved)) {
            changed = false;
            if (tell) Toast.makeText(this, L.t("Saved"), Toast.LENGTH_SHORT).show();
            return true;
        }
        // Changed by someone else while open (the computer, another app): both versions are kept.
        if (file.exists() && (file.lastModified() != stamp || file.length() != length)) {
            file = beside();
            showName();
            Toast.makeText(this, L.f("The file was changed elsewhere. Your text is now in %s", file.getName()), Toast.LENGTH_LONG).show();
        }
        File part = new File(file.getParentFile(), ".aura-edit-" + System.nanoTime());
        try {
            String out = crlf ? text.replace("\n", "\r\n") : text;
            try (OutputStream stream = new FileOutputStream(part)) {
                if (bom) stream.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
                stream.write(out.getBytes(StandardCharsets.UTF_8));
            }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            saved = text;
            stamp = file.lastModified();
            length = file.length();
            changed = false;
            if (tell) Toast.makeText(this, L.t("Saved"), Toast.LENGTH_SHORT).show();
            return true;
        } catch (IOException e) {
            part.delete();
            Toast.makeText(this, L.t("Could not save"), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Override protected void onPause() {
        commitTitle();
        if (note && changed) save(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(autosave);
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (findBar != null && findBar.getVisibility() == View.VISIBLE) { toggleFind(); return; }
        if (note) {
            commitTitle();
            if (!changed || save(false)) { finish(); return; }
        } else if (!changed || editor.getText().toString().equals(saved)) {
            finish();
            return;
        }
        new Sheet(this, L.t("Unsaved changes"))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Discard"), false, () -> { changed = false; finish(); })
                .button(L.t("Save"), true, () -> { if (save(false)) finish(); })
                .show();
    }
}
