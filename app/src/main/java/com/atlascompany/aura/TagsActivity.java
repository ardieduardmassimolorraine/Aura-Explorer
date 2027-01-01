package com.atlascompany.aura;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Objects;

/** Title, artist, album and cover for one song or for many at once. */
public class TagsActivity extends Activity {
    private static final int PICK = 51;
    private final ArrayList<File> files = new ArrayList<>();
    private final AudioTags.Tags start = new AudioTags.Tags();
    private byte[] cover;
    private int coverSide;
    private ImageView picture;
    private EditText title, artist, album;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        ArrayList<String> paths = getIntent().getStringArrayListExtra("paths");
        if (paths != null) for (String p : paths) files.add(new File(p));
        if (files.isEmpty()) { finish(); return; }
        readStart();

        LinearLayout page = Ui.column(this);
        Ui.page(page);
        page.addView(Ui.header(this, L.t("MUSIC TAGS")));
        LinearLayout box = Ui.column(this);
        int side = Ui.dp(this, 20);
        box.setPadding(side, 0, side, side);
        TextView which = Ui.label(this, files.size() == 1 ? files.get(0).getName()
                : L.f("%d songs. Empty fields stay as they are.", files.size()), 13, Ui.subtext);
        box.addView(which);

        picture = new ImageView(this);
        picture.setBackground(Ui.round(this, Ui.raised, Ui.line, 14));
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setClipToOutline(true);
        picture.setContentDescription(L.t("Cover"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 170), Ui.dp(this, 170));
        lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, Ui.dp(this, 14), 0, Ui.dp(this, 8));
        box.addView(picture, lp);
        show(start.cover);
        box.addView(button(L.t("Choose cover"), false, () -> {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(pick, PICK);
            } catch (android.content.ActivityNotFoundException none) {
                toast("Could not open the picture");
            }
        }));

        if (files.size() == 1) title = field(box, "Title", start.title);
        artist = field(box, "Artist", start.artist);
        album = field(box, "Album", start.album);
        box.addView(button(L.t("Save tags"), true, this::save));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        setContentView(page);
    }

    /** What the songs already share is shown; what differs is left empty. */
    private void readStart() {
        boolean first = true;
        for (File f : files.subList(0, Math.min(files.size(), 40))) {
            AudioTags.Tags t;
            try {
                t = AudioTags.read(f);
            } catch (IOException | RuntimeException unreadable) {
                t = new AudioTags.Tags();
            }
            if (first) {
                start.title = t.title;
                start.artist = t.artist;
                start.album = t.album;
                start.cover = t.cover;
                first = false;
            } else {
                if (!Objects.equals(start.artist, t.artist)) start.artist = null;
                if (!Objects.equals(start.album, t.album)) start.album = null;
                if (!java.util.Arrays.equals(start.cover, t.cover)) start.cover = null;
            }
        }
    }

    private EditText field(LinearLayout box, String name, String value) {
        TextView label = Ui.medium(this, L.t(name), 12.5f, Ui.accent);
        label.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
        box.addView(label);
        EditText e = new EditText(this);
        e.setText(value == null ? "" : value);
        e.setHint(L.t(name));
        e.setSingleLine();
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.alpha(Ui.subtext, 0x80));
        e.setTextSize(15);
        e.setBackground(Ui.round(this, Ui.raised, Ui.line, 8));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private TextView button(String s, boolean primary, Runnable action) {
        TextView t = Ui.medium(this, s, 14, primary ? Ui.on(Ui.accent) : Ui.text);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        t.setBackground(Ui.round(this, primary ? Ui.accent : Ui.raised, primary ? 0 : Ui.line, 10));
        Ui.ripple(t, false);
        t.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 16), 0, 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void show(byte[] data) {
        Bitmap b = null;
        if (data != null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 800) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        }
        if (b != null) picture.setImageBitmap(b);
        else picture.setImageResource(R.drawable.ic_audio);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                BitmapFactory.decodeStream(in, null, o);
            }
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 1000) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap b;
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                b = BitmapFactory.decodeStream(in, null, o);
            }
            if (b == null) throw new IOException("not a picture");
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 92, jpeg);
            cover = jpeg.toByteArray();
            coverSide = b.getWidth() << 16 | b.getHeight() & 0xFFFF;
            show(cover);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            toast("Could not open the picture");
        }
    }

    /** Only what was really changed is written. */
    private static String changed(EditText field, String before) {
        if (field == null) return null;
        String now = field.getText().toString().trim();
        return now.isEmpty() || now.equals(before) ? null : now;
    }

    private void save() {
        AudioTags.Tags change = new AudioTags.Tags();
        change.title = changed(title, start.title);
        change.artist = changed(artist, start.artist);
        change.album = changed(album, start.album);
        change.cover = cover;
        change.coverWidth = coverSide >>> 16;
        change.coverHeight = coverSide & 0xFFFF;
        if (change.title == null && change.artist == null && change.album == null && change.cover == null) {
            finish();
            return;
        }
        ArrayList<File> all = new ArrayList<>(files);
        android.content.Context app = getApplicationContext();
        Tasks.add(this, L.f("Tags: %d songs", all.size()), Places.name(all.get(0).getParentFile()), (cancel, p) -> {
            long total = 0;
            for (File f : all) total += f.length();
            p.total(total);
            String failed = null;
            int bad = 0;
            for (File f : all) {
                FileOps.check(cancel);
                p.on(f.getName());
                long size = f.length();
                try {
                    AudioTags.write(f, change);
                    MediaScannerConnection.scanFile(app, new String[]{f.getPath()}, null, null);
                } catch (IOException e) {
                    // The others are still done; this one is left exactly as it was.
                    bad++;
                    failed = f.getName() + ": " + L.t(String.valueOf(e.getMessage()));
                }
                p.add(size);
            }
            if (bad > 0) throw new IOException(L.f("Not changed: %d", bad) + "  ·  " + failed);
        });
        toast("Saving the tags");
        finish();
    }

    private void toast(String s) { Toast.makeText(this, L.t(s), Toast.LENGTH_SHORT).show(); }
}
