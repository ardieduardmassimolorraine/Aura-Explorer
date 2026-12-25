package com.atlascompany.aura;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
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
import android.view.animation.DecelerateInterpolator;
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
        final int bg, surface, raised, text, subtext, line, style;
        /** One color per panel; the first is also the accent of the whole app. */
        final int[] colors;

        Theme(String name, boolean light, int style, int bg, int surface, int raised, int text, int subtext, int line, int... colors) {
            this.name = name; this.light = light; this.style = style; this.bg = bg; this.surface = surface; this.raised = raised;
            this.text = text; this.subtext = subtext; this.line = line; this.colors = colors;
        }
    }

    static final Theme[] THEMES = {
            new Theme("Aurora", false, R.style.Aurora, 0xFF0D1024, 0xFF171B36, 0xFF222747, 0xFFF4F5FF, 0xFFA3A9CF, 0xFF2C3258,
                    0xFF4F8CFF, 0xFFB066FF, 0xFF22D3A6, 0xFFFFA63D),
            new Theme("Ruby", false, R.style.Ruby, 0xFF170A12, 0xFF26111D, 0xFF35182A, 0xFFFFF3F6, 0xFFCBA2B0, 0xFF452236,
                    0xFFFF3D63, 0xFFFF9A3D, 0xFFC45CFF, 0xFF38C8FF),
            new Theme("Emerald", false, R.style.Emerald, 0xFF071714, 0xFF0F2621, 0xFF17352E, 0xFFEFFFF9, 0xFF96BEB1, 0xFF21473D,
                    0xFF1FD6A0, 0xFF38BDF8, 0xFFB9E34A, 0xFFFFB547),
            new Theme("Sunset", false, R.style.Sunset, 0xFF1A1026, 0xFF291A3B, 0xFF38244F, 0xFFFFF6F0, 0xFFC4ADD6, 0xFF483065,
                    0xFFFF7A45, 0xFFFF4D9D, 0xFF9B7BFF, 0xFF2FD3C5),
            new Theme("Gold", false, R.style.Gold, 0xFF100E09, 0xFF1C1910, 0xFF2A2517, 0xFFFFF9EA, 0xFFBDB191, 0xFF39321F,
                    0xFFEDBB4A, 0xFFFF6B5E, 0xFF4FD1B5, 0xFF8FA8FF),
            new Theme("Black", false, R.style.Black, 0xFF000000, 0xFF101014, 0xFF1A1A21, 0xFFF4F3F7, 0xFF9D9AA8, 0xFF26252F,
                    0xFFFF1744, 0xFF00B8FF, 0xFF00D68F, 0xFFFFB300),
            new Theme("Daylight", true, R.style.Daylight, 0xFFF1F4FD, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF151A30, 0xFF626A8A, 0xFFE0E4F4,
                    0xFF2F6BF0, 0xFF9141E6, 0xFF0E9F77, 0xFFE9780C),
            new Theme("Sakura", true, R.style.Sakura, 0xFFFFF3F6, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF2B1420, 0xFF85647A, 0xFFF4DDE6,
                    0xFFE5366B, 0xFF7857F5, 0xFF0F9D8A, 0xFFE9730C),
    };

    static Theme theme = THEMES[0];
    static int bg, surface, raised, text, subtext, accent, accent2, line;
    static boolean light;

    static final String FOOTER = "Atlas Company  ·  v" + BuildConfig.VERSION_NAME;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aura", Context.MODE_PRIVATE);
    }

    static int themeIndex(Context c) { return Math.max(0, Math.min(THEMES.length - 1, prefs(c).getInt("theme", 0))); }

    static String themeKey(Context c) {
        return themeIndex(c) + ":" + prefs(c).getInt("lang", 0) + ":" + panelCount(c);
    }

    /** Call before super.onCreate. */
    static void apply(Activity a) {
        L.load(a);
        theme = THEMES[themeIndex(a)];
        light = theme.light;
        bg = theme.bg; surface = theme.surface; raised = theme.raised; text = theme.text; subtext = theme.subtext; line = theme.line;
        accent = theme.colors[0];
        accent2 = theme.colors[1];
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

    static int panelColor(int panel) { return theme.colors[panel % theme.colors.length]; }

    static int panelCount(Context c) { return 2 + Math.max(0, Math.min(2, prefs(c).getInt("panels", 0))); }

    /** 0 compact list, 1 list, 2 to 4 grids with bigger and bigger icons. */
    static int zoom(Context c) { return Math.max(0, Math.min(4, prefs(c).getInt("zoom", 1))); }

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

    /** A raised card: soft shadow on light themes, a hairline on dark ones. */
    static void card(View v, float radius) {
        v.setBackground(round(v.getContext(), surface, light ? 0 : alpha(line, 0xB0), radius));
        v.setElevation(dp(v.getContext(), light ? 3 : 0));
    }

    static void ripple(View v, boolean borderless) {
        TypedValue tv = new TypedValue();
        v.getContext().getTheme().resolveAttribute(borderless ? android.R.attr.selectableItemBackgroundBorderless
                : android.R.attr.selectableItemBackground, tv, true);
        v.setForeground(v.getContext().getDrawable(tv.resourceId));
    }

    /** Buttons sink a little while pressed and spring back. */
    static void bounce(View v) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed}, ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.91f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.91f)).setDuration(90));
        states.addState(new int[0], ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f)).setDuration(170));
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
        bounce(v);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 46), dp(c, 46)));
        return v;
    }

    /** Dock button: icon above a short label. */
    static TextView action(Context c, int icon, String name, int color, View.OnClickListener l) {
        TextView t = medium(c, name, 11, text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        Drawable d = c.getDrawable(icon).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(c, 24), dp(c, 24));
        t.setCompoundDrawables(null, d, null, null);
        t.setCompoundDrawablePadding(dp(c, 2));
        t.setPadding(0, dp(c, 10), 0, dp(c, 8));
        ripple(t, true);
        bounce(t);
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return t;
    }

    static TextView chip(Context c, String s, boolean on) {
        TextView t = medium(c, s, 12.5f, on ? on(accent) : subtext);
        t.setSingleLine();
        t.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        t.setBackground(round(c, on ? accent : surface, on ? 0 : line, 18));
        bounce(t);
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
            case IMAGE: return 0xFF17B86A;
            case VIDEO: return 0xFF8E5BFF;
            case AUDIO: return 0xFFFF8A1F;
            case DOC: return 0xFF2F86F6;
            case ARCHIVE: return 0xFFE2A400;
            case APK: return 0xFF10B39B;
            default: return 0xFF7C86A8;
        }
    }

    static int colorFor(File f, boolean dir) {
        if (dir) return accent;
        String e = ext(f);
        if (e.equals("pdf")) return 0xFFF0453A;
        if (e.startsWith("xls") || e.equals("csv") || e.equals("ods")) return 0xFF1E9E5A;
        if (e.startsWith("ppt") || e.equals("odp")) return 0xFFF2622E;
        return kindColor(kind(f));
    }
}
