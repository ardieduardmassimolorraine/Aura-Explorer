package com.atlascompany.aura;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.atlascompany.aura.link.Beacon;
import com.atlascompany.aura.link.LinkCode;
import com.atlascompany.aura.link.PhoneBrowser;
import com.atlascompany.aura.link.PhoneSide;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * The connection to the computer, or to a phone showing its code. It outlives its screen and, once
 * paired, comes back by itself after a lost network until "Disconnect" is chosen.
 */
final class LinkSession {
    static final int OFF = 0, CONNECTING = 1, CONNECTED = 2, WAITING = 3;

    static volatile int state = OFF;
    static volatile String computer = "", error = "";
    static boolean allowChanges = true;
    /** Called on the main thread whenever something above changes. */
    static Runnable watcher;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object PAUSE = new Object();
    private static Context app;
    private static PhoneSide side;
    private static LinkCode last;
    private static PhoneBrowser browser;
    /** Raised to make an older keeper thread give up. */
    private static volatile int generation;
    /** Why the last attempt failed, for the Connect screen. */
    static volatile String trouble = "";

    /** A second line to the same computer, for looking at its files. Not for the main thread. */
    static PhoneBrowser browser() throws Exception {
        synchronized (LinkSession.class) {
            if (state == CONNECTED && browser != null && browser.connected()) return browser;
        }
        PhoneBrowser made = another();
        synchronized (LinkSession.class) {
            if (state != CONNECTED) {
                made.close();
                throw new IOException("The computer is not connected");
            }
            if (browser != null && browser.connected()) {
                made.close();
                return browser;
            }
            browser = made;
            return made;
        }
    }

    /** A line of its own, so that something long such as a film does not hold up the panels. */
    static PhoneBrowser another() throws Exception {
        LinkCode code;
        PhoneSide of;
        synchronized (LinkSession.class) {
            if (state != CONNECTED || side == null) throw new IOException("The computer is not connected");
            code = last;
            of = side;
        }
        return new PhoneBrowser(code, of.host(), Build.MODEL);
    }

    private static synchronized void closeBrowser() {
        if (browser != null) browser.close();
        browser = null;
    }

    /** True from the moment a device is chosen until "Disconnect", connected right now or not. */
    static boolean wanted() { return state != OFF; }

    /** The device paired last, to be offered again; null when there is none. */
    static LinkCode paired(Context c) { return LinkCode.parse(Ui.prefs(c).getString("paired", null)); }

    static void forget(Context c) {
        disconnect();
        Ui.prefs(c).edit().remove("paired").remove("link_on").apply();
        tell();
    }

    /** A code that was just scanned or pasted. */
    static synchronized void connect(Context context, LinkCode code) {
        disconnect();
        app = context.getApplicationContext();
        Ui.prefs(app).edit().putString("paired", code.toString()).putBoolean("link_on", true).apply();
        start(code, true);
    }

    /** Goes back to the paired device by itself, unless "Disconnect" was chosen. */
    static synchronized void resume(Context context) {
        app = context.getApplicationContext();
        if (state != OFF) {
            LinkService.start(app);
            return;
        }
        LinkCode code = paired(app);
        if (code != null && Ui.prefs(app).getBoolean("link_on", false)) start(code, false);
    }

    private static void start(LinkCode code, boolean fresh) {
        int mine = ++generation;
        last = code;
        computer = code.name;
        error = "";
        state = fresh ? CONNECTING : WAITING;
        tell();
        LinkService.start(app);
        Thread keeper = new Thread(() -> keep(code, fresh, mine));
        keeper.setDaemon(true);
        keeper.start();
    }

    /** Takes no lock: the keeper asks this while holding PAUSE, and disconnect() holds the class when it wakes it. */
    private static boolean stale(int mine) { return mine != generation; }

