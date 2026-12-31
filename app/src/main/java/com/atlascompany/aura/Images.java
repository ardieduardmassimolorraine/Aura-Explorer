package com.atlascompany.aura;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.os.Build;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Opens pictures, including PSD, and makes resized, rotated or converted copies of them. */
final class Images {
    /** The picture, upright, with neither side much over max. */
    static Bitmap decode(File f, int max) throws IOException {
        if (Ui.ext(f).equals("psd")) {
            try (InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16)) {
                Psd.Picture p = Psd.read(in, max);
                return Bitmap.createBitmap(p.pixels, p.width, p.height, Bitmap.Config.ARGB_8888);
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                if (big > max) decoder.setTargetSampleSize((int) Math.ceil(big / (double) max));
            });
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inSampleSize = Math.max(1, (int) Math.ceil(Math.max(o.outWidth, o.outHeight) / (double) max));
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null) throw new IOException(L.t("Cannot show this file"));
        return b;
    }

    /**
     * A new file beside the original, which is never touched. format is jpg, png, webp or null to
     * keep it; side is the longest side wanted or 0; turn is in degrees.
     */
    static File edit(File f, String format, int side, int turn) throws IOException {
        String ext = Ui.ext(f);
        if (format == null) format = ext.equals("png") || ext.equals("webp") ? ext : "jpg";
        Bitmap b;
        try {
            b = decode(f, side > 0 ? side * 2 - 1 : 8192);
            int big = Math.max(b.getWidth(), b.getHeight());
            if (side > 0 && big > side)
                b = Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * side / big), Math.max(1, b.getHeight() * side / big), true);
            if (turn != 0) {
                Matrix m = new Matrix();
                m.postRotate(turn);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
            if (format.equals("jpg") && b.hasAlpha()) {
                // JPG has no see-through: put white behind it.
                Bitmap flat = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(flat);
                c.drawColor(Color.WHITE);
                c.drawBitmap(b, 0, 0, null);
                b = flat;
            }
        } catch (OutOfMemoryError tooBig) {
            throw new IOException(L.t("The picture is too big for this phone"));
        }
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        File out = FileOps.unique(new File(f.getParentFile(), (dot > 0 ? name.substring(0, dot) : name) + "." + format));
        Bitmap.CompressFormat how = format.equals("png") ? Bitmap.CompressFormat.PNG
                : format.equals("webp") ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.JPEG;
        boolean done = false;
        try (OutputStream stream = new FileOutputStream(out)) {
            if (!b.compress(how, 92, stream)) throw new IOException(L.t("Could not save the file"));
            done = true;
        } finally {
            if (!done) out.delete();
        }
        out.setLastModified(f.lastModified());
        return out;
    }
}
