package com.atlascompany.aura;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Small UTF-8 text editor. */
public class EditorActivity extends Activity {
    static final long LIMIT = 512 * 1024;
    private File file;
    private EditText editor;
    private boolean changed;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        file = new File(getIntent().getStringExtra("path"));
        String content;
        try {
            if (file.length() > LIMIT) throw new IOException("too large");
            // Strict decoding: a non-UTF-8 file must not be silently rewritten.
            content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(file.toPath()))).toString();
        } catch (CharacterCodingException e) {
            fail("This is not a UTF-8 text file");
            return;
        } catch (IOException e) {
            fail("Cannot open this file here (limit 512 KB)");
            return;
        }

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, R.drawable.ic_close, "Close", v -> onBackPressed()));
        TextView name = Ui.label(this, file.getName(), 16, Ui.text);
        name.setSingleLine();
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Ui.iconButton(this, R.drawable.ic_check, "Save", v -> save()));
        root.addView(bar);
        root.addView(Ui.divider(this));

        editor = new EditText(this);
        editor.setText(content);
        editor.setTextColor(Ui.text);
        editor.setTextSize(13);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP);
        editor.setBackgroundColor(Ui.bg);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int p = Ui.dp(this, 14);
        editor.setPadding(p, p, p, p);
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { changed = true; }
            public void afterTextChanged(Editable e) { }
        });
        root.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);
    }

    private void fail(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        finish();
    }

    private boolean save() {
        File part = new File(file.getParentFile(), ".aura-edit-" + System.nanoTime());
        try {
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(editor.getText().toString().getBytes(StandardCharsets.UTF_8));
            }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            changed = false;
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
            return true;
        } catch (IOException e) {
            part.delete();
            Toast.makeText(this, "Could not save", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Override public void onBackPressed() {
        if (!changed) { finish(); return; }
        new AlertDialog.Builder(this).setTitle("Save changes?")
                .setPositiveButton("Save", (d, w) -> { if (save()) finish(); })
                .setNegativeButton("Discard", (d, w) -> finish())
                .setNeutralButton("Cancel", null).show();
    }
}
