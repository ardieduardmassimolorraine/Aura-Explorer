package com.atlascompany.aura;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.util.Locale;

/**
 * The app's own icons, drawn on a 48 by 48 grid so they stay sharp at any size.
 * Folders are plain, two tones of the panel's color; files are a flat tile with their type.
 */
final class FileIcon extends Drawable {
    private static final Typeface LABEL = Typeface.create("sans-serif", Typeface.BOLD);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final boolean folder;
    private final int color;
    private final String label;
    private final boolean checked;
    private final int badge;

    private FileIcon(boolean folder, int color, String label, boolean checked, int badge) {
        this.folder = folder; this.color = color; this.label = label;
        this.checked = checked; this.badge = badge;
    }

    private boolean onlyCheck, square, notepad;
    private Shader face;

    /** Just the check mark, to lay over a thumbnail. */
    static FileIcon check(int color) {
        FileIcon icon = new FileIcon(false, color, "", true, color);
        icon.onlyCheck = true;
        return icon;
    }

    static FileIcon folder(String name, int color, boolean checked, int badge) {
        return new FileIcon(true, color, "", checked, badge);
    }

    static FileIcon of(File f, boolean dir, int panelColor, boolean checked) {
        if (dir) return folder(f.getName(), panelColor, checked, panelColor);
        String e = Ui.ext(f).toUpperCase(Locale.ROOT);
        if (e.length() > 4) e = e.substring(0, 4);
        FileIcon icon = new FileIcon(false, Ui.colorFor(f, false), e, checked, panelColor);
        int kind = Ui.kind(f);
        icon.square = kind == Ui.ARCHIVE || kind == Ui.APK;
        icon.notepad = EditorActivity.isNote(f);
        return icon;
    }

    @Override public void draw(Canvas canvas) {
        float s = Math.min(getBounds().width(), getBounds().height()) / 48f;
        canvas.save();
        canvas.translate(getBounds().exactCenterX() - 24 * s, getBounds().exactCenterY() - 24 * s);
        canvas.scale(s, s);
        if (onlyCheck) { /* nothing under the mark */ }
        else if (folder) drawFolder(canvas);
        else if (notepad) drawNotepad(canvas);
        else drawFile(canvas);
        if (checked) drawCheck(canvas);
        canvas.restore();
    }

