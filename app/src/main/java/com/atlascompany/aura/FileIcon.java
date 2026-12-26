package com.atlascompany.aura;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.util.Locale;

/**
 * The app's own full-color icons, drawn on a 48 by 48 grid so they stay sharp at any size:
 * folders in the color of their panel, with a picture of what is usually inside them,
 * and documents colored and labelled by type.
 */
final class FileIcon extends Drawable {
    private static final int NONE = 0, PICTURE = 1, FILM = 2, NOTE = 3, DOWN = 4, PAGE = 5, CAMERA = 6, ROBOT = 7, ZIPPER = 8, HOME = 9;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final boolean folder;
    private final int color, glyph;
    private final String label;
    private final boolean checked;
    private final int badge;

    private FileIcon(boolean folder, int color, int glyph, String label, boolean checked, int badge) {
        this.folder = folder; this.color = color; this.glyph = glyph; this.label = label;
        this.checked = checked; this.badge = badge;
    }

    private boolean onlyCheck;

    /** Just the check mark, to lay over a thumbnail. */
    static FileIcon check(int color) {
        FileIcon icon = new FileIcon(false, color, NONE, "", true, color);
        icon.onlyCheck = true;
        return icon;
    }

    static FileIcon folder(String name, int color, boolean checked, int badge) {
        return new FileIcon(true, color, glyphFor(name), "", checked, badge);
    }

    static FileIcon of(File f, boolean dir, int panelColor, boolean checked) {
        if (dir) return folder(f.getName(), panelColor, checked, panelColor);
        String e = Ui.ext(f).toUpperCase(Locale.ROOT);
        if (e.length() > 4) e = e.substring(0, 4);
        int glyph = NONE;
        switch (Ui.kind(f)) {
            case Ui.IMAGE: glyph = PICTURE; break;
            case Ui.VIDEO: glyph = FILM; break;
            case Ui.AUDIO: glyph = NOTE; break;
            case Ui.ARCHIVE: glyph = ZIPPER; break;
            case Ui.APK: glyph = ROBOT; break;
            default: glyph = PAGE;
        }
        return new FileIcon(false, Ui.colorFor(f, false), glyph, e, checked, panelColor);
    }

