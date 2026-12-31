package com.atlascompany.aura;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Decides which screen or app opens a file, and shares files. */
final class Opener {

    static void open(Activity a, File f) {
        boolean own = Ui.prefs(a).getBoolean("builtin", true);
        int kind = Ui.kind(f);
        Class<?> screen = null;
        if (kind == Ui.ARCHIVE) {
            goTo(a, "extract", f);
            return;
        }
        if (own) {
            if (kind == Ui.IMAGE) screen = ViewerActivity.class;
            else if (kind == Ui.VIDEO) screen = VideoActivity.class;
            else if (kind == Ui.AUDIO) screen = AudioActivity.class;
            else if (Ui.ext(f).equals("pdf")) screen = PdfActivity.class;
            else if (Ui.isText(f) && f.length() <= EditorActivity.LIMIT) screen = EditorActivity.class;
        }
        if (screen == null) external(a, f);
        else start(a, new Intent(a, screen).putExtra("path", f.getPath()));
    }

    /** Shows a file in one of Aura's own viewers, never another app; false when there is none for it. */
    static boolean viewInside(Activity a, File f) {
        int kind = Ui.kind(f);
        Class<?> screen = kind == Ui.IMAGE ? ViewerActivity.class : kind == Ui.VIDEO ? VideoActivity.class
                : kind == Ui.AUDIO ? AudioActivity.class : Ui.ext(f).equals("pdf") ? PdfActivity.class
                : Ui.isText(f) && f.length() <= EditorActivity.LIMIT ? EditorActivity.class : null;
        if (screen == null) return false;
        start(a, new Intent(a, screen).putExtra("path", f.getPath()));
        return true;
    }

    private static void start(Activity a, Intent i) {
        a.startActivity(i);
        if (Ui.animations(a)) a.overridePendingTransition(R.anim.enter, R.anim.stay);
    }

    static void screen(Activity a, Intent i) { start(a, i); }

    /** Returns to the two panels with a request such as "goto", "reveal" or "extract". */
    static void goTo(Activity a, String what, File f) {
        a.startActivity(new Intent(a, MainActivity.class).putExtra(what, f.getPath())
                .putExtra("panel", a.getIntent().getIntExtra("panel", -1))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    static Uri uri(Activity a, File f) {
        return FileProvider.getUriForFile(a, a.getPackageName() + ".files", f);
    }

    static void external(Activity a, File f) {
        String mime = Ui.ext(f).equals("apk") ? "application/vnd.android.package-archive"
                : MimeTypeMap.getSingleton().getMimeTypeFromExtension(Ui.ext(f));
        try {
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), mime == null ? "*/*" : mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Aura is left out of its own "Open with" list, or it would hand the file back to itself.
            a.startActivity(Intent.createChooser(i, L.t("Open with…"))
                    .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[]{new ComponentName(a, OpenActivity.class)}));
        } catch (Exception e) {
            Toast.makeText(a, L.t("No app can open this file"), Toast.LENGTH_SHORT).show();
        }
    }

    static void share(Activity a, List<File> files) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : files) if (f.isFile()) uris.add(uri(a, f));
        if (uris.isEmpty()) {
            Toast.makeText(a, L.t("Folders cannot be shared. Compress them first."), Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(i, L.t("Share")));
    }

    /** Files of the same kind in the same folder, sorted by name, for viewers and players. */
    static List<File> siblings(File f) {
        List<File> out = new ArrayList<>();
        File[] all = f.getParentFile() == null ? null : f.getParentFile().listFiles();
        if (all != null) for (File x : all)
            if (x.isFile() && Ui.kind(x) == Ui.kind(f) && (!x.getName().startsWith(".") || x.equals(f))) out.add(x);
        out.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        if (!out.contains(f)) out.add(0, f);
        return out;
    }
}
