package com.atlascompany.aura;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/** Themes, file types and small view builders shared by every screen. */
final class Ui {
    static final class Theme {
        final String name;
        final boolean light;
        final int bg, surface, raised, text, subtext, line, style, accent;

        Theme(String name, boolean light, int style, int bg, int surface, int raised, int text, int subtext, int line, int accent) {
            this.name = name; this.light = light; this.style = style; this.bg = bg; this.surface = surface; this.raised = raised;
            this.text = text; this.subtext = subtext; this.line = line; this.accent = accent;
        }
    }

    /** Midnight for the dark, Prisma for the light; "Automatic" follows the phone. The quieter ones remain. */
    static final Theme[] THEMES = {
            new Theme("Midnight", false, R.style.Midnight, 0xFF0B1022, 0xFF141B36, 0xFF171F3F, 0xFFF4F6FF, 0xFFA9B2D0, 0xFF2B3560, 0xFF4FD2FF),
            new Theme("Prisma", true, R.style.Prisma, 0xFFF5F7FB, 0xFFFFFFFF, 0xFFEEF1F7, 0xFF111A2B, 0xFF5A6478, 0xFFE1E6F0, 0xFF0B5FD1),
            new Theme("Automatic", false, R.style.Midnight, 0xFF0B1022, 0xFF141B36, 0xFF171F3F, 0xFFF4F6FF, 0xFFA9B2D0, 0xFF2B3560, 0xFF4FD2FF),
            new Theme("Emerald", false, R.style.Emerald, 0xFF101513, 0xFF171E1B, 0xFF212A26, 0xFFE4EAE7, 0xFF8B9A93, 0xFF242E2A, 0xFF3FAE86),
            new Theme("Graphite", false, R.style.Graphite, 0xFF121314, 0xFF191B1D, 0xFF232629, 0xFFE6E8EA, 0xFF92979D, 0xFF272A2E, 0xFF8AA2BC),
            new Theme("Sapphire", false, R.style.Ocean, 0xFF10141A, 0xFF161C25, 0xFF202834, 0xFFE4E9F0, 0xFF8C97A8, 0xFF242C39, 0xFF5A8BD6),
            new Theme("Ruby", false, R.style.Ruby, 0xFF141112, 0xFF1C1719, 0xFF272023, 0xFFEDE6E8, 0xFFA09296, 0xFF2D2528, 0xFFC4515F),
            new Theme("Gold", false, R.style.Gold, 0xFF131210, 0xFF1B1916, 0xFF26231E, 0xFFECE8DF, 0xFF9E978A, 0xFF2B2822, 0xFFBE9A55),
            new Theme("Obsidian", false, R.style.Black, 0xFF000000, 0xFF0C0D0E, 0xFF17191B, 0xFFE6E8EA, 0xFF888E94, 0xFF1D2023, 0xFF4C93C9),
            new Theme("Daylight", true, R.style.Daylight, 0xFFF7F8F9, 0xFFFFFFFF, 0xFFECEFF2, 0xFF1C2024, 0xFF66707A, 0xFFE2E6EA, 0xFF2D6AAD),
            new Theme("Mint", true, R.style.Mint, 0xFFF5F8F6, 0xFFFFFFFF, 0xFFE9F0EC, 0xFF17211D, 0xFF617069, 0xFFDFE8E3, 0xFF1F7F5F),
            new Theme("Nebula", false, R.style.Nebula, 0xFF0D0A1B, 0xFF17122E, 0xFF201A3E, 0xFFF2EFFF, 0xFFABA3CC, 0xFF2F2756, 0xFFB79CFF),
    };

    // Each panel has its own color: blue, pink or coral, green, amber or violet.
    private static final int[] DARK_PANELS = {0xFF4FD2FF, 0xFFFF8AC2, 0xFF63E6B0, 0xFFFFD166};
    private static final int[] DARK_BACKS = {0xFF2A7FB8, 0xFFB8487E, 0xFF2C9A73, 0xFFB58A1F};
    private static final int[] DARK_TINTS = {0xFF122A48, 0xFF2E1C38, 0xFF11302F, 0xFF2E2920};
    private static final int[] LIGHT_PANELS = {0xFF0B5FD1, 0xFFC2371A, 0xFF0B7A55, 0xFF6B3FD4};
    private static final int[] LIGHT_FRONTS = {0xFF3F93FF, 0xFFFF6E4A, 0xFF22B47F, 0xFF9A74F0};