    private static int glyphFor(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "download": case "downloads": return DOWN;
            case "dcim": case "camera": return CAMERA;
            case "pictures": case "screenshots": return PICTURE;
            case "music": case "audiobooks": case "podcasts": case "recordings": case "ringtones": return NOTE;
            case "movies": case "videos": return FILM;
            case "documents": return PAGE;
            case "android": return ROBOT;
            case "0": return HOME;
            default: return NONE;
        }
    }

    @Override public void draw(Canvas canvas) {
        float s = Math.min(getBounds().width(), getBounds().height()) / 48f;
        canvas.save();
        canvas.translate(getBounds().exactCenterX() - 24 * s, getBounds().exactCenterY() - 24 * s);
        canvas.scale(s, s);
        if (onlyCheck) { /* nothing under the mark */ }
        else if (folder) drawFolder(canvas);
        else drawFile(canvas);
        if (checked) drawCheck(canvas);
        canvas.restore();
    }

    private void fill(int c) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c);
    }

    private void shaded(float x0, float y0, float x1, float y1, int from, int to) {
        fill(0xFFFFFFFF);
        paint.setShader(new LinearGradient(x0, y0, x1, y1, from, to, Shader.TileMode.CLAMP));
    }

    private void drawFolder(Canvas c) {
        // soft shadow, then the back with its tab, a sheet peeking out and the front
        fill(0x30000000);
        c.drawRoundRect(4, 14, 44, 43.5f, 6, 6, paint);
        path.reset();
        path.moveTo(3, 11);
        path.quadTo(3, 6, 8, 6);
        path.lineTo(17.5f, 6);
        path.quadTo(20, 6, 21.5f, 8);
        path.lineTo(23.5f, 10.5f);
        path.lineTo(40, 10.5f);
        path.quadTo(45, 10.5f, 45, 15.5f);
        path.lineTo(45, 36);
        path.lineTo(3, 36);
        path.close();
        fill(Ui.shade(color, -0.28f));
        c.drawPath(path, paint);
        fill(0xF2FFFFFF);
        c.drawRoundRect(7.5f, 13.5f, 40.5f, 28, 2.5f, 2.5f, paint);
        shaded(8, 17, 40, 44, Ui.shade(color, 0.28f), Ui.shade(color, -0.04f));
        c.drawRoundRect(3, 17, 45, 42, 5, 5, paint);
        fill(0x55FFFFFF);
        c.drawRoundRect(5.5f, 18.2f, 42.5f, 19.4f, 0.6f, 0.6f, paint);
        if (glyph != NONE) drawGlyph(c, glyph, 24, 30.5f, 1f, Ui.alpha(Ui.on(color), 0xE6));
    }

    private void drawFile(Canvas c) {
        fill(0x30000000);
        c.drawRoundRect(9, 6, 41, 46, 6, 6, paint);
        path.reset();
        path.moveTo(8, 9);
        path.quadTo(8, 3, 14, 3);
        path.lineTo(29, 3);
        path.lineTo(40, 14);
        path.lineTo(40, 39);
        path.quadTo(40, 45, 34, 45);
        path.lineTo(14, 45);
        path.quadTo(8, 45, 8, 39);
        path.close();
        shaded(10, 4, 38, 45, Ui.shade(color, 0.22f), Ui.shade(color, -0.12f));
        c.drawPath(path, paint);
        path.reset();
        path.moveTo(29, 3);
        path.lineTo(40, 14);
        path.lineTo(32, 14);
        path.quadTo(29, 14, 29, 11);
        path.close();
        fill(Ui.shade(color, 0.55f));
        c.drawPath(path, paint);
        if (label.isEmpty()) {
            drawGlyph(c, glyph, 24, 27, 1.35f, 0xFFFFFFFF);
            return;
        }
        drawGlyph(c, glyph, glyph == ZIPPER ? 19 : 24, 21, 1.05f, 0xFFFFFFFF);
        fill(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        paint.setTextSize(label.length() > 3 ? 9.6f : 11);
        c.drawText(label, 24, 39, paint);
    }

    /** A white mark about 14 units wide, centred on (x, y). */
    private void drawGlyph(Canvas c, int what, float x, float y, float k, int ink) {
        c.save();
        c.translate(x, y);
        c.scale(k, k);
        fill(ink);
        path.reset();
        switch (what) {
            case PICTURE:
                c.drawCircle(-3.5f, -3, 1.9f, paint);
                path.moveTo(-7, 5); path.lineTo(-2, -0.5f); path.lineTo(0.8f, 2.2f); path.lineTo(3, -1.8f); path.lineTo(7, 5); path.close();
                c.drawPath(path, paint);
                break;
            case FILM:
                path.moveTo(-4, -5.5f); path.lineTo(6, 0); path.lineTo(-4, 5.5f); path.close();
                c.drawPath(path, paint);
                break;
            case NOTE:
                c.drawCircle(-3, 3.6f, 2.8f, paint);
                c.drawRect(-1.3f, -6, 0.3f, 3.6f, paint);
                path.moveTo(0.3f, -6); path.lineTo(5.5f, -4); path.lineTo(5.5f, -1); path.lineTo(0.3f, -3); path.close();
                c.drawPath(path, paint);
                break;
            case DOWN:
                c.drawRect(-1.6f, -6, 1.6f, 0, paint);
                path.moveTo(-5.5f, -1); path.lineTo(5.5f, -1); path.lineTo(0, 4.5f); path.close();
                c.drawPath(path, paint);
                c.drawRoundRect(-6, 5.6f, 6, 7.4f, 0.9f, 0.9f, paint);
                break;
            case CAMERA:
                c.drawRoundRect(-7, -3.5f, 7, 6, 2, 2, paint);
                c.drawRoundRect(-3, -6, 3, -2, 1, 1, paint);
                fill(Ui.alpha(0xFF000000, 0x55));
                c.drawCircle(0, 1.2f, 2.8f, paint);
                break;
            case ROBOT:
                c.drawArc(new RectF(-6.5f, -4, 6.5f, 9), 180, 180, true, paint);
                c.drawRoundRect(-6.5f, 3.4f, 6.5f, 6, 1, 1, paint);
                paint.setStrokeWidth(1.2f);
                c.drawLine(-3, -2.5f, -5, -6, paint);
                c.drawLine(3, -2.5f, 5, -6, paint);
                fill(Ui.alpha(0xFF000000, 0x66));
                c.drawCircle(-2.6f, 0.2f, 0.9f, paint);
                c.drawCircle(2.6f, 0.2f, 0.9f, paint);
                break;
            case ZIPPER:
                for (int i = 0; i < 6; i++) c.drawRect(i % 2 == 0 ? 0 : 2.6f, -17 + i * 3, i % 2 == 0 ? 2.6f : 5.2f, -15 + i * 3, paint);
                c.drawRoundRect(0.4f, 1, 4.8f, 8, 1.4f, 1.4f, paint);
                break;
            case HOME:
                path.moveTo(0, -6); path.lineTo(7, 0); path.lineTo(5, 0); path.lineTo(5, 6); path.lineTo(-5, 6);
                path.lineTo(-5, 0); path.lineTo(-7, 0); path.close();
                c.drawPath(path, paint);
                break;
            case PAGE:
                c.drawRoundRect(-6, -5, 6, -3.2f, 0.9f, 0.9f, paint);
                c.drawRoundRect(-6, -1, 6, 0.8f, 0.9f, 0.9f, paint);
                c.drawRoundRect(-6, 3, 2, 4.8f, 0.9f, 0.9f, paint);
                break;
            default:
        }
        c.restore();
    }

    private void drawCheck(Canvas c) {
        fill(Ui.bg);
        c.drawCircle(38, 38, 10.5f, paint);
        fill(badge);
        c.drawCircle(38, 38, 8.8f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(Ui.on(badge));
        path.reset();
        path.moveTo(34, 38.2f);
        path.lineTo(36.8f, 41);
        path.lineTo(42, 35.4f);
        c.drawPath(path, paint);
    }

    @Override public int getIntrinsicWidth() { return 144; }
    @Override public int getIntrinsicHeight() { return 144; }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
