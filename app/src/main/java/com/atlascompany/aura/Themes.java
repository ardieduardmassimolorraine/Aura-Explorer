package com.atlascompany.aura;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The theme picker, with a small picture of each look, and a soft fade from one to the next. */
final class Themes {
    /** What the screen looked like just before changing, to fade away over the new look. */
    private static Bitmap before;

    static void pick(Activity a) {
        Sheet sheet = new Sheet(a, L.t("Theme"));
        LinearLayout line = null;
        LinearLayout box = Ui.column(a);
        box.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), Ui.dp(a, 4));
        for (int i = 0; i < Ui.THEMES.length; i++) {
            if (i % 4 == 0) {
                line = Ui.row(a);
                box.addView(line);
            }
            final int index = i;
            View card = card(a, i);
            card.setOnClickListener(v -> {
                sheet.dialog.dismiss();
                apply(a, index);
            });
            line.addView(card, new LinearLayout.LayoutParams(0, -2, 1));
        }
        for (int i = Ui.THEMES.length; i % 4 != 0; i++) line.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        sheet.view(box);
        sheet.show();
    }

    /** A picture of one theme with its name. */
    static View card(Activity a, int i) {
        boolean on = i == Ui.themeIndex(a);
        LinearLayout card = Ui.column(a);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(a, 5), Ui.dp(a, 5), Ui.dp(a, 5), Ui.dp(a, 5));
        card.setContentDescription(Ui.THEMES[i].name);
        ImageView picture = new ImageView(a);
        picture.setImageDrawable(new Preview(Ui.THEMES[i], null));
        int ring = Ui.dp(a, 3);
        picture.setPadding(ring, ring, ring, ring);
        picture.setBackground(Ui.round(a, 0, on ? Ui.accent : Ui.line, 14));
        card.addView(picture, new LinearLayout.LayoutParams(Ui.dp(a, 76), Ui.dp(a, 104)));
        TextView name = Ui.label(a, L.t(Ui.THEMES[i].name), 11.5f, on ? Ui.accent : Ui.text);
        name.setSingleLine();
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Ui.dp(a, 4), 0, 0);
        card.addView(name);
        Ui.ripple(card, false);
        return card;
    }

    static void apply(Activity a, int index) {
        Ui.prefs(a).edit().putInt("look", index).apply();
        if (a instanceof MainActivity) ((MainActivity) a).rebuild(true);
        else if (a instanceof SettingsActivity) ((SettingsActivity) a).rebuild();
        else {
            fadeFrom(a);
            a.recreate();
        }
    }

    /** Call just before making the views again, to change the look without a blink. */
    static void fadeFrom(Activity a) {
        before = null;
        View screen = a.getWindow().getDecorView();
        if (!Ui.animations(a) || screen.getWidth() <= 0 || screen.getHeight() <= 0) return;
        try {
            Bitmap picture = Bitmap.createBitmap(screen.getWidth(), screen.getHeight(), Bitmap.Config.ARGB_8888);
            screen.draw(new Canvas(picture));
            before = picture;
        } catch (RuntimeException | OutOfMemoryError cannot) {
            // Some pictures cannot be copied; then the change is simply immediate.
        }
    }

    /** Call after setContentView. */
    static void fadeIn(Activity a) {
        Bitmap picture = before;
        before = null;
        if (picture == null) return;
        ViewGroup screen = (ViewGroup) a.getWindow().getDecorView();
        ImageView cover = new ImageView(a);
        cover.setImageBitmap(picture);
        cover.setScaleType(ImageView.ScaleType.MATRIX);
        screen.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        cover.animate().alpha(0f).setStartDelay(80).setDuration(340).withEndAction(() -> screen.removeView(cover));
    }

    /** A tiny Aura Explorer painted in a theme's colors; "Automatic" is half one and half the other. */
    private static final class Preview extends Drawable {
        private final Ui.Theme first, second;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Preview(Ui.Theme first, Ui.Theme second) {
            this.first = first;
            this.second = second;
        }

        @Override public void draw(Canvas c) {
            c.save();
            c.translate(getBounds().left, getBounds().top);
            float w = getBounds().width(), h = getBounds().height();
            paint(c, first, w, h);
            if (second != null) {
                android.graphics.Path half = new android.graphics.Path();
                half.moveTo(w, 0);
                half.lineTo(w, h);
                half.lineTo(0, h);
                half.close();
                c.clipPath(half);
                paint(c, second, w, h);
            }
            c.restore();
        }

        private void paint(Canvas c, Ui.Theme t, float w, float h) {
            float u = w / 70f;
            round(c, t.bg, 0, 0, w, h, 11 * u);
            round(c, t.text, 7 * u, 8 * u, 38 * u, 11.5f * u, 2 * u);
            round(c, t.surface, 5 * u, 17 * u, 34 * u, 28 * u, 4 * u);
            round(c, t.surface, 36 * u, 17 * u, 65 * u, 28 * u, 4 * u);
            round(c, t.accent, 9 * u, 21 * u, 24 * u, 23.5f * u, u);
            round(c, t.panels[1], 40 * u, 21 * u, 55 * u, 23.5f * u, u);
            for (int row = 0; row < 3; row++) for (int col = 0; col < 3; col++) {
                float x = (6 + col * 20.5f) * u, y = (33 + row * 19) * u;
                round(c, t.surface, x, y, x + 17 * u, y + 16 * u, 3.5f * u);
                round(c, t.accent, x + 3.5f * u, y + 3.5f * u, x + 9 * u, y + 7 * u, u);
                round(c, t.accent, x + 3.5f * u, y + 5.5f * u, x + 13.5f * u, y + 12 * u, 1.5f * u);
            }
            round(c, t.raised, 7 * u, h - 11 * u, w - 7 * u, h - 3 * u, 4 * u);
            round(c, t.accent, w / 2 - 3.5f * u, h - 10 * u, w / 2 + 3.5f * u, h - 4 * u, 2 * u);
        }

        private void round(Canvas c, int color, float l, float t, float r, float b, float radius) {
            paint.setColor(color);
            box.set(l, t, r, b);
            c.drawRoundRect(box, radius, radius, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
