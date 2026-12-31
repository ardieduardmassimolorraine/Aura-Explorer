package com.atlascompany.aura;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** "Share to Aura" from any app: text goes to the other device, files are kept in the Drop Zone. */
public class ShareActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        Ui.colors(this);
        super.onCreate(state);
        Intent i = getIntent();
        CharSequence selected = Intent.ACTION_PROCESS_TEXT.equals(i.getAction())
                ? i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) : null;
        ArrayList<Uri> files = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri one = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (one != null) files.add(one);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> many = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) files.addAll(many);
        }
        if (selected == null) selected = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (!files.isEmpty()) keep(files);
        else if (selected != null) text(selected.toString());
        else finish();
    }

    private void text(String text) {
        LinkSession.resume(this);
        HostSession.resume(this);
        Sheet s = new Sheet(this, L.t("Clipboard"));
        s.message(text.length() > 200 ? text.substring(0, 200) + "…" : text);
        for (String id : Devices.available())
            s.item(R.drawable.ic_computer, L.f("Send to %s", Devices.name(id)), () -> Clips.send(this, id, text));
        s.item(R.drawable.ic_copy, L.t("Keep in the clipboard list"), () -> Clips.add(this, L.t("This phone"), text));
        s.onClose(this::finish).show();
    }

    private void keep(List<Uri> from) {
        Toast.makeText(this, L.t("Saving to the Drop Zone"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File folder = new File(Places.home(), "Download/" + DropZone.FOLDER);
            List<File> saved = new ArrayList<>();
            boolean failed = !folder.isDirectory() && !folder.mkdirs();
            for (Uri uri : from) {
                if (failed) break;
                File target = FileOps.unique(new File(folder, name(uri)));
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] room = new byte[1 << 17];
                    int n;
                    while ((n = in.read(room)) > 0) out.write(room, 0, n);
                    saved.add(target);
                } catch (Exception e) {
                    target.delete();
                    failed = true;
                }
            }
            boolean bad = failed;
            runOnUiThread(() -> {
                DropZone.add(this, saved);
                Toast.makeText(this, bad ? L.t("Not everything could be saved. Allow file access in Aura first.")
                        : L.f("%d saved to the Drop Zone", saved.size()), Toast.LENGTH_LONG).show();
                finish();
            });
        }).start();
    }

    /** The name the other app gives, stripped of anything that would lead out of the folder. */
    private String name(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (RuntimeException none) {
            // Not every app answers.
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name != null) name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\\\:*?\"<>|\\x00-\\x1f]", "_");
        while (name != null && name.startsWith(".")) name = name.substring(1);
        return name == null || name.isEmpty() ? "shared file" : name;
    }
}
