package com.atlascompany.aura;

import android.content.Context;
import android.database.Cursor;
import android.provider.MediaStore;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Lists files by category. Android's media index answers at once but can lag behind the disk,
 * so screens show it first and then what a scan of the disk finds.
 */
final class Index {
    static final int DOWNLOADS = 100, RECENT = 101;

    static final class Entry {
        final File file; final long size, modified;
        Entry(File f, long size, long modified) { file = f; this.size = size; this.modified = modified; }
    }

    private static volatile List<Entry> last;

    /** The latest scan if there is one, otherwise the media index. */
    static List<Entry> quick(Context c) {
        return last != null ? last : indexed(c);
    }

    /** Reads the storage itself, so files appear as soon as they exist. Null if interrupted. */
    static List<Entry> scan(Context c) {
        List<Entry> out = new ArrayList<>();
        walk(Places.home(), out);
        for (File volume : Places.volumes(c)) walk(volume, out);
        if (Thread.currentThread().isInterrupted()) return null;
        last = out;
        return out;
    }

    private static void walk(File dir, List<Entry> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (Thread.currentThread().isInterrupted()) return;
            if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath())) continue;
            if (f.isDirectory()) walk(f, out);
            else if (f.length() > 0) out.add(new Entry(f, f.length(), f.lastModified()));
        }
    }

    private static List<Entry> indexed(Context c) {
        List<Entry> out = new ArrayList<>();
        String[] columns = {MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED};
        try (Cursor cursor = c.getContentResolver().query(MediaStore.Files.getContentUri("external"), columns, null, null, null)) {
            if (cursor == null) return out;
            while (cursor.moveToNext()) {
                String path = cursor.getString(0);
                long size = cursor.getLong(1);
                if (path == null || path.contains("/.") || size <= 0) continue;
                out.add(new Entry(new File(path), size, cursor.getLong(2) * 1000));
            }
        } catch (Exception ignored) { }
        return out;
    }

    static List<Entry> of(List<Entry> all, int category) {
        List<Entry> out = new ArrayList<>();
        String downloads = new File(Places.home(), "Download").getPath() + "/";
        long week = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        for (Entry e : all) {
            boolean match;
            if (category == DOWNLOADS) match = e.file.getPath().startsWith(downloads);
            else if (category == RECENT) match = e.modified >= week;
            else match = Ui.kind(e.file) == category;
            // The index also lists folders; keep real files only.
            if (match && e.file.isFile()) out.add(e);
        }
        return out;
    }
}
