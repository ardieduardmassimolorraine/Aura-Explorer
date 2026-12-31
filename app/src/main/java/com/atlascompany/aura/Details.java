package com.atlascompany.aura;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Everything worth knowing about a file, a folder or a group of them. */
final class Details {
    private final Activity a;
    private final LinearLayout rows;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean closed = new AtomicBoolean();

    private Details(Activity a) {
        this.a = a;
        rows = Ui.column(a);
        rows.setPadding(0, 0, 0, Ui.dp(a, 6));
    }

    static void show(Activity a, File file) { show(a, java.util.Collections.singletonList(file)); }

    static void show(Activity a, List<File> files) {
        if (files.isEmpty()) return;
        Details d = new Details(a);
        boolean one = files.size() == 1;
        File first = files.get(0);
        Sheet s = new Sheet(a, one ? first.getName() : L.f("%d selected", files.size()));
        boolean far = Remote.is(first);
        if (one && !first.isDirectory() && !far) {
            int kind = Ui.kind(first);
            if (kind == Ui.IMAGE || kind == Ui.VIDEO || kind == Ui.APK || Ui.ext(first).equals("pdf") || Ui.isText(first)) {
                d.preview(s, first, kind);
            }
        }
        s.view(d.rows);
        if (one && !far) {
            TextView copy = s.addButton(L.t("Copy path"), false);
            copy.setOnClickListener(v -> d.copy(first.getAbsolutePath()));
            if (first.isFile()) {
                TextView sum = s.addButton(L.t("Checksum"), false);
                sum.setOnClickListener(v -> {
                    sum.setEnabled(false);
                    sum.setAlpha(0.5f);
                    d.checksum(first);
                });
            }
        }
        s.button(L.t("Close"), true, null);
        s.onClose(() -> d.closed.set(true));
        s.show();
        d.read(files);
    }

