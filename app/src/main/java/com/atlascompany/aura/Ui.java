package com.atlascompany.aura;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/** Theme colors, file types and small view builders shared by every screen. */
final class Ui {
    static final String[] MODES = {"Dark", "Pure black", "Light", "Graphite"};
    static final String[] ACCENTS = {"Neon red", "Violet", "Cyan", "Emerald", "Gold", "Blue", "Pink", "Orange"};
    static final int[] ACCENT_COLORS = {0xFFFF1744, 0xFFB14CFF, 0xFF00BCD4, 0xFF00C853, 0xFFD4A017, 0xFF3D7BFF, 0xFFFF3D9A, 0xFFFF6D1F};
    private static final int[] ACCENT_STYLES = {R.style.AccentRed, R.style.AccentPurple, R.style.AccentCyan, R.style.AccentGreen,
            R.style.AccentGold, R.style.AccentBlue, R.style.AccentPink, R.style.AccentOrange};

    static int bg, surface, raised, text, subtext, accent, line;
    static boolean light;

    static final String FOOTER = "Atlas Company  ·  v" + BuildConfig.VERSION_NAME;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aura", Context.MODE_PRIVATE);
    }

    static String themeKey(Context c) {
        SharedPreferences p = prefs(c);
        return p.getInt("mode", 0) + ":" + p.getInt("accent", 0) + ":" + p.getInt("lang", 0) + ":" + p.getBoolean("compact", false) + ":" + panelCount(c);
    }

    /** Call before super.onCreate. */
    static void apply(Activity a) {
        L.load(a);
        int mode = prefs(a).getInt("mode", 0);
        int acc = prefs(a).getInt("accent", 0);
        light = mode == 2;
        a.setTheme(light ? R.style.AppLight : R.style.AppDark);
        a.getTheme().applyStyle(ACCENT_STYLES[acc], true);
        accent = ACCENT_COLORS[acc];
        if (mode == 2) {
            bg = 0xFFF6F5F7; surface = 0xFFFFFFFF; raised = 0xFFFFFFFF; text = 0xFF17151A; subtext = 0xFF6D6873; line = 0xFFE4E1E8;
        } else if (mode == 1) {
            bg = 0xFF000000; surface = 0xFF0B0B0E; raised = 0xFF131317; text = 0xFFF2F0F4; subtext = 0xFF918C99; line = 0xFF1F1D24;
        } else if (mode == 3) {
            bg = 0xFF1D1E25; surface = 0xFF262730; raised = 0xFF2F303B; text = 0xFFEEEEF3; subtext = 0xFFA5A6B5; line = 0xFF3A3B48;
        } else {
            bg = 0xFF0B0A0E; surface = 0xFF15131A; raised = 0xFF1D1A24; text = 0xFFF2F0F4; subtext = 0xFF968F9F; line = 0xFF2A2631;
        }
        a.getWindow().setStatusBarColor(light ? 0xFF1C1A20 : bg);
        a.getWindow().setNavigationBarColor(light ? 0xFF1C1A20 : surface);
    }

    static int panelCount(Context c) { return 2 + Math.max(0, Math.min(2, prefs(c).getInt("panels", 1))); }

    /** Buttons sink a little while pressed and spring back. */
    static void bounce(View v) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed}, ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.9f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.9f)).setDuration(90));
        states.addState(new int[0], ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f)).setDuration(160));
        v.setStateListAnimator(states);
    }

    /** Fades and lifts a view into place, one after another by position. */
    static void rise(View v, int position) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 18));
        v.animate().alpha(1f).translationY(0).setStartDelay(position * 22L).setDuration(240)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    static boolean animations(Context c) { return prefs(c).getBoolean("anim", true); }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    static GradientDrawable round(Context c, int fill, int stroke, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radius));
        if (stroke != 0) d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static void ripple(View v, boolean borderless) {
        TypedValue tv = new TypedValue();
        v.getContext().getTheme().resolveAttribute(borderless ? android.R.attr.selectableItemBackgroundBorderless
                : android.R.attr.selectableItemBackground, tv, true);
        v.setForeground(v.getContext().getDrawable(tv.resourceId));
    }

    static TextView label(Context c, String s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    static TextView medium(Context c, String s, float size, int color) {
        TextView t = label(c, s, size, color);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
        v.setContentDescription(L.t(description));
        ripple(v, true);
        bounce(v);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        return v;
    }

    /** Bottom bar button: icon above a short label. */
    static TextView action(Context c, int icon, String name, View.OnClickListener l) {
        TextView t = label(c, name, 11, text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        Drawable d = c.getDrawable(icon).mutate();
        d.setTint(accent);
        d.setBounds(0, 0, dp(c, 22), dp(c, 22));
        t.setCompoundDrawables(null, d, null, null);
        t.setPadding(0, dp(c, 8), 0, dp(c, 6));
        ripple(t, false);
        bounce(t);
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return t;
    }

    static TextView chip(Context c, String s, boolean on) {
        TextView t = medium(c, s, 12.5f, on ? text : subtext);
        t.setSingleLine();
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        t.setBackground(round(c, on ? alpha(accent, 0x2E) : raised, on ? accent : line, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(c, 6), 0);
        t.setLayoutParams(lp);
        return t;
    }

    static TextView footer(Context c) {
        TextView t = label(c, FOOTER, 10, subtext);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.14f);
        t.setPadding(0, dp(c, 3), 0, dp(c, 4));
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = medium(c, s, 17, text);
        t.setLetterSpacing(0.14f);
        t.setSingleLine();
        t.setShadowLayer(dp(c, 9), 0, 0, accent);
        return t;
    }

    /** Standard top bar with a back arrow and a glowing title. */
    static LinearLayout header(Activity a, String title) {
        LinearLayout bar = row(a);
        bar.setPadding(dp(a, 4), dp(a, 6), dp(a, 4), dp(a, 6));
        bar.addView(iconButton(a, R.drawable.ic_up, "Back", v -> a.onBackPressed()));
        ((ImageView) bar.getChildAt(0)).setImageResource(R.drawable.ic_back);
        TextView t = title(a, title);
        t.setPadding(dp(a, 6), 0, 0, 0);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return bar;
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = b;
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
        return String.format(Locale.US, "%.1f %s", v, u[i]);
    }

    static String items(int n) { return L.f(n == 1 ? "%d item" : "%d items", n); }

    static String date(Context c, long time) {
        String clock = DateFormat.getTimeFormat(c).format(time);
        if (DateUtils.isToday(time)) return L.t("Today") + " " + clock;
        if (DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return L.t("Yesterday") + " " + clock;
        return DateFormat.getDateFormat(c).format(time);
    }

    static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    static final int OTHER = 0, IMAGE = 1, VIDEO = 2, AUDIO = 3, DOC = 4, ARCHIVE = 5, APK = 6;

    private static final String IMAGES = " jpg jpeg png gif webp bmp heic heif avif ";
    private static final String VIDEOS = " mp4 mkv avi mov webm 3gp m4v ts flv ";
    private static final String AUDIOS = " mp3 wav flac ogg m4a aac opus mid amr ";
    private static final String DOCS = " pdf doc docx xls xlsx ppt pptx odt ods odp txt md csv rtf epub ";
    private static final String ARCHIVE_TYPES = " zip rar 7z tar gz tgz bz2 tbz2 xz txz iso cab 001 jar ";
    private static final String TEXTS = " txt md json xml html htm css js java kt py c cpp h sh csv log ini yml yaml gradle properties conf srt ";

    private static boolean in(String list, File f) {
        String e = ext(f);
        return !e.isEmpty() && list.contains(" " + e + " ");
    }

    static int kind(File f) {
        if (in(IMAGES, f)) return IMAGE;
        if (in(VIDEOS, f)) return VIDEO;
        if (in(AUDIOS, f)) return AUDIO;
        if (in(ARCHIVE_TYPES, f)) return ARCHIVE;
        if (in(DOCS, f)) return DOC;
        if (ext(f).equals("apk")) return APK;
        return OTHER;
    }

    static boolean isArchive(File f) { return kind(f) == ARCHIVE; }

    static boolean isText(File f) { return in(TEXTS, f); }

    static int iconFor(File f, boolean dir) {
        if (dir) return R.drawable.ic_folder;
        switch (kind(f)) {
            case IMAGE: return R.drawable.ic_image;
            case VIDEO: return R.drawable.ic_video;
            case AUDIO: return R.drawable.ic_audio;
            case ARCHIVE: return R.drawable.ic_archive;
            case APK: return R.drawable.ic_apk;
            case DOC: return R.drawable.ic_text;
            default: return isText(f) ? R.drawable.ic_text : R.drawable.ic_file;
        }
    }

    static int kindColor(int kind) {
        switch (kind) {
            case IMAGE: return 0xFF2FBF71;
            case VIDEO: return 0xFFA66BFF;
            case AUDIO: return 0xFFFF9230;
            case DOC: return 0xFF4C8DFF;
            case ARCHIVE: return 0xFFE0B020;
            case APK: return 0xFF17B8A6;
            default: return subtext;
        }
    }

    static int colorFor(File f, boolean dir) { return dir ? accent : subtext; }
}
