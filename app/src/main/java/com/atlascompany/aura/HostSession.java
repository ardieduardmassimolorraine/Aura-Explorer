package com.atlascompany.aura;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.atlascompany.aura.link.ComputerSide;
import com.atlascompany.aura.link.FileServer;

import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lets a second phone join this one: this phone shows a code, the other scans it, and each sees the other's files. */
final class HostSession {
    static volatile String guest = "", code = "", error = "";
    static boolean allowChanges = true;
    /** Called on the main thread whenever something above changes. */
    static Runnable watcher;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static ComputerSide side;
    private static FileServer files;
    private static boolean starting;

    static synchronized ComputerSide side() { return side; }

    static synchronized boolean joined() { return side != null && !guest.isEmpty(); }

    static synchronized boolean running() { return side != null || starting; }

    static synchronized void start(Context context) {
        if (running()) return;
        starting = true;
        error = "";
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                File home = Places.home();
                File trash = new File(home.getCanonicalFile(), ".AuraTrash");
                FileServer shared = new FileServer(home, file ->
                        MediaScannerConnection.scanFile(app, new String[]{file.getPath()}, null, null), file -> {
                    if (!trash.isDirectory() && !trash.mkdirs()) throw new IOException("Cannot create the Trash");
                    if (!file.renameTo(FileServer.unused(trash, file.getName()))) throw new IOException("Could not delete");
                }, name -> name);
                ComputerSide made = new ComputerSide(Build.MODEL, name -> {
                    guest = name == null ? "" : name;
                    tell();
                });
                synchronized (HostSession.class) {
                    if (!starting) {
                        made.close();
                        return;
                    }
                    shared.allowChanges(allowChanges);
                    made.share(shared);
                    side = made;
                    files = shared;
                    List<String> hosts = addresses();
                    code = hosts.isEmpty() ? "" : made.code(hosts).toString();
                    if (hosts.isEmpty()) error = L.t("Connect to Wi-Fi or turn on the hotspot first");
                    starting = false;
                }
            } catch (IOException e) {
                synchronized (HostSession.class) { starting = false; }
                error = String.valueOf(e.getMessage());
            }
            tell();
        }).start();
    }

    static synchronized void stop() {
        starting = false;
        ComputerSide old = side;
        side = null;
        files = null;
        guest = "";
        code = "";
        error = "";
        if (old != null) new Thread(old::close).start();
        tell();
    }

    static synchronized void allow(boolean changes) {
        allowChanges = changes;
        if (files != null) files.allowChanges(changes);
    }

    /** This phone's addresses on the local network, Wi-Fi and hotspot first; mobile data is left out. */
    static List<String> addresses() {
        List<String> first = new ArrayList<>(), rest = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || n.getName().startsWith("rmnet") || n.getName().startsWith("tun")) continue;
                boolean wifi = n.getName().startsWith("wlan") || n.getName().startsWith("ap") || n.getName().startsWith("swlan");
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) (wifi ? first : rest).add(a.getHostAddress());
            }
        } catch (IOException ignored) {
        }
        first.addAll(rest);
        return first;
    }

    private static void tell() {
        MAIN.post(() -> { if (watcher != null) watcher.run(); });
        Devices.changed();
    }
}
