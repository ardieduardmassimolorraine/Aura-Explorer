package com.atlascompany.aura;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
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

    private boolean onlyCheck;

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
        return new FileIcon(false, Ui.colorFor(f, false), e, checked, panelColor);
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
        path.moveTo(2, 9);
        path.quadTo(2, 4, 7, 4);
        path.lineTo(16.2f, 4);
        path.lineTo(21.9f, 9.7f);
        path.lineTo(41, 9.7f);
        path.quadTo(46, 9.7f, 46, 14.7f);
        path.lineTo(46, 24);
        path.lineTo(2, 24);
        path.close();
        fill(Ui.folderBack(color));
        c.drawPath(path, paint);
        fill(Ui.folderFront(color));
        c.drawRoundRect(2, 14.6f, 46, 43.8f, 6.4f, 6.4f, paint);
    }

    private void drawFile(Canvas c) {
        fill(color);
        c.drawRoundRect(7, 3, 41, 45, 8, 8, paint);
        fill(Ui.light ? 0xFFFFFFFF : 0xFF0B1022);
        if (label.isEmpty()) {
            c.drawRoundRect(15, 18, 33, 21, 1.5f, 1.5f, paint);
            c.drawRoundRect(15, 25, 29, 28, 1.5f, 1.5f, paint);
            return;
        }
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(LABEL);
        paint.setTextSize(label.length() > 3 ? 8.8f : 10.5f);
        c.drawText(label, 24, 27.8f, paint);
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
