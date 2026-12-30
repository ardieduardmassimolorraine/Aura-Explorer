package com.atlascompany.aura;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.atlascompany.aura.link.LinkCode;
import com.atlascompany.aura.link.PhoneBrowser;
import com.atlascompany.aura.link.PhoneSide;

/** The connection to the computer. It outlives its screen, so the phone can still be used while linked. */
final class LinkSession {
    static final int OFF = 0, CONNECTING = 1, CONNECTED = 2;

    static int state = OFF;
    static String computer = "", error = "";
    static boolean allowChanges = true;
    /** Called on the main thread whenever something above changes. */
    static Runnable watcher;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static PhoneSide side;
    private static LinkCode last;
    private static PhoneBrowser browser;

    /** A second line to the same computer, for looking at its files. Not for the main thread. */
    static PhoneBrowser browser() throws Exception {
        LinkCode code;
        PhoneSide of;
        synchronized (LinkSession.class) {
            if (state != CONNECTED || side == null) throw new java.io.IOException("The computer is not connected");
            if (browser != null && browser.connected()) return browser;
            code = last;
            of = side;
        }
        PhoneBrowser made = new PhoneBrowser(code, of.host(), Build.MODEL);
        synchronized (LinkSession.class) {
            if (side != of) {
                made.close();
                throw new java.io.IOException("The computer is not connected");
            }
            if (browser != null && browser.connected()) {
                made.close();
                return browser;
            }
            browser = made;
            return made;
        }
    }

    private static synchronized void closeBrowser() {
        if (browser != null) browser.close();
        browser = null;
    }

    static synchronized void connect(Context context, LinkCode code) {
        disconnect();
        Context app = context.getApplicationContext();
        final PhoneSide mine;
        try {
            mine = new PhoneSide(Places.home(), file ->
                    MediaScannerConnection.scanFile(app, new String[]{file.getPath()}, null, null));
        } catch (java.io.IOException e) {
            error = String.valueOf(e.getMessage());
            tell();
            return;
        }
        mine.allowChanges(allowChanges);
        side = mine;
        last = code;
        state = CONNECTING;
        computer = code.name;
        error = "";
        tell();
        new Thread(() -> {
            boolean linked = false;
            try {
                mine.connect(code, Build.MODEL);
                linked = true;
                update(mine, CONNECTED, mine.computer(), "");
                mine.serve();
                update(mine, OFF, "", "");
            } catch (Exception e) {
                update(mine, OFF, "", linked ? L.t("The computer disconnected")
                        : L.t("Could not connect. Check that both are on the same Wi-Fi and that Windows allowed it."));
            }
        }).start();
    }

    private static synchronized void update(PhoneSide from, int now, String name, String problem) {
        if (from != side) return; // an older connection finishing late
        state = now;
        computer = name;
        error = problem;
        if (now == OFF) {
            side = null;
            closeBrowser();
        }
        tell();
    }

    static synchronized void disconnect() {
        if (side != null) side.close();
        side = null;
        closeBrowser();
        state = OFF;
        computer = "";
        error = "";
        tell();
    }

    static synchronized void allow(boolean changes) {
        allowChanges = changes;
        if (side != null) side.allowChanges(changes);
    }

    private static void tell() {
        MAIN.post(() -> { if (watcher != null) watcher.run(); });
        Devices.changed();
    }
}
