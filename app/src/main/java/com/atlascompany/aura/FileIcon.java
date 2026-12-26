package com.atlascompany.aura;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.util.Locale;

/**
 * The app's own flat icons, drawn on a 48 by 48 grid so they stay sharp at any size:
 * folders in the theme's color, with a picture of what is usually inside them,
 * and documents colored and labelled by type.
 */
final class FileIcon extends Drawable {
    private static final int NONE = 0, PICTURE = 1, FILM = 2, NOTE = 3, DOWN = 4, PAGE = 5, CAMERA = 6, ROBOT = 7, ZIPPER = 8, HOME = 9;

    private static final Typeface LABEL = Typeface.create("sans-serif-condensed", Typeface.BOLD);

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

    private void drawFolder(Canvas c) {
        path.reset();
        path.moveTo(4, 11);
        path.quadTo(4, 8, 7, 8);
        path.lineTo(18, 8);
        path.lineTo(23, 12.5f);
        path.lineTo(41, 12.5f);
        path.quadTo(44, 12.5f, 44, 15.5f);
        path.lineTo(44, 30);
        path.lineTo(4, 30);
        path.close();
        fill(Ui.shade(color, -0.3f));
        c.drawPath(path, paint);
        fill(color);
        c.drawRoundRect(4, 16, 44, 40, 3, 3, paint);
        if (glyph != NONE) drawGlyph(c, glyph, 24, 28.5f, 0.95f, 0x70000000);
    }

    private void drawFile(Canvas c) {
        path.reset();
        path.moveTo(9, 7);
        path.quadTo(9, 4, 12, 4);
        path.lineTo(29, 4);
        path.lineTo(39, 14);
        path.lineTo(39, 41);
        path.quadTo(39, 44, 36, 44);
        path.lineTo(12, 44);
        path.quadTo(9, 44, 9, 41);
        path.close();
        fill(color);
        c.drawPath(path, paint);
        path.reset();
        path.moveTo(29, 4);
        path.lineTo(39, 14);
        path.lineTo(29, 14);
        path.close();
        fill(Ui.shade(color, 0.4f));
        c.drawPath(path, paint);
        if (label.isEmpty()) {
            drawGlyph(c, glyph, 24, 27, 1.2f, 0xF0FFFFFF);
            return;
        }
        drawGlyph(c, glyph, glyph == ZIPPER ? 19 : 24, 22, 0.95f, 0xF0FFFFFF);
        fill(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(LABEL);
        paint.setTextSize(label.length() > 3 ? 8.6f : 9.8f);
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
