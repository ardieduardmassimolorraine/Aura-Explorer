package com.atlascompany.aura;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Icon tiles with real thumbnails for images, videos, music covers and APKs. */
final class Thumbs {
    /** Newest request first, so what is on screen now never waits behind what already scrolled away. */
    private static final ExecutorService POOL = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new LinkedBlockingDeque<Runnable>() {
                @Override public boolean offer(Runnable r) { return offerFirst(r); }
            },
            r -> new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                r.run();
            }));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 10)) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    static void bind(ImageView v, File file, boolean dir, long modified, boolean selected) {
        bind(v, file, dir, modified, selected, Ui.accent);
    }

    /** A thumbnail for pictures, videos, covers and apps; otherwise the app's own icon. */
    static void bind(ImageView v, File file, boolean dir, long modified, boolean selected, int panelColor) {
        Context c = v.getContext();
        final String key = file.getPath() + ':' + modified;
        v.setTag(key);
        v.setPadding(0, 0, 0, 0);
        v.setColorFilter(null);
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            // A selected picture stays visible and only gains the check mark.
            picture(v, cached);
            v.setForeground(selected ? FileIcon.check(panelColor) : null);
            return;
        }
        v.setForeground(null);
        v.setClipToOutline(false);
        v.setBackground(null);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageDrawable(FileIcon.of(file, dir, panelColor, selected));
        int kind = Ui.kind(file);
        boolean has = kind == Ui.IMAGE || kind == Ui.VIDEO || kind == Ui.APK || (kind == Ui.AUDIO && Build.VERSION.SDK_INT >= 29);
        if (selected || dir || !has || !Ui.prefs(c).getBoolean("thumbs", true)) return;
        POOL.execute(() -> {
            if (!key.equals(v.getTag())) return;
            Bitmap b;
            try {
                b = create(c.getApplicationContext(), file, kind);
            } catch (Exception | OutOfMemoryError e) {
                return;
            }
            if (b == null) return;
            CACHE.put(key, b);
            MAIN.post(() -> { if (key.equals(v.getTag())) picture(v, b); });
        });
    }

    /** The picture already made for a file, if there is one. */
    static Bitmap cached(File file) { return CACHE.get(file.getPath() + ':' + file.lastModified()); }

    private static void picture(ImageView v, Bitmap b) {
        // The background gives the rounded outline the picture is clipped to.
        v.setBackground(Ui.round(v.getContext(), 0x00000000, 0, 10));
        v.setClipToOutline(true);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(b);
    }

    private static Bitmap create(Context c, File f, int kind) throws Exception {
        if (kind == Ui.APK) {
            PackageInfo info = c.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
            if (info == null) return null;
            info.applicationInfo.sourceDir = f.getPath();
            info.applicationInfo.publicSourceDir = f.getPath();
            Drawable d = info.applicationInfo.loadIcon(c.getPackageManager());
            Bitmap b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 144, 144);
            d.draw(new Canvas(b));
            return b;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            Size size = new Size(320, 320);
            if (kind == Ui.IMAGE) return ThumbnailUtils.createImageThumbnail(f, size, null);
            if (kind == Ui.VIDEO) return ThumbnailUtils.createVideoThumbnail(f, size, null);
            return ThumbnailUtils.createAudioThumbnail(f, size, null);
        }
        if (kind == Ui.VIDEO)
            return ThumbnailUtils.createVideoThumbnail(f.getPath(), android.provider.MediaStore.Images.Thumbnails.MINI_KIND);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        o.inSampleSize = 1;
        while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 160) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }
}
