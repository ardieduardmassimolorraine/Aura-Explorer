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
        /** One color for each panel; the first is the theme's own. */
        final int[] panels;
        /** The dark end of each panel's gradient; only the textured looks have it. */
        int[] deep;

        Theme rich(int... dark) { deep = dark; return this; }

        Theme(String name, boolean light, int style, int bg, int surface, int raised, int text, int subtext, int line, int accent,
              int second, int third, int fourth) {
            this.name = name; this.light = light; this.style = style; this.bg = bg; this.surface = surface; this.raised = raised;
            this.text = text; this.subtext = subtext; this.line = line; this.accent = accent;
            panels = new int[]{accent, second, third, fourth};
        }
    }

    /** The looks to choose from. */
    static final Theme[] THEMES = {
            new Theme("Midnight", false, R.style.Midnight, 0xFF0B1022, 0xFF141B36, 0xFF171F3F, 0xFFF4F6FF, 0xFFA9B2D0, 0xFF2B3560, 0xFF4FD2FF, 0xFFD9B46A, 0xFF62C6A2, 0xFFC98A5B),
            new Theme("Daylight", true, R.style.Daylight, 0xFFF7F8F9, 0xFFFFFFFF, 0xFFECEFF2, 0xFF1C2024, 0xFF66707A, 0xFFE2E6EA, 0xFF2D6AAD, 0xFF8A6512, 0xFF1F7F5F, 0xFFA85A2A),
            new Theme("Onyx", false, R.style.Onyx, 0xFF000000, 0xFF101114, 0xFF181A1F, 0xFFF2F2F0, 0xFFA2A6AE, 0xFF282B32, 0xFFD4AF6A, 0xFF6FB6E8, 0xFF62C6A2, 0xFFC98A5B),
            new Theme("Ivory", true, R.style.Ivory, 0xFFF6F1E7, 0xFFFFFCF5, 0xFFEDE6D7, 0xFF24201A, 0xFF6E665A, 0xFFE2D9C6, 0xFF1F4E79, 0xFF8A6512, 0xFF2F6F55, 0xFF9C4F2A),
            new Theme("Carbon Red", false, R.style.CarbonRed, 0xFF0C0D10, 0xFF1B1D23, 0xFF1E2027, 0xFFF6F6F7, 0xFFA4A7B0, 0xFF2A2C34, 0xFFFF4D63, 0xFFC9D1DC, 0xFFFFB454, 0xFF7FC4E8)
                    .rich(0xFFB20E29, 0xFF737F91, 0xFFB46710, 0xFF2B6893),
    };

    /** The colors of the panels follow the theme. */
    static int panel(int i) { return theme.panels[i % 4]; }

    static int panelTint(int i) { return alpha(panel(i), light ? 0x1C : 0x24); }

    static int folderFront(int color) { return light ? shade(color, 0.24f) : color; }

    static int folderBack(int color) { return light ? color : shade(color, -0.34f); }

    static Theme theme = THEMES[0];

    static boolean rich() { return theme.deep != null; }

    /** The dark end of a color's gradient. */
    static int deep(int color) {
        if (theme.deep != null) for (int i = 0; i < 4; i++) if (theme.panels[i] == color) return theme.deep[i];
        return shade(color, -0.36f);
    }

    /** The background of a whole screen; a textured look lets the window's own show through. */
    static void page(View v) {
        if (rich()) v.setBackground(null);
        else v.setBackgroundColor(bg);
    }

    static int statusColor() { return rich() ? 0 : bg; }
    static int bg, surface, raised, text, subtext, accent, line;
    static boolean light;

    static final String FOOTER = "Atlas Company  ·  v" + BuildConfig.VERSION_NAME;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aura", Context.MODE_PRIVATE);
    }

    static int themeIndex(Context c) {
        // Versions before 3.6 had more themes; their light ones become Daylight.
        int was = prefs(c).getInt("theme", 0);
        int fallback = was == 1 || was == 9 || was == 10 ? 1 : 0;
        return Math.max(0, Math.min(THEMES.length - 1, prefs(c).getInt("look", fallback)));
    }

    static String themeKey(Context c) {
        return themeIndex(c) + ":" + prefs(c).getInt("lang", 0) + ":" + panelCount(c);
    }

    /** The language and colors alone, for a box shown over another app. */
    static void colors(Context c) {
        L.load(c);
        theme = THEMES[themeIndex(c)];
        light = theme.light;
        bg = theme.bg; surface = theme.surface; raised = theme.raised; text = theme.text; subtext = theme.subtext; line = theme.line;
        accent = theme.accent;
    }

    /** Call before super.onCreate. */
    static void apply(Activity a) {
        colors(a);
        a.setTheme(light ? R.style.AppLight : R.style.AppDark);
        a.getTheme().applyStyle(theme.style, true);
        a.getWindow().setStatusBarColor(statusColor());
        a.getWindow().setNavigationBarColor(bg);
        a.getWindow().setBackgroundDrawable(rich() ? new Backdrop(bg, a.getResources().getDisplayMetrics().density)
                : new android.graphics.drawable.ColorDrawable(bg));
        int flags = 0;
        if (light) {
            flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        a.getWindow().getDecorView().setSystemUiVisibility(flags);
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
        if (rich() && fill != 0) {
            if (fill == surface || fill == raised) {
                d.setOrientation(GradientDrawable.Orientation.TL_BR);
                d.setColors(new int[]{shade(fill, 0.04f), shade(fill, -0.30f)});
                if (stroke == 0) d.setStroke(dp(c, 1), 0x17FFFFFF);
            } else for (int i = 0; i < 4; i++) if (fill == theme.panels[i]) {
                d.setOrientation(GradientDrawable.Orientation.TL_BR);
                d.setColors(new int[]{shade(fill, 0.04f), theme.deep[i]});
            }
        }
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

    /** A soft light of a color under a raised view, where the look calls for it. */
    static void glow(View v, int color, boolean on) {
        v.setElevation(on && rich() ? dp(v.getContext(), 9) : 0);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            v.setOutlineAmbientShadowColor(color);
            v.setOutlineSpotShadowColor(color);
        }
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

    private static final String IMAGES = " jpg jpeg png gif webp bmp heic heif avif psd ";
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
            case IMAGE: return light ? 0xFF0B7A55 : 0xFF86C4A8;
            case VIDEO: return light ? 0xFF6B3FD4 : 0xFFAFA3D6;
            case AUDIO: return light ? 0xFFB4530F : 0xFFD8A989;
            case DOC: return light ? 0xFF1457D9 : 0xFF93AED8;
            case ARCHIVE: return light ? 0xFF8A5A00 : 0xFFCFB883;
            case APK: return light ? 0xFF08707F : 0xFF80C0B9;
            default: return light ? 0xFF5A6478 : 0xFFB8C0DA;
        }
    }

    static int colorFor(File f, boolean dir) {
        if (dir) return accent;
        String e = ext(f);
        if (e.equals("txt") || e.equals("md") || e.equals("log")) return light ? 0xFF6E747E : 0xFF9298A6;
        if (e.equals("pdf")) return light ? 0xFFC02B3C : 0xFFD39098;
        if (e.startsWith("xls") || e.equals("csv") || e.equals("ods")) return kindColor(IMAGE);
        if (e.startsWith("ppt") || e.equals("odp")) return kindColor(AUDIO);
        return kindColor(kind(f));
    }
}
