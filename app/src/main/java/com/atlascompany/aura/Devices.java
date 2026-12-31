package com.atlascompany.aura;

import android.os.Handler;
import android.os.Looper;

import com.atlascompany.aura.link.ComputerSide;
import com.atlascompany.aura.link.Requester;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The other devices a panel can show: the one this phone connected to, and a phone that joined it. */
final class Devices {
    static final String LINK = "link", GUEST = "guest";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Names are remembered, so a panel still says which device it was after it leaves. */
    private static final Map<String, String> NAMES = new ConcurrentHashMap<>();
    /** Called on the main thread when a device comes or goes. */
    static Runnable watcher;

    static void changed() { MAIN.post(() -> { if (watcher != null) watcher.run(); }); }

    static boolean connected(String id) {
        return id.equals(LINK) ? LinkSession.state == LinkSession.CONNECTED : HostSession.joined();
    }

    /** Away for the moment, but it will be back without anything being done. */
    static boolean expected(String id) {
        return id.equals(LINK) ? LinkSession.wanted() : HostSession.running();
    }

    static List<String> available() {
        List<String> out = new ArrayList<>();
        for (String id : new String[]{LINK, GUEST}) if (connected(id)) out.add(id);
        return out;
    }

    static String name(String id) {
        if (connected(id)) NAMES.put(id, id.equals(LINK) ? LinkSession.computer : HostSession.guest);
        String name = NAMES.get(id);
        if (name == null) name = id.equals(LINK) ? LinkSession.computer : HostSession.lastGuest;
        return name == null || name.isEmpty() ? L.t("Other device") : name;
    }

    /** Not for the main thread. */
    static Requester requester(String id) throws IOException {
        if (id.equals(LINK)) {
            try {
                return LinkSession.browser();
            } catch (Exception e) {
                throw new IOException(L.t("The other device is not connected"));
            }
        }
        ComputerSide side = HostSession.side();
        if (side == null || !side.connected()) throw new IOException(L.t("The other device is not connected"));
        return side;
    }
}