    /** A look at the file without opening it: the picture, the first page or the first lines. */
    private void preview(Sheet s, File f, int kind) {
        boolean text = Ui.isText(f) && kind != Ui.IMAGE;
        View shown;
        if (text) {
            TextView lines = Ui.label(a, "", 11, Ui.text);
            lines.setTypeface(android.graphics.Typeface.MONOSPACE);
            lines.setMaxLines(10);
            lines.setBackground(Ui.round(a, Ui.raised, 0, 10));
            lines.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8));
            shown = lines;
        } else {
            ImageView picture = new ImageView(a);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setContentDescription("Preview");
            shown = picture;
        }
        s.view(shown);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, text ? -2 : Ui.dp(a, 190));
        lp.setMargins(Ui.dp(a, 24), 0, Ui.dp(a, 24), Ui.dp(a, 8));
        shown.setLayoutParams(lp);
        int max = Ui.dp(a, 360);
        new Thread(() -> {
            try {
                if (text) {
                    String all = Contents.read(f);
                    if (all != null) post(() -> ((TextView) shown).setText(all.substring(0, Math.min(1500, all.length()))));
                    return;
                }
                android.graphics.Bitmap b;
                if (kind == Ui.IMAGE) b = Images.decode(f, max);
                else if (Ui.ext(f).equals("pdf")) b = firstPage(f, max);
                else b = Thumbs.big(a.getApplicationContext(), f, kind);
                if (b != null) post(() -> ((ImageView) shown).setImageBitmap(b));
            } catch (Exception | OutOfMemoryError unreadable) {
                post(() -> shown.setVisibility(View.GONE));
            }
        }).start();
    }

    private static android.graphics.Bitmap firstPage(File f, int max) throws Exception {
        try (android.os.ParcelFileDescriptor fd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
             android.graphics.pdf.PdfRenderer pdf = new android.graphics.pdf.PdfRenderer(fd);
             android.graphics.pdf.PdfRenderer.Page page = pdf.openPage(0)) {
            float scale = max / (float) Math.max(page.getWidth(), page.getHeight());
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Math.max(1, (int) (page.getWidth() * scale)),
                    Math.max(1, (int) (page.getHeight() * scale)), android.graphics.Bitmap.Config.ARGB_8888);
            b.eraseColor(0xFFFFFFFF);
            page.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return b;
        }
    }

    private void copy(String text) {
        ((ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("aura", text));
        Toast.makeText(a, L.t("Copied"), Toast.LENGTH_SHORT).show();
    }

    private void section(String name) {
        TextView t = Ui.medium(a, L.t(name), 12, Ui.accent);
        t.setPadding(Ui.dp(a, 24), Ui.dp(a, 12), Ui.dp(a, 24), Ui.dp(a, 2));
        rows.addView(t);
    }

    /** A named value; touching it copies it. Returns the value so it can be updated. */
    private TextView row(String name, String value) {
        LinearLayout line = Ui.row(a);
        line.setGravity(Gravity.TOP);
        line.setPadding(Ui.dp(a, 24), Ui.dp(a, 5), Ui.dp(a, 24), Ui.dp(a, 5));
        TextView label = Ui.label(a, L.t(name), 13, Ui.subtext);
        line.addView(label, new LinearLayout.LayoutParams(Ui.dp(a, 112), -2));
        TextView v = Ui.label(a, value, 13.5f, Ui.text);
        v.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.ripple(line, false);
        line.setOnClickListener(x -> copy(v.getText().toString()));
        rows.addView(line);
        return v;
    }

    private interface Fill { void run(); }

    private void post(Fill f) {
        main.post(() -> { if (!closed.get()) f.run(); });
    }

    private void maybe(String name, String value) {
        if (value != null && !value.trim().isEmpty()) post(() -> row(name, value.trim()));
    }

    private void heading(String name) { post(() -> section(name)); }

    private static String where(File f) {
        if (Remote.is(f)) {
            Remote r = Remote.of(f);
            return Devices.name(r.device) + (r.rel.isEmpty() ? "" : "/" + r.rel);
        }
        String p = f.getPath();
        return p.replace(Places.home().getPath(), L.t("Internal"));
    }

    private static String exact(long bytes) {
        return bytes < 1024 ? bytes + " B" : Ui.size(bytes) + "  (" + String.format(Locale.getDefault(), "%,d", bytes) + " B)";
    }

    private void read(List<File> files) {
        File first = files.get(0);
        boolean one = files.size() == 1;
        section("General");
        if (one) {
            String ext = Ui.ext(first);
            row("Type", first.isDirectory() ? L.t("Folder") : ext.isEmpty() ? L.t("File") : ext.toUpperCase(Locale.ROOT));
            row("Location", first.getParent() == null ? "/" : where(first.getParentFile()));
        }
        if (Remote.is(first)) {
            if (one && !first.isDirectory()) row("Size", exact(first.length()));
            if (one) row("Modified", Ui.date(a, first.lastModified()));
            return;
        }
        boolean counting = !one || first.isDirectory();
        TextView size = row("Size", counting ? L.t("Calculating") : exact(first.length()));
        TextView inside = counting ? row("Contains", "…") : null;
        if (one) {
            row("Modified", Ui.date(a, first.lastModified()));
            try {
                long made = Files.readAttributes(first.toPath(), BasicFileAttributes.class).creationTime().toMillis();
                if (made > 0 && Math.abs(made - first.lastModified()) > 1000) row("Created", Ui.date(a, made));
            } catch (Exception ignored) { }
        }
        new Thread(() -> {
            if (counting) measure(files, size, inside);
            if (one && first.isFile()) deeper(first);
        }).start();
    }

    private void measure(List<File> files, TextView size, TextView inside) {
        long[] total = new long[3]; // bytes, files, folders
        long[] shown = {System.currentTimeMillis()};
        for (File f : files) walk(f, total, shown, size, inside);
        if (files.size() == 1) total[2]--; // the folder itself is not "inside" it
        post(() -> {
            size.setText(exact(total[0]));
            inside.setText(L.f("%d files · %d folders", total[1], total[2]));
        });
    }

    private void walk(File f, long[] total, long[] shown, TextView size, TextView inside) {
        if (closed.get()) return;
        if (f.isDirectory()) {
            total[2]++;
            if (Files.isSymbolicLink(f.toPath())) return;
            File[] children = f.listFiles();
            if (children != null) for (File c : children) walk(c, total, shown, size, inside);
        } else {
            total[0] += f.length();
            total[1]++;
            if (System.currentTimeMillis() - shown[0] > 250) {
                shown[0] = System.currentTimeMillis();
                long bytes = total[0], count = total[1], folders = total[2];
                post(() -> {
                    size.setText(Ui.size(bytes) + "…");
                    inside.setText(L.f("%d files · %d folders", count, folders));
                });
            }
        }
    }

    /** What the contents say about themselves. Anything unreadable is simply left out. */
    private void deeper(File f) {
        try {
            int kind = Ui.kind(f);
            String ext = Ui.ext(f);
            if (kind == Ui.IMAGE) image(f);
            else if (kind == Ui.VIDEO || kind == Ui.AUDIO) media(f, kind);
            else if (ext.equals("pdf")) pdf(f);
            else if (kind == Ui.APK) apk(f);
            else if (Archives.browsable(f)) archive(f);
            else if (Ui.isText(f) && f.length() <= 4 * 1024 * 1024) text(f);
        } catch (Exception | OutOfMemoryError ignored) { }
    }

    private void image(File f) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        heading("Image");
        if (o.outWidth > 0) {
            maybe("Resolution", o.outWidth + " × " + o.outHeight);
            maybe("Megapixels", String.format(Locale.getDefault(), "%.1f MP", o.outWidth * (double) o.outHeight / 1_000_000));
        }
        maybe("Format", o.outMimeType);
        ExifInterface x = new ExifInterface(f.getPath());
        String taken = x.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
        maybe("Taken", taken != null ? taken : x.getAttribute(ExifInterface.TAG_DATETIME));
        String make = x.getAttribute(ExifInterface.TAG_MAKE), model = x.getAttribute(ExifInterface.TAG_MODEL);
        maybe("Camera", ((make == null ? "" : make + " ") + (model == null ? "" : model)).trim());
        String aperture = x.getAttribute(ExifInterface.TAG_F_NUMBER);
        if (aperture != null) maybe("Aperture", "f/" + aperture);
        double exposure = x.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0);
        if (exposure > 0) maybe("Exposure", exposure < 1 ? "1/" + Math.round(1 / exposure) + " s" : exposure + " s");
        maybe("ISO", x.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS));
        double focal = x.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0);
        if (focal > 0) maybe("Focal length", String.format(Locale.getDefault(), "%.1f mm", focal));
        float[] place = new float[2];
        if (x.getLatLong(place)) maybe("GPS", String.format(Locale.US, "%.6f, %.6f", place[0], place[1]));
    }

    private void media(File f, int kind) throws Exception {
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            m.setDataSource(f.getPath());
            heading(kind == Ui.VIDEO ? "Video" : "Audio");
            long length = number(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000;
            if (length > 0) maybe("Duration", length >= 3600
                    ? String.format(Locale.US, "%d:%02d:%02d", length / 3600, length / 60 % 60, length % 60)
                    : String.format(Locale.US, "%d:%02d", length / 60, length % 60));
            if (kind == Ui.VIDEO) {
                long w = number(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                long h = number(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                long turn = number(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                if (w > 0) maybe("Resolution", turn == 90 || turn == 270 ? h + " × " + w : w + " × " + h);
            } else {
                maybe("Title", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
                maybe("Artist", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
                maybe("Album", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
                maybe("Genre", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE));
                maybe("Year", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR));
            }
            long rate = number(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE));
            if (rate > 0) maybe("Bitrate", rate >= 1_000_000
                    ? String.format(Locale.getDefault(), "%.1f Mbps", rate / 1_000_000.0) : rate / 1000 + " kbps");
        } finally {
            try { m.release(); } catch (Exception ignored) { }
        }
        MediaExtractor x = new MediaExtractor();
        try {
            x.setDataSource(f.getPath());
            for (int i = 0; i < x.getTrackCount(); i++) {
                MediaFormat t = x.getTrackFormat(i);
                String mime = t.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                String codec = mime.substring(mime.indexOf('/') + 1).toUpperCase(Locale.ROOT);
                if (mime.startsWith("video/")) {
                    maybe("Video codec", codec);
                    int fps = integer(t, MediaFormat.KEY_FRAME_RATE);
                    if (fps > 0) maybe("Frame rate", fps + " fps");
                } else if (mime.startsWith("audio/")) {
                    maybe("Audio codec", codec);
                    int hz = integer(t, MediaFormat.KEY_SAMPLE_RATE), channels = integer(t, MediaFormat.KEY_CHANNEL_COUNT);
                    if (hz > 0) maybe("Sample rate", hz + " Hz" + (channels > 0 ? "  ·  " + L.f("%d channels", channels) : ""));
                }
            }
        } finally {
            x.release();
        }
    }

    private static long number(String s) {
        try { return s == null ? 0 : Long.parseLong(s.trim()); }
        catch (NumberFormatException e) { return 0; }
    }

    private static int integer(MediaFormat t, String key) {
        try { return t.containsKey(key) ? t.getInteger(key) : 0; }
        catch (ClassCastException e) { return Math.round(t.getFloat(key)); }
    }

    private void pdf(File f) throws Exception {
        try (ParcelFileDescriptor d = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(d)) {
            heading("Document");
            maybe("Pages", String.valueOf(r.getPageCount()));
        }
    }

    private void apk(File f) {
        PackageManager pm = a.getPackageManager();
        PackageInfo p = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_PERMISSIONS);
        if (p == null) return;
        p.applicationInfo.sourceDir = f.getPath();
        p.applicationInfo.publicSourceDir = f.getPath();
        heading("App");
        maybe("Name", String.valueOf(pm.getApplicationLabel(p.applicationInfo)));
        maybe("Package", p.packageName);
        maybe("Version", p.versionName);
        maybe("Needs Android", "API " + p.applicationInfo.minSdkVersion);
        if (p.requestedPermissions != null) maybe("Permissions", String.valueOf(p.requestedPermissions.length));
    }

    private void archive(File f) {
        heading("Archive");
        try {
            List<Archives.Item> items = Archives.list(f, "");
            long bytes = 0;
            int count = 0;
            boolean locked = false;
            for (Archives.Item i : items) {
                if (i.folder) continue;
                bytes += i.size;
                count++;
                locked |= i.locked;
            }
            maybe("Contains", L.f("%d files", count));
            maybe("Unpacked size", exact(bytes));
            maybe("Protected", L.t(locked ? "Yes" : "No"));
        } catch (Archives.Locked e) {
            maybe("Protected", L.t("Yes"));
        } catch (Exception e) {
            maybe("Contains", L.t("Cannot open this file"));
        }
    }

    private void text(File f) throws Exception {
        String s = new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        heading("Text");
        int lines = s.isEmpty() ? 0 : 1, words = 0;
        boolean inside = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n') lines++;
            boolean blank = Character.isWhitespace(c);
            if (!blank && !inside) words++;
            inside = !blank;
        }
        maybe("Lines", String.valueOf(lines));
        maybe("Words", String.valueOf(words));
        maybe("Characters", String.valueOf(s.length()));
    }

    private void checksum(File f) {
        section("Checksum");
        TextView md5 = row("MD5", L.t("Calculating"));
        TextView sha = row("SHA-256", L.t("Calculating"));
        new Thread(() -> {
            String one, two;
            try (InputStream in = new FileInputStream(f)) {
                MessageDigest m = MessageDigest.getInstance("MD5"), s = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[256 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    if (closed.get()) return;
                    m.update(buffer, 0, n);
                    s.update(buffer, 0, n);
                }
                one = String.format("%032x", new BigInteger(1, m.digest()));
                two = String.format("%064x", new BigInteger(1, s.digest()));
            } catch (Exception e) {
                one = two = L.t("Cannot open this file");
            }
            String md = one, sh = two;
            post(() -> {
                md5.setText(md);
                sha.setText(sh);
                sha.setMaxLines(4);
            });
        }).start();
    }
}
