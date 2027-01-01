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
    /**
     * Pictures and videos are made in separate lines, so a slow video never holds back the photos.
     * In each, the newest request goes first: what is on screen never waits behind what scrolled away.
     */
    private static final ExecutorService PICTURES = pool(Math.max(3, Math.min(6, Runtime.getRuntime().availableProcessors() - 1)));
    private static final ExecutorService VIDEOS = pool(2);

    private static ExecutorService pool(int threads) {
        return new ThreadPoolExecutor(threads, threads, 0, TimeUnit.SECONDS,
                new LinkedBlockingDeque<Runnable>() {
                    @Override public boolean offer(Runnable r) { return offerFirst(r); }
                },
                r -> new Thread(() -> {
                    // Just below the screen's own work; the "background" level made previews crawl.
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE);
                    r.run();
                }));
    }

    /** How much room saved previews may take before the oldest are thrown away. */
    private static final long SAVED_LIMIT = 200L * 1024 * 1024;
    private static boolean trimmed;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 6)) {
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
            if (dir) whole(v, cached);
            else picture(v, cached);
            v.setForeground(selected ? FileIcon.check(panelColor) : null);
            return;
        }
        v.setForeground(null);
        v.setClipToOutline(false);
        v.setBackground(null);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageDrawable(FileIcon.of(file, dir, panelColor, selected));
        if (dir) {
            if (!Remote.is(file)) ownIcon(v, file, key, selected, panelColor);
            return;
        }
        int kind = Ui.kind(file);
        boolean has = kind == Ui.IMAGE || kind == Ui.VIDEO || kind == Ui.APK || (kind == Ui.AUDIO && Build.VERSION.SDK_INT >= 29);
        if (selected || !has || Remote.is(file) || !Ui.prefs(c).getBoolean("thumbs", true)) return;
        (kind == Ui.VIDEO ? VIDEOS : PICTURES).execute(() -> {
            if (!key.equals(v.getTag())) return;
            Bitmap b;
            try {
                b = savedOrMade(c.getApplicationContext(), file, kind, key);
            } catch (Exception | OutOfMemoryError e) {
                return;
            }
            if (b == null) return;
            CACHE.put(key, b);
            MAIN.post(() -> { if (key.equals(v.getTag())) picture(v, b); });
        });
    }

    /** A folder that carries its own icon shows it in place of the plain one. */
    private static void ownIcon(ImageView v, File folder, String key, boolean selected, int panelColor) {
        PICTURES.execute(() -> {
            if (!key.equals(v.getTag())) return;
            File icon = FolderIcons.of(folder);
            if (icon == null) {
                int color = FolderIcons.color(folder);
                if (color != 0) MAIN.post(() -> {
                    if (key.equals(v.getTag())) v.setImageDrawable(FileIcon.folder("", color, selected, panelColor));
                });
                return;
            }
            Bitmap b;
            try {
                b = FolderIcons.load(icon);
            } catch (RuntimeException | OutOfMemoryError e) {
                return;
            }
            if (b == null) return;
            CACHE.put(key, b);
            MAIN.post(() -> {
                if (!key.equals(v.getTag())) return;
                whole(v, b);
                v.setForeground(selected ? FileIcon.check(panelColor) : null);
            });
        });
    }

    private static void whole(ImageView v, Bitmap b) {
        v.setBackground(null);
        v.setClipToOutline(false);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageBitmap(b);
    }

    /** A preview is made once and kept on disk, so the folder opens at once the next time. */
    private static Bitmap savedOrMade(Context c, File file, int kind, String key) throws Exception {
        File folder = new File(c.getCacheDir(), "previews");
        // What comes out of the Vault leaves no preview behind.
        if (file.getPath().startsWith(c.getCacheDir().getPath() + "/vault/")) return create(c, file, kind);
        trim(folder);
        File saved = preview(c, file, key);
        if (saved.exists()) {
            Bitmap b = BitmapFactory.decodeFile(saved.getPath());
            if (b != null) return b;
        }
        Bitmap b = create(c, file, kind);
        if (b == null) return null;
        folder.mkdirs();
        File part = new File(folder, saved.getName() + ".part" + Thread.currentThread().getId());
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
            b.compress(Bitmap.CompressFormat.WEBP, 82, out);
        } catch (java.io.IOException full) {
            part.delete();
            return b;
        }
        if (!part.renameTo(saved)) part.delete();
        return b;
    }

    private static File preview(Context c, File file, String key) throws java.security.NoSuchAlgorithmException {
        byte[] hash = java.security.MessageDigest.getInstance("MD5")
                .digest((key + ':' + file.length()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new File(new File(c.getCacheDir(), "previews"), new java.math.BigInteger(1, hash).toString(16));
    }

    /** Removes the preview kept of a file, before the file itself is locked away. */
    static void forget(Context c, File file) {
        String key = file.getPath() + ':' + file.lastModified();
        CACHE.remove(key);
        try {
            preview(c, file, key).delete();
        } catch (java.security.NoSuchAlgorithmException none) {
            // Without it nothing was saved either.
        }
    }

    /** Once per run. */
    private static synchronized void trim(File folder) {
        if (trimmed) return;
        trimmed = true;
        File[] all = folder.listFiles();
        if (all == null) return;
        long total = 0;
        for (File f : all) total += f.length();
        if (total <= SAVED_LIMIT) return;
        java.util.Arrays.sort(all, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
        for (File f : all) {
            if (total <= SAVED_LIMIT / 2) break;
            total -= f.length();
            f.delete();
        }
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

    /** The same picture, for the preview box. */
    static Bitmap big(Context c, File f, int kind) throws Exception { return create(c, f, kind); }

    private static Bitmap create(Context c, File f, int kind) throws Exception {
        if (kind == Ui.IMAGE && Ui.ext(f).equals("psd")) return Images.decode(f, 320);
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
            Size size = new Size(256, 256);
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
