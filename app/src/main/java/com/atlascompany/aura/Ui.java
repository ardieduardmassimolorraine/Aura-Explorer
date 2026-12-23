package com.atlascompany.aura;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/** Theme colors and small view builders shared by every screen. */
final class Ui {
    static final String[] MODES = {"Dark", "Pure black", "Light"};
    static final String[] ACCENTS = {"Neon red", "Violet", "Cyan", "Emerald", "Gold"};
    private static final int[] ACCENT_COLORS = {0xFFFF1744, 0xFFB14CFF, 0xFF00BCD4, 0xFF00C853, 0xFFD4A017};
    private static final int[] ACCENT_STYLES = {R.style.AccentRed, R.style.AccentPurple, R.style.AccentCyan, R.style.AccentGreen, R.style.AccentGold};

    static int bg, surface, text, subtext, accent, line;

    static final String FOOTER = "Atlas Company  ·  v" + BuildConfig.VERSION_NAME;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aura", Context.MODE_PRIVATE);
    }

    /** Call before super.onCreate. */
    static void apply(Activity a) {
        int mode = prefs(a).getInt("mode", 0);
        int acc = prefs(a).getInt("accent", 0);
        a.setTheme(mode == 2 ? R.style.AppLight : R.style.AppDark);
        a.getTheme().applyStyle(ACCENT_STYLES[acc], true);
        accent = ACCENT_COLORS[acc];
        if (mode == 2) {
            bg = 0xFFF6F5F7; surface = 0xFFFFFFFF; text = 0xFF17151A; subtext = 0xFF6D6873; line = 0xFFE4E1E8;
        } else if (mode == 1) {
            bg = 0xFF000000; surface = 0xFF0D0D10; text = 0xFFF2F0F4; subtext = 0xFF918C99; line = 0xFF1F1D24;
        } else {
            bg = 0xFF0B0A0E; surface = 0xFF15131A; text = 0xFFF2F0F4; subtext = 0xFF968F9F; line = 0xFF2A2631;
        }
        a.getWindow().setStatusBarColor(mode == 2 ? 0xFF17151A : bg);
        a.getWindow().setNavigationBarColor(mode == 2 ? 0xFF17151A : surface);
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    static GradientDrawable round(Context c, int fill, int stroke, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radius));
        if (stroke != 0) d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static TextView label(Context c, String s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(line);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1))));
        return v;
    }

    static ImageView iconButton(Context c, int res, String description, View.OnClickListener l) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(text);
        int p = dp(c, 12);
        v.setPadding(p, p, p, p);
        v.setContentDescription(description);
        TypedValue tv = new TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        v.setBackgroundResource(tv.resourceId);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        return v;
    }

    static TextView action(Context c, int icon, String name, View.OnClickListener l) {
        TextView t = label(c, name, 11, text);
        t.setGravity(Gravity.CENTER);
        android.graphics.drawable.Drawable d = c.getDrawable(icon).mutate();
        d.setTint(accent);
        d.setBounds(0, 0, dp(c, 22), dp(c, 22));
        t.setCompoundDrawables(null, d, null, null);
        t.setPadding(0, dp(c, 8), 0, dp(c, 6));
        TypedValue tv = new TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        t.setBackgroundResource(tv.resourceId);
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return t;
    }

    static TextView footer(Context c) {
        TextView t = label(c, FOOTER, 10, subtext);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.12f);
        t.setPadding(0, dp(c, 4), 0, dp(c, 4));
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = label(c, s, 17, text);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(0.14f);
        t.setShadowLayer(dp(c, 8), 0, 0, accent);
        return t;
    }

    interface TextResult { void accept(String value); }

    static void prompt(Context c, String title, String initial, boolean password, TextResult result) {
        EditText input = new EditText(c);
        input.setText(initial);
        input.setSingleLine();
        if (password) input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        FrameLayout box = new FrameLayout(c);
        box.setPadding(dp(c, 20), dp(c, 8), dp(c, 20), 0);
        box.addView(input);
        new AlertDialog.Builder(c).setTitle(title).setView(box)
                .setPositiveButton("OK", (d, w) -> result.accept(input.getText().toString()))
                .setNegativeButton("Cancel", null).show();
        input.requestFocus();
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = b;
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
        return String.format(Locale.US, "%.1f %s", v, u[i]);
    }

    static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isImage(File f) {
        String e = ext(f);
        for (String s : new String[]{"jpg", "jpeg", "png", "gif", "webp", "bmp", "heic"}) if (s.equals(e)) return true;
        return false;
    }

    static boolean isArchive(File f) {
        String e = ext(f);
        for (String s : new String[]{"zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "cab", "001"}) if (s.equals(e)) return true;
        return false;
    }

    static boolean isText(File f) {
        String e = ext(f);
        for (String s : new String[]{"txt", "md", "json", "xml", "html", "htm", "css", "js", "ts", "java", "kt", "py", "c", "cpp", "h", "sh", "csv", "log", "ini", "yml", "yaml", "gradle", "properties", "conf", "srt"}) if (s.equals(e)) return true;
        return false;
    }

    static int iconFor(File f, boolean dir) {
        if (dir) return R.drawable.ic_folder;
        if (isImage(f)) return R.drawable.ic_image;
        if (isArchive(f)) return R.drawable.ic_archive;
        if (isText(f)) return R.drawable.ic_text;
        switch (ext(f)) {
            case "mp4": case "mkv": case "avi": case "mov": case "webm": case "3gp": return R.drawable.ic_video;
            case "mp3": case "wav": case "flac": case "ogg": case "m4a": case "aac": case "opus": return R.drawable.ic_audio;
            case "apk": return R.drawable.ic_apk;
            default: return R.drawable.ic_file;
        }
    }
}
