package com.atlascompany.aura;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Toast;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Remembers why the app closed by itself, so the reason can be read and sent instead of guessed. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        guardVault();
        FileTags.start(this);
        FileOps.moves = FileTags::moved;
        com.atlascompany.aura.link.FileServer.clipboard = (from, text) -> Clips.receive(this, from, text);
        Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter text = new StringWriter();
                text.write(about() + "\n");
                error.printStackTrace(new PrintWriter(text));
                Files.write(report(this).toPath(), text.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Throwable ignored) { }
            if (system != null) system.uncaughtException(thread, error);
        });
    }

    /** The Vault locks as soon as nothing of the app is on screen. */
    private void guardVault() {
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            private int shown;

            @Override public void onActivityStarted(Activity a) { shown++; }

            @Override public void onActivityStopped(Activity a) {
                if (--shown == 0 && !a.isChangingConfigurations()) Vault.lock();
            }

            /** Screens showing a copy from the Vault allow no screenshots either. */
            @Override public void onActivityCreated(Activity a, Bundle state) {
                String path = a.getIntent() == null ? null : a.getIntent().getStringExtra("path");
                if (path != null && path.startsWith(getCacheDir().getPath() + "/vault/") && !Ui.prefs(a).getBoolean("vault_shots", false))
                    a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }

            @Override public void onActivityResumed(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle out) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }

    private static String about() {
        return "Aura Explorer " + BuildConfig.VERSION_NAME + ", Android API " + Build.VERSION.SDK_INT
                + ", " + Build.MANUFACTURER + " " + Build.MODEL;
    }

    private static File report(Context c) { return new File(c.getFilesDir(), "last-crash.txt"); }

    /** Shown once on the next start after the app crashed or stopped answering. */
    static void tellIfItCrashed(Activity a) {
        String text = null;
        try {
            File file = report(a);
            if (file.exists()) {
                text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                file.delete();
            } else if (Build.VERSION.SDK_INT >= 30) text = frozen(a);
        } catch (Exception ignored) { }
        if (text == null) return;
        String found = text.length() > 6000 ? text.substring(0, 6000) : text;
        new Sheet(a, L.t("Aura closed unexpectedly"))
                .message(L.t("Copy the report and paste it in the chat so it can be fixed. It holds no files of yours."))
                .button(L.t("Close"), false, null)
                .button(L.t("Copy report"), true, () -> {
                    ((ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE))
                            .setPrimaryClip(ClipData.newPlainText("Aura report", found));
                    Toast.makeText(a, L.t("Copied"), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /** A freeze that Android ended, or a crash in native code; neither reaches the handler above. */
    private static String frozen(Context c) throws Exception {
        List<ApplicationExitInfo> exits = ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE))
                .getHistoricalProcessExitReasons(null, 0, 1);
        if (exits.isEmpty()) return null;
        ApplicationExitInfo exit = exits.get(0);
        long seen = Ui.prefs(c).getLong("seen_exit", 0);
        if (exit.getTimestamp() <= seen) return null;
        Ui.prefs(c).edit().putLong("seen_exit", exit.getTimestamp()).apply();
        int why = exit.getReason();
        if (why != ApplicationExitInfo.REASON_ANR && why != ApplicationExitInfo.REASON_CRASH_NATIVE) return null;
        return about() + "\n" + (why == ApplicationExitInfo.REASON_ANR ? "Stopped answering: " : "Native crash: ")
                + exit.getDescription();
    }
}