    /** Connects, answers until the line drops, and tries again. */
    private static void keep(LinkCode code, boolean fresh, int mine) {
        LinkCode at = code;
        boolean ever = !fresh;
        int failures = 0;
        while (!stale(mine)) {
            PhoneSide line = null;
            synchronized (LinkSession.class) {
                if (mine != generation) return;
                if (last != null) at = last;
            }
            try {
                line = new PhoneSide(Places.home(), file ->
                        MediaScannerConnection.scanFile(app, new String[]{file.getPath()}, null, null));
                synchronized (LinkSession.class) {
                    if (mine != generation) return;
                    line.allowChanges(allowChanges);
                    side = line;
                }
                line.connect(at, Build.MODEL);
                synchronized (LinkSession.class) {
                    if (mine != generation) return;
                    List<String> hosts = new ArrayList<>(at.hosts);
                    hosts.remove(line.host());
                    hosts.add(0, line.host());
                    at = last = new LinkCode(hosts, at.port, at.key, line.computer());
                    Ui.prefs(app).edit().putString("paired", at.toString()).apply();
                    computer = line.computer();
                    error = "";
                    trouble = "";
                    state = CONNECTED;
                }
                tell();
                learnAddresses(mine);
                KeptFolders.wake(app);
                ever = true;
                failures = 0;
                line.serve();
            } catch (Exception e) {
                if (!ever) {
                    synchronized (LinkSession.class) {
                        if (mine != generation) return;
                        side = null;
                        state = OFF;
                        computer = "";
                        error = explain(e);
                        Ui.prefs(app).edit().putBoolean("link_on", false).apply();
                    }
                    tell();
                    return;
                }
                failures++;
                trouble = explain(e);
            } finally {
                if (line != null) line.close();
            }
            boolean dropped;
            synchronized (LinkSession.class) {
                if (mine != generation) return;
                side = null;
                closeBrowser();
                dropped = state != WAITING;
                state = WAITING;
            }
            if (dropped) tell();
            // The router may have handed out a new address: ask the network where the pair is now.
            if (failures >= 2) {
                InetSocketAddress found = Beacon.find(at.key, 1500);
                if (found != null) {
                    List<String> hosts = new ArrayList<>(at.hosts);
                    hosts.remove(found.getAddress().getHostAddress());
                    hosts.add(0, found.getAddress().getHostAddress());
                    at = new LinkCode(hosts, found.getPort(), at.key, at.name);
                    synchronized (LinkSession.class) {
                        if (mine != generation) return;
                        last = at;
                    }
                }
            }
            synchronized (PAUSE) {
                try {
                    // Eager for the first minutes, then easy on the battery.
                    if (!stale(mine)) PAUSE.wait(failures < 60 ? 2000 : 10000);
                } catch (InterruptedException stop) {
                    return;
                }
            }
        }
    }

    private static String explain(Exception e) {
        StringBuilder out = new StringBuilder(L.t("Could not connect. Aura must be open on the computer."));
        if (!(e instanceof PhoneSide.Unreachable)) return out.toString();
        PhoneSide.Unreachable u = (PhoneSide.Unreachable) e;
        String[] why = {"no answer: another network, or the Windows firewall", "answered, but Aura is not open there",
                "the code is old: scan it again", "could not be reached from this network"};
        for (int i = 0; i < u.hosts.size(); i++) out.append("\n").append(u.hosts.get(i)).append(": ").append(L.t(why[u.why.get(i)]));
        return out.toString();
    }

    /** Keeps every address the computer has, so that it is also found from another network. */
    private static void learnAddresses(int mine) {
        Thread asking = new Thread(() -> {
            try {
                List<String> told = browser().addresses();
                synchronized (LinkSession.class) {
                    if (mine != generation || last == null || told.isEmpty()) return;
                    java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
                    all.add(last.hosts.get(0));
                    all.addAll(told);
                    all.addAll(last.hosts);
                    List<String> hosts = new ArrayList<>(all);
                    while (hosts.size() > 8) hosts.remove(hosts.size() - 1);
                    last = new LinkCode(hosts, last.port, last.key, last.name);
                    Ui.prefs(app).edit().putString("paired", last.toString()).apply();
                }
            } catch (Exception older) {
                // An older program, or browsing is off: the addresses in the code still work.
            }
        });
        asking.setDaemon(true);
        asking.start();
    }

    /** An address typed by the person, such as the one Tailscale shows for the computer. */
    static void addAddress(Context c, String address) {
        LinkCode code = paired(c);
        if (code == null) return;
        List<String> hosts = new ArrayList<>(code.hosts);
        hosts.remove(address);
        hosts.add(0, address);
        connect(c, new LinkCode(hosts, code.port, code.key, code.name));
    }

    /** Tries again at once, for when the user is looking. */
    static void poke() {
        synchronized (PAUSE) { PAUSE.notifyAll(); }
    }

    static synchronized void disconnect() {
        generation++;
        if (side != null) side.close();
        side = null;
        closeBrowser();
        state = OFF;
        computer = "";
        error = "";
        if (app != null) Ui.prefs(app).edit().putBoolean("link_on", false).apply();
        poke();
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