    /** The first panel wears the theme's own color; the others are always told apart. */
    static int panel(int i) {
        return i == 0 ? accent : panelOf(light, i);
    }

    /** The color a panel after the first one has in a light or a dark theme. */
    static int panelOf(boolean lightTheme, int i) { return (lightTheme ? LIGHT_PANELS : DARK_PANELS)[i % 4]; }

    static int panelTint(int i) {
        return light || (i == 0 && accent != DARK_PANELS[0]) ? alpha(panel(i), 0x26) : DARK_TINTS[i % 4];
    }

    static int folderFront(int color) {
        if (light) for (int i = 0; i < 4; i++) if (color == LIGHT_PANELS[i]) return LIGHT_FRONTS[i];
        return color;
    }

    static int folderBack(int color) {
        for (int i = 0; i < 4; i++) {
            if (light && color == LIGHT_PANELS[i]) return color;
            if (!light && color == DARK_PANELS[i]) return DARK_BACKS[i];
        }
        return shade(color, -0.35f);
    }

    static Theme theme = THEMES[0];
    static int bg, surface, raised, text, subtext, accent, line;
    static boolean light;

    static final String FOOTER = "Atlas Company  ·  v" + BuildConfig.VERSION_NAME;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aura", Context.MODE_PRIVATE);
    }

    static int themeIndex(Context c) { return Math.max(0, Math.min(THEMES.length - 1, prefs(c).getInt("theme", 0))); }

    static String themeKey(Context c) {
        int night = c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        boolean follows = THEMES[themeIndex(c)].name.equals("Automatic");
        return themeIndex(c) + ":" + prefs(c).getInt("lang", 0) + ":" + panelCount(c) + ":" + (follows ? night : 0);
    }

    /** Call before super.onCreate. */
    static void apply(Activity a) {
        L.load(a);
        theme = THEMES[themeIndex(a)];
        if (theme.name.equals("Automatic")) {
            int night = a.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            theme = THEMES[night == android.content.res.Configuration.UI_MODE_NIGHT_NO ? 1 : 0];
        }
        light = theme.light;
        bg = theme.bg; surface = theme.surface; raised = theme.raised; text = theme.text; subtext = theme.subtext; line = theme.line;
        accent = theme.accent;
        a.setTheme(light ? R.style.AppLight : R.style.AppDark);
        a.getTheme().applyStyle(theme.style, true);
        a.getWindow().setStatusBarColor(bg);
        a.getWindow().setNavigationBarColor(bg);
        if (light) {
            int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            a.getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    static int panelCount(Context c) { return 2 + Math.max(0, Math.min(2, prefs(c).getInt("panels", 0))); }

    /** 0 compact list, 1 list, 2 to 4 grids with bigger and bigger icons. A grid of three is the start. */
    static int zoom(Context c) { return Math.max(0, Math.min(4, prefs(c).getInt("zoom", 3))); }

    static boolean animations(Context c) { return prefs(c).getBoolean("anim", true); }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    /** Moves a color toward white (positive) or black (negative). */
    static int shade(int color, float by) {
        int to = by > 0 ? 255 : 0;
        float t = Math.abs(by);
        return Color.argb(Color.alpha(color), Math.round(Color.red(color) + (to - Color.red(color)) * t),
                Math.round(Color.green(color) + (to - Color.green(color)) * t), Math.round(Color.blue(color) + (to - Color.blue(color)) * t));
    }

    /** White or near-black, whichever reads better on this color. */
    static int on(int color) {
        return Color.red(color) * 0.299 + Color.green(color) * 0.587 + Color.blue(color) * 0.114 > 160 ? 0xFF14121A : 0xFFFFFFFF;
    }

    static GradientDrawable round(Context c, int fill, int stroke, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radius));
        if (stroke != 0) d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static GradientDrawable gradient(Context c, int from, int to, float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    /** A flat panel with a hairline around it; the hairline takes the accent on the active one. */
    static void card(View v, boolean active) {
        v.setBackground(round(v.getContext(), bg, active ? alpha(accent, 0xB0) : line, 8));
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
        int p = dp(c, 11);
        v.setPadding(p, p, p, p);
        v.setContentDescription(L.t(description));
        ripple(v, true);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 46), dp(c, 46)));
        return v;
    }

    /** Toolbar button: icon above a short label. */
    static TextView action(Context c, int icon, String name, int color, View.OnClickListener l) {
        TextView t = label(c, name, 10.5f, subtext);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        Drawable d = c.getDrawable(icon).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(c, 22), dp(c, 22));
        t.setCompoundDrawables(null, d, null, null);
        t.setCompoundDrawablePadding(dp(c, 2));
        t.setPadding(0, dp(c, 5), 0, dp(c, 3));
        ripple(t, true);
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return t;
    }

    static TextView chip(Context c, String s, boolean on) {
        TextView t = medium(c, s, 12.5f, on ? accent : subtext);
        t.setSingleLine();
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        t.setBackground(round(c, on ? alpha(accent, 0x22) : 0, on ? alpha(accent, 0x88) : line, 8));
        ripple(t, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(c, 6), 0);
        t.setLayoutParams(lp);
        return t;
    }

    static TextView footer(Context c) {
        TextView t = label(c, FOOTER, 9.5f, alpha(subtext, 0xB0));
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.16f);
        t.setPadding(0, dp(c, 3), 0, dp(c, 4));
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = medium(c, s, 18, text);
        t.setLetterSpacing(0.1f);
        t.setSingleLine();
        return t;
    }

    /** Standard top bar with a back arrow and a title. */
    static LinearLayout header(Activity a, String title) {
        LinearLayout bar = row(a);
        bar.setPadding(dp(a, 6), dp(a, 8), dp(a, 6), dp(a, 8));
        ImageView back = iconButton(a, R.drawable.ic_back, "Back", v -> a.onBackPressed());
        bar.addView(back);
        TextView t = new FitText(a, 18);
        t.setText(title);
        t.setTextColor(text);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(a, 6), dp(a, 2), 0, dp(a, 2));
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

    private static java.text.DateFormat clockFormat, dayFormat;

    static String date(Context c, long time) {
        // Creating these for every row makes long lists stutter.
        if (clockFormat == null) {
            clockFormat = DateFormat.getTimeFormat(c.getApplicationContext());
            dayFormat = DateFormat.getDateFormat(c.getApplicationContext());
        }
        String clock = clockFormat.format(time);
        if (DateUtils.isToday(time)) return L.t("Today") + " " + clock;
        if (DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return L.t("Yesterday") + " " + clock;
        return dayFormat.format(time);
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

    /** Small one-color glyph for menus. */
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
            case IMAGE: return light ? 0xFF0B7A55 : 0xFF63E6B0;
            case VIDEO: return light ? 0xFF6B3FD4 : 0xFFB79CFF;
            case AUDIO: return light ? 0xFFB4530F : 0xFFFFAE70;
            case DOC: return light ? 0xFF1457D9 : 0xFF8FB8FF;
            case ARCHIVE: return light ? 0xFF8A5A00 : 0xFFFFD166;
            case APK: return light ? 0xFF08707F : 0xFF5EE0D2;
            default: return light ? 0xFF5A6478 : 0xFFB8C0DA;
        }
    }

    static int colorFor(File f, boolean dir) {
        if (dir) return accent;
        String e = ext(f);
        if (e.equals("pdf")) return light ? 0xFFC02B3C : 0xFFFF8A96;
        if (e.startsWith("xls") || e.equals("csv") || e.equals("ods")) return kindColor(IMAGE);
        if (e.startsWith("ppt") || e.equals("odp")) return kindColor(AUDIO);
        return kindColor(kind(f));
    }
}