    private void fill(int c) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c);
    }

    private void outline(int c, float width) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(c);
    }

    /** A plain folder: a darker back and an almost flat front. */
    private void drawFolder(Canvas c) {
        path.reset();
        path.moveTo(2, 10);
        path.quadTo(2, 4.4f, 7.6f, 4.4f);
        path.lineTo(15.4f, 4.4f);
        path.cubicTo(18.4f, 4.4f, 19.4f, 9.6f, 22.8f, 9.6f);
        path.lineTo(40.4f, 9.6f);
        path.quadTo(46, 9.6f, 46, 15.2f);
        path.lineTo(46, 30);
        path.lineTo(2, 30);
        path.close();
        if (Ui.rich()) {
            drawGlossyFolder(c);
            return;
        }
        fill(Ui.folderBack(color));
        c.drawPath(path, paint);
        int front = Ui.folderFront(color);
        if (face == null) face = new LinearGradient(0, 15, 0, 44, Ui.shade(front, 0.08f), Ui.shade(front, -0.04f), Shader.TileMode.CLAMP);
        fill(front);
        paint.setShader(face);
        c.drawRoundRect(2, 15, 46, 44, 4.5f, 4.5f, paint);
    }

    /** The textured looks: a deep back, a front that runs from light to dark, and its own light below. */
    private void drawGlossyFolder(Canvas c) {
        int deep = Ui.deep(color);
        fill(deep);
        c.drawPath(path, paint);
        if (face == null) face = new LinearGradient(6, 15, 34, 46, Ui.shade(color, 0.16f), deep, Shader.TileMode.CLAMP);
        fill(color);
        paint.setShader(face);
        paint.setShadowLayer(3.2f, 0, 1.6f, Ui.alpha(color, 0x80));
        c.drawRoundRect(2, 14, 46, 43, 5f, 5f, paint);
        paint.clearShadowLayer();
        outline(0x59FFFFFF, 0.8f);
        c.drawLine(6.5f, 14.7f, 41.5f, 14.7f, paint);
    }

    /** A bound pad: rings across the top and ruled lines, so a note is known at a glance. */
    private void drawNotepad(Canvas c) {
        int body = androidx.core.graphics.ColorUtils.compositeColors(Ui.alpha(color, Ui.light ? 0x1C : 0x30), Ui.surface);
        fill(body);
        c.drawRoundRect(9, 7, 39, 44, 4.5f, 4.5f, paint);
        outline(Ui.alpha(color, 0x99), 1.3f);
        c.drawRoundRect(9, 7, 39, 44, 4.5f, 4.5f, paint);
        fill(color);
        path.reset();
        path.addRoundRect(9, 7, 39, 15, new float[]{4.5f, 4.5f, 4.5f, 4.5f, 0, 0, 0, 0}, Path.Direction.CW);
        c.drawPath(path, paint);
        for (int x = 15; x <= 33; x += 6) c.drawRoundRect(x - 1.3f, 3, x + 1.3f, 11, 1.3f, 1.3f, paint);
        fill(Ui.alpha(color, 0xB0));
        for (int i = 0; i < 4; i++) c.drawRoundRect(14, 20.5f + i * 5.6f, i == 3 ? 26 : 34, 22.5f + i * 5.6f, 1, 1, paint);
        if (!label.equals("MD")) return;
        fill(color);
        c.drawRoundRect(22, 33, 44, 45, 3.5f, 3.5f, paint);
        fill(Ui.light ? 0xFFFFFFFF : 0xFF0B1022);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(LABEL);
        paint.setTextSize(8.6f);
        c.drawText(label, 33, 42, paint);
    }

    /** A sheet with a turned corner, or a box for packages, with its type on a solid label. */
    private void drawFile(Canvas c) {
        int body = androidx.core.graphics.ColorUtils.compositeColors(Ui.alpha(color, Ui.light ? 0x1C : 0x30), Ui.surface);
        path.reset();
        if (square) {
            path.addRoundRect(7, 7, 41, 41, 6, 6, Path.Direction.CW);
        } else {
            path.moveTo(10, 8);
            path.quadTo(10, 4, 14, 4);
            path.lineTo(29, 4);
            path.lineTo(39, 14);
            path.lineTo(39, 40);
            path.quadTo(39, 44, 35, 44);
            path.lineTo(14, 44);
            path.quadTo(10, 44, 10, 40);
            path.close();
        }
        fill(body);
        c.drawPath(path, paint);
        outline(Ui.alpha(color, 0x99), 1.3f);
        c.drawPath(path, paint);
        if (!square) {
            path.reset();
            path.moveTo(29, 4);
            path.lineTo(29, 11);
            path.quadTo(29, 14, 32, 14);
            path.lineTo(39, 14);
            path.close();
            fill(color);
            c.drawPath(path, paint);
        }
        if (label.isEmpty()) {
            fill(color);
            c.drawRoundRect(16, 20, 33, 22.6f, 1.3f, 1.3f, paint);
            c.drawRoundRect(16, 26, 33, 28.6f, 1.3f, 1.3f, paint);
            c.drawRoundRect(16, 32, 27, 34.6f, 1.3f, 1.3f, paint);
            return;
        }
        float top = square ? 17.5f : 23, height = 13;
        fill(color);
        c.drawRoundRect(square ? 11 : 6, top, square ? 37 : 36, top + height, 3.5f, 3.5f, paint);
        fill(Ui.light ? 0xFFFFFFFF : 0xFF0B1022);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(LABEL);
        paint.setTextSize(label.length() > 3 ? 8 : 9.4f);
        c.drawText(label, square ? 24 : 21, top + 9.6f, paint);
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
