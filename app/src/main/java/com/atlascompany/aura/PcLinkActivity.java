package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Turns the phone into a server for computers on the same Wi-Fi, while this screen is open. */
public class PcLinkActivity extends Activity {
    private WebServer server;
    private TextView address, pin;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, R.drawable.ic_up, "Back", v -> finish()));
        bar.addView(Ui.title(this, "PC LINK"));
        page.addView(bar);

        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 24);
        box.setPadding(p, p, p, p);
        box.addView(center("On your computer (same Wi-Fi), open the browser and type:", 14, Ui.subtext));
        address = center("", 22, Ui.text);
        address.setTextIsSelectable(true);
        box.addView(address);
        box.addView(center("PIN", 12, Ui.subtext));
        pin = center("", 40, Ui.accent);
        pin.setLetterSpacing(0.25f);
        pin.setShadowLayer(Ui.dp(this, 12), 0, 0, Ui.accent);
        box.addView(pin);
        box.addView(center("Works with Windows, Mac and Linux. Keep this screen open. The connection is not encrypted, so use it only on a Wi-Fi you trust.", 12, Ui.subtext));
        page.addView(box, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(Ui.footer(this));
        setContentView(page);
    }

    private TextView center(String s, float size, int color) {
        TextView t = Ui.label(this, s, size, color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        return t;
    }

    @Override protected void onStart() {
        super.onStart();
        String ip = localAddress();
        if (ip == null) {
            address.setText("Connect the phone to Wi-Fi first");
            pin.setText("");
            return;
        }
        try (InputStream in = getAssets().open("web.html")) {
            ByteArrayOutputStream page = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) page.write(buf, 0, n);
            try {
                server = new WebServer(Environment.getExternalStorageDirectory(), page.toByteArray(), 8765);
            } catch (IOException busyPort) {
                server = new WebServer(Environment.getExternalStorageDirectory(), page.toByteArray(), 0);
            }
            address.setText("http://" + ip + ":" + server.port());
            pin.setText(server.pin);
        } catch (IOException e) {
            address.setText("Could not start the connection");
        }
    }

    @Override protected void onStop() {
        if (server != null) server.stop();
        server = null;
        super.onStop();
    }

    /** Only private network addresses are offered, never a mobile-data one. */
    private static String localAddress() {
        try {
            String other = null;
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = n.getName();
                if (!n.isUp() || n.isLoopback() || name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun")) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        if (name.startsWith("wlan")) return a.getHostAddress();
                        other = a.getHostAddress();
                    }
                }
            }
            return other;
        } catch (Exception e) {
            return null;
        }
    }
}
