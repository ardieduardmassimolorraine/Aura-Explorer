package com.atlascompany.aura;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** The person's Dropbox and Google Drive: signing in, and what is sent there. */
final class CloudAccounts {
    static final String DROPBOX = "Dropbox", DRIVE = "Google Drive";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static List<String> connected(Context c) {
        SharedPreferences p = Ui.prefs(c);
        List<String> out = new ArrayList<>();
        if (p.getString("cloud_db_token", null) != null) out.add(DROPBOX);
        if (p.getString("cloud_gd_token", null) != null) out.add(DRIVE);
        return out;
    }

    /** Not for the main thread. */
    static void send(Context c, String where, File file) throws IOException {
        SharedPreferences p = Ui.prefs(c);
        if (where.equals(DROPBOX)) Cloud.dropboxSend(p.getString("cloud_db_key", ""), p.getString("cloud_db_token", ""), file);
        else Cloud.driveSend(p.getString("cloud_gd_id", ""), p.getString("cloud_gd_secret", ""), p.getString("cloud_gd_token", ""), file);
        History.add(c, L.f("Uploaded to %s", where), file.getName(), "");
    }

    /** Sends an automatic backup, and whatever could not go earlier. Not for the main thread. */
    static synchronized void sendBackups(Context c, File made) {
        SharedPreferences p = Ui.prefs(c);
        if (!p.getBoolean("cloud_auto", false)) return;
        Set<String> waiting = new HashSet<>(p.getStringSet("cloud_waiting", new HashSet<String>()));
        if (made != null) for (String where : connected(c)) waiting.add(where + "\n" + made.getPath());
        for (String one : new ArrayList<>(waiting)) {
            String[] parts = one.split("\n", 2);
            File file = new File(parts[1]);
            if (!file.isFile() || !connected(c).contains(parts[0])) {
                waiting.remove(one);
                continue;
            }
            try {
                send(c, parts[0], file);
                waiting.remove(one);
            } catch (IOException e) {
                History.add(c, L.f("Could not upload to %s; it will be tried again", parts[0]), file.getName(), "");
            }
        }
        p.edit().putStringSet("cloud_waiting", waiting).apply();
    }

    static void dropbox(Activity a, Runnable changed) {
        SharedPreferences p = Ui.prefs(a);
        if (p.getString("cloud_db_token", null) != null) {
            disconnect(a, DROPBOX, "cloud_db_token", changed);
            return;
        }
        new Sheet(a, DROPBOX)
                .message(L.t("Once only: at dropbox.com/developers/apps create an app (Scoped access, App folder), allow files.content.write under Permissions, and copy its App key."))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Open page"), false, () -> {
                    browse(a, "https://www.dropbox.com/developers/apps");
                    dropbox(a, changed);
                })
                .button(L.t("I have the key"), true, () -> Sheet.input(a, "App key", p.getString("cloud_db_key", ""), false, key -> {
                    if (key.trim().isEmpty()) return;
                    String verifier = Cloud.verifier();
                    p.edit().putString("cloud_db_key", key.trim()).apply();
                    browse(a, Cloud.dropboxPage(key.trim(), verifier));
                    Sheet.input(a, L.t("Paste the code Dropbox shows"), "", false, code -> work(a, () -> {
                        p.edit().putString("cloud_db_token", Cloud.dropboxSignIn(key.trim(), code, verifier)).apply();
                    }, changed));
                }))
                .show();
    }

    static void drive(Activity a, Runnable changed) {
        SharedPreferences p = Ui.prefs(a);
        if (p.getString("cloud_gd_token", null) != null) {
            disconnect(a, DRIVE, "cloud_gd_token", changed);
            return;
        }
        new Sheet(a, DRIVE)
                .message(L.t("Once only: at console.cloud.google.com turn on the Drive API, and create an OAuth client of type \"TVs and Limited Input devices\". Publish the app so the sign-in does not expire weekly."))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Open page"), false, () -> {
                    browse(a, "https://console.cloud.google.com/apis/credentials");
                    drive(a, changed);
                })
                .button(L.t("I have the client"), true, () -> Sheet.input(a, "Client ID", p.getString("cloud_gd_id", ""), false,
                        id -> Sheet.input(a, "Client secret", p.getString("cloud_gd_secret", ""), false, secret -> {
                            p.edit().putString("cloud_gd_id", id.trim()).putString("cloud_gd_secret", secret.trim()).apply();
                            allow(a, id.trim(), secret.trim(), changed);
                        })))
                .show();
    }

    private static void allow(Activity a, String id, String secret, Runnable changed) {
        new Thread(() -> {
            try {
                Cloud.Code code = Cloud.googleStart(id);
                AtomicBoolean stop = new AtomicBoolean();
                MAIN.post(() -> {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    new Sheet(a, DRIVE)
                            .message(L.f("Go to %s and type this code:", code.page) + "\n\n" + code.user)
                            .button(L.t("Cancel"), false, () -> stop.set(true))
                            .button(L.t("Copy code and open"), true, () -> {
                                ((ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE))
                                        .setPrimaryClip(ClipData.newPlainText("code", code.user));
                                browse(a, code.page);
                            })
                            .show();
                });
                for (int waited = 0; waited < 600 && !stop.get(); waited += code.every) {
                    Thread.sleep(code.every * 1000L);
                    String token = Cloud.googlePoll(id, secret, code);
                    if (token == null) continue;
                    Ui.prefs(a).edit().putString("cloud_gd_token", token).apply();
                    say(a, L.f("Connected to %s", DRIVE), changed);
                    return;
                }
            } catch (IOException e) {
                say(a, e.getMessage(), changed);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }).start();
    }

    private static void disconnect(Activity a, String name, String key, Runnable changed) {
        new Sheet(a, name)
                .message(L.t("Disconnect this account? What is already there stays."))
                .button(L.t("Cancel"), false, null)
                .button(L.t("Disconnect"), true, () -> {
                    Ui.prefs(a).edit().remove(key).apply();
                    changed.run();
                })
                .show();
    }

    private interface Step { void run() throws IOException; }

    private static void work(Activity a, Step step, Runnable changed) {
        new Thread(() -> {
            try {
                step.run();
                say(a, L.t("Connected"), changed);
            } catch (IOException e) {
                say(a, e.getMessage(), changed);
            }
        }).start();
    }

    private static void say(Activity a, String text, Runnable changed) {
        MAIN.post(() -> {
            Toast.makeText(a.getApplicationContext(), text, Toast.LENGTH_LONG).show();
            if (!a.isFinishing() && !a.isDestroyed()) changed.run();
        });
    }

    private static void browse(Activity a, String page) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(page)));
        } catch (android.content.ActivityNotFoundException none) {
            Toast.makeText(a, page, Toast.LENGTH_LONG).show();
        }
    }
}
