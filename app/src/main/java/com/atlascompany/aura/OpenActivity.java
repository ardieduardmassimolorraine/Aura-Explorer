package com.atlascompany.aura;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** "Open with Aura" from other apps: finds or copies the file, then shows it with the built-in screens. */
public class OpenActivity extends Activity {

    @Override protected void onCreate(Bundle state) {
        L.load(this);
        super.onCreate(state);
        Uri uri = getIntent() == null ? null : getIntent().getData();
        if (uri == null) { finish(); return; }
        setContentView(new ProgressBar(this));
        String type = getIntent().getType();
        new Thread(() -> {
            File file = null;
            boolean copied = false;
            try {
                file = local(uri);
                if (file == null) {
                    file = copy(uri, type);
                    copied = true;
                }
            } catch (Exception ignored) { }
            File found = file;
            boolean fromCopy = copied;
            runOnUiThread(() -> show(found, fromCopy));
        }).start();
    }

    private void show(File file, boolean copied) {
        if (isDestroyed()) return;
        if (file == null) {
            Toast.makeText(this, L.t("Cannot open this file"), Toast.LENGTH_LONG).show();
        } else if (Ui.kind(file) == Ui.ARCHIVE) {
            // Archives continue in the main screen, where extraction and passwords are handled.
            Opener.goTo(this, "extract", file);
        } else if (Ui.kind(file) == Ui.IMAGE || Ui.kind(file) == Ui.VIDEO || Ui.kind(file) == Ui.AUDIO
                || Ui.ext(file).equals("pdf") || (Ui.isText(file) && file.length() <= EditorActivity.LIMIT)) {
            Opener.open(this, file);
        } else if (!copied) {
            Opener.goTo(this, "reveal", file);
        } else {
            Toast.makeText(this, L.t("Cannot open this file"), Toast.LENGTH_LONG).show();
        }
        finish();
    }

    /** The real file behind the link, when the sending app exposes one that can be read. */
    private File local(Uri uri) {
        String path = null;
        if ("file".equals(uri.getScheme())) path = uri.getPath();
        else try (Cursor c = getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (c != null && c.moveToFirst()) path = c.getString(0);
        } catch (Exception ignored) { }
        if (path == null) return null;
        File f = new File(path);
        return f.isFile() && f.canRead() ? f : null;
    }

    /**
     * Copies a shared stream to a place the viewers can read. Archives are saved in Download, so that
     * what gets extracted from them lands somewhere the person can find.
     */
    private File copy(Uri uri, String type) throws IOException {
        String name = null;
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = "file";
        name = new File(name).getName().replace('\0', '_');
        if (name.equals(".") || name.equals("..") || name.isEmpty()) name = "file";
        if (name.indexOf('.') < 0 && type != null) {
            String ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
            if (ext != null) name += "." + ext;
        }
        boolean archive = Ui.kind(new File(name)) == Ui.ARCHIVE;
        File folder = archive ? new File(Environment.getExternalStorageDirectory(), "Download")
                : new File(getCacheDir(), "incoming/" + System.currentTimeMillis());
        if (!archive) prune(new File(getCacheDir(), "incoming"));
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("No folder");
        File out = FileOps.unique(new File(folder, name));
        boolean done = false;
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new IOException("No data");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            done = true;
        } finally {
            if (!done) out.delete();
        }
        return out;
    }

    /** Keeps the temporary copies from piling up. */
    private void prune(File incoming) {
        File[] old = incoming.listFiles();
        if (old == null) return;
        long day = System.currentTimeMillis() - 24L * 3600 * 1000;
        for (File dir : old) {
            if (dir.lastModified() > day) continue;
            File[] inside = dir.listFiles();
            if (inside != null) for (File f : inside) f.delete();
            dir.delete();
        }
    }
}
