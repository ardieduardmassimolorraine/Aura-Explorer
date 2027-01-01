package com.atlascompany.aura;

import android.app.Activity;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Creating, opening and using the Vault. It locks by itself when the app leaves the screen. */
public class VaultActivity extends Activity {
    private static final int SHORTEST = 6;

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout box;
    /** Files waiting to be locked away, chosen in the explorer. */
    private ArrayList<String> incoming;
    /** A text file opened from the Vault, to notice edits. */
    private File copy;
    private Vault.Entry copyOf;
    private long copyStamp, copyLength;
    private boolean busy;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        // No screenshots or recent-apps picture of what is in here. The tests turn this off.
        if (!Ui.prefs(this).getBoolean("vault_shots", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        incoming = getIntent().getStringArrayListExtra("add");
        LinearLayout page = Ui.column(this);
        Ui.page(page);
        LinearLayout bar = Ui.header(this, L.t("VAULT"));
        ImageView lock = Ui.iconButton(this, R.drawable.ic_lock, "Lock", v -> {
            Vault.lock();
            wipe(this);
            show();
        });
        bar.addView(lock);
        bar.addView(Ui.iconButton(this, R.drawable.ic_more, "Vault options", v -> options()));
        page.addView(bar);
        ScrollView scroll = new ScrollView(this);
        box = Ui.column(this);
        scroll.addView(box);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        setContentView(page);
    }

    @Override protected void onResume() {
        super.onResume();
        if (copy != null && copy.isFile() && Vault.open() && (copy.lastModified() != copyStamp || copy.length() != copyLength)) {
            File edited = copy;
            Vault.Entry old = copyOf;
            copy = null;
            new Sheet(this, old.name)
                    .message(L.t("Save your changes into the Vault?"))
                    .button(L.t("Discard"), false, () -> wipe(this))
                    .button(L.t("Save"), true, () -> work(L.t("Save"), (key, cancel) -> {
                        Vault.add(key, edited, cancel, n -> { });
                        Vault.remove(key, old);
                        wipe(this);
                    }))
                    .show();
        } else {
            copy = null;
            wipe(this);
        }
        show();
    }

    private static File room(Activity a) { return new File(a.getCacheDir(), "vault"); }

    /** Readable copies exist only while one is being looked at. */
    static void wipe(android.content.Context c) {
        try {
            FileOps.delete(new File(c.getCacheDir(), "vault"), new AtomicBoolean(), n -> { });
        } catch (java.io.IOException busy) {
            // Tried again the next time.
        }
    }

    private void show() {
        box.removeAllViews();
        if (!Vault.exists()) setUp();
        else if (!Vault.open()) locked();
        else {
            if (incoming != null) {
                lockAway();
                return;
            }
            contents();
        }
    }

    private TextView text(String s, float size, int color) {
        TextView t = Ui.label(this, s, size, color);
        int side = Ui.dp(this, 20);
        t.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 8));
        box.addView(t);
        return t;
    }

    private EditText password(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.subtext);
        e.setBackground(Ui.round(this, Ui.raised, Ui.line, 8));
        e.setPadding(Ui.dp(this, 16), Ui.dp(this, 13), Ui.dp(this, 16), Ui.dp(this, 13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 6));
        box.addView(e, lp);
        return e;
    }

    private void button(String name, boolean primary, Runnable action) {
        TextView t = Ui.medium(this, name, 14, primary ? Ui.on(Ui.accent) : Ui.text);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        t.setBackground(Ui.round(this, primary ? Ui.accent : Ui.raised, primary ? 0 : Ui.line, 8));
        Ui.ripple(t, false);
        t.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 6));
        box.addView(t, lp);
    }

    private void setUp() {
        text(L.t("Files put in the Vault are encrypted on this phone. Choose a password of 6 or more characters."), 14, Ui.text);
        text(L.t("If you forget it, nobody can open the files. There is no recovery."), 13, 0xFFD4605C);
        EditText one = password(L.t("Password")), two = password(L.t("Repeat password"));
        button(L.t("Create Vault"), true, () -> {
            String p = one.getText().toString();
            if (p.length() < SHORTEST) toast("Use 6 or more characters");
            else if (!p.equals(two.getText().toString())) toast("The two passwords differ");
            else work(L.t("Create Vault"), (key, cancel) -> Vault.create(p.toCharArray()));
        });
    }

    private void locked() {
        text(L.t("The Vault is locked."), 15, Ui.text);
        EditText password = password(L.t("Password"));
        button(L.t("Unlock"), true, () -> {
            char[] p = password.getText().toString().toCharArray();
            work(L.t("Unlocking"), (key, cancel) -> {
                if (!Vault.unlock(p)) throw new java.io.IOException("Wrong password");
            });
        });
        if (VaultPrint.on(this) && VaultPrint.available(this)) {
            button(L.t("Use fingerprint"), false, () -> VaultPrint.unlock(this, this::show));
            VaultPrint.unlock(this, this::show);
        }
    }

    private void contents() {
        List<Vault.Entry> all;
        try {
            all = Vault.list();
        } catch (Exception e) {
            text(L.t("The Vault could not be read."), 14, 0xFFD4605C);
            return;
        }
        if (all.isEmpty()) {
            text(L.t("Empty. In the explorer, select files, then More → Move to Vault."), 14, Ui.subtext);
            return;
        }
        for (Vault.Entry e : all) {
            LinearLayout row = Ui.row(this);
            row.setPadding(Ui.dp(this, 20), Ui.dp(this, 9), Ui.dp(this, 20), Ui.dp(this, 9));
            ImageView icon = new ImageView(this);
            Thumbs.bind(icon, new File(room(this), e.name), false, e.modified, false);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
            LinearLayout words = Ui.column(this);
            words.setPadding(Ui.dp(this, 12), 0, 0, 0);
            TextView name = Ui.label(this, e.name, 14.5f, Ui.text);
            name.setSingleLine();
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            words.addView(name);
            words.addView(Ui.label(this, Ui.size(e.size) + "  ·  " + Ui.date(this, e.added), 12, Ui.subtext));
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            Ui.ripple(row, false);
            row.setOnClickListener(v -> view(e));
            row.setOnLongClickListener(v -> {
                entry(e);
                return true;
            });
            box.addView(row);
        }
        text(L.t("Tap to open · hold to restore or delete"), 12, Ui.subtext);
    }

    private void entry(Vault.Entry e) {
        new Sheet(this, e.name)
                .item(R.drawable.ic_file, L.t("Open"), () -> view(e))
                .item(R.drawable.ic_move, L.t("Restore to its folder"), () -> work(L.t("Restoring"), (key, cancel) -> {
                    File back = Vault.export(key, e, new File(e.from), cancel, n -> { });
                    Vault.remove(key, e);
                    MediaScannerConnection.scanFile(this, new String[]{back.getPath()}, null, null);
                }))
                .item(R.drawable.ic_delete, L.t("Delete forever"), () -> new Sheet(this, e.name)
                        .message(L.t("It is removed from the Vault and cannot be recovered."))
                        .button(L.t("Cancel"), false, null)
                        .button(L.t("Delete"), true, () -> work(L.t("Delete"), (key, cancel) -> Vault.remove(key, e)))
                        .show())
                .show();
    }

    /** A readable copy is made in the app's private space and removed on the way back. */
    private void view(Vault.Entry e) {
        File[] made = new File[1];
        work(L.t("Opening"), (key, cancel) -> {
            wipe(this);
            made[0] = Vault.export(key, e, room(this), cancel, n -> { });
        }, () -> {
            File f = made[0];
            if (Ui.isText(f) && f.length() <= EditorActivity.LIMIT) {
                copy = f;
                copyOf = e;
                copyStamp = f.lastModified();
                copyLength = f.length();
            }
            if (!Opener.viewInside(this, f)) toast("Restore this file to open it with another app");
        });
    }

    /** Encrypts the chosen files, folders included, and removes each original once it is safe. */
    private void lockAway() {
        ArrayList<String> paths = incoming;
        incoming = null;
        int[] count = new int[1];
        work(L.t("Moving to the Vault"), (key, cancel) -> {
            for (String p : paths) take(key, new File(p), cancel, count);
        }, () -> {
            // Only how many: writing their names down would give away what was hidden.
            History.add(this, L.f("Moved into the Vault: %d", count[0]), "", "");
            say(L.f("Moved into the Vault: %d", count[0]));
        });
    }

    private void take(byte[] key, File f, AtomicBoolean cancel, int[] count) throws Exception {
        if (java.nio.file.Files.isSymbolicLink(f.toPath())) return;
        if (f.isDirectory()) {
            File[] inside = f.listFiles();
            if (inside == null) throw new java.io.IOException("Cannot read " + f.getName());
            for (File x : inside) take(key, x, cancel, count);
            f.delete();
            return;
        }
        long length = f.length(), modified = f.lastModified();
        Vault.add(key, f, cancel, n -> { });
        // Another app may still be writing it: then the original stays where it is.
        if (f.length() != length || f.lastModified() != modified)
            throw new java.io.IOException("The file changed while it was being locked away: " + f.getName());
        Thumbs.forget(this, f);
        if (!f.delete()) throw new java.io.IOException("Copied, but could not remove " + f.getName());
        MediaScannerConnection.scanFile(this, new String[]{f.getPath()}, null, null);
        count[0]++;
    }

    private void options() {
        Sheet s = new Sheet(this, L.t("Vault"));
        if (!Vault.open()) {
            s.message(L.t("Unlock the Vault to change its options.")).button(L.t("OK"), true, null).show();
            return;
        }
        s.item(R.drawable.ic_edit, L.t("Change password"), () ->
                Sheet.input(this, L.t("Current password"), "", true, old ->
                        Sheet.input(this, L.t("New password"), "", true, next -> {
                            if (next.length() < SHORTEST) toast("Use 6 or more characters");
                            else work(L.t("Change password"), (key, cancel) -> {
                                if (!Vault.changePassword(old.toCharArray(), next.toCharArray()))
                                    throw new java.io.IOException("Wrong password");
                            }, () -> toast("Password changed"));
                        })));
        if (VaultPrint.available(this)) {
            if (VaultPrint.on(this)) s.item(R.drawable.ic_close, L.t("Turn fingerprint off"), () -> VaultPrint.off(this));
            else s.item(R.drawable.ic_check, L.t("Unlock with fingerprint"), () -> {
                try {
                    VaultPrint.turnOn(this, Vault.key(), () -> toast("Fingerprint is on"));
                } catch (java.io.IOException locked) {
                    show();
                }
            });
        }
        s.show();
    }

    private interface Work { void run(byte[] key, AtomicBoolean cancel) throws Exception; }

    private void work(String title, Work work) { work(title, work, null); }

    /** Encryption takes a moment, so it runs aside while a box says what is happening. */
    private void work(String title, Work work, Runnable then) {
        if (busy) return;
        busy = true;
        byte[] key;
        try {
            key = Vault.open() ? Vault.key() : null;
        } catch (java.io.IOException locked) {
            key = null;
        }
        byte[] held = key;
        AtomicBoolean cancel = new AtomicBoolean();
        Sheet sheet = new Sheet(this, title);
        sheet.dialog.setCancelable(false);
        sheet.view(new ProgressBar(this));
        sheet.addButton(L.t("Cancel"), false).setOnClickListener(v -> cancel.set(true));
        sheet.show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String error = null;
            try {
                work.run(held, cancel);
            } catch (Throwable e) {
                android.util.Log.w("AuraVault", title, e);
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            String message = error;
            main.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                sheet.dialog.dismiss();
                show();
                if (message != null) new Sheet(this, L.t("Not completed")).message(L.t(message)).button(L.t("OK"), true, null).show();
                else if (then != null && !cancel.get()) then.run();
            });
        }).start();
    }

    private void toast(String s) { say(L.t(s)); }

    private void say(String words) { android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_LONG).show(); }
}
