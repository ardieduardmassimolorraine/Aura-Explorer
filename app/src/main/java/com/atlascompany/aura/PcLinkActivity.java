package com.atlascompany.aura;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** Turns the phone into a server for computers on the same Wi-Fi, while this screen is open. */
public class PcLinkActivity extends Activity {
    private WebServer server;
    private TextView address, pin;
    private Switch changes;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, L.t("PC LINK")));

        ScrollView scroll = new ScrollView(this);
        LinearLayout box = Ui.column(this);
        int p = Ui.dp(this, 16);
        box.setPadding(p, 0, p, p);
        scroll.addView(box);
        TextView headline = Ui.medium(this, L.t("No computer program needed"), 18, Ui.text);
        headline.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), 0, Ui.dp(this, 8));
        box.addView(headline);

        step(box, "1. Connect the phone and the computer to the same Wi-Fi");
        LinearLayout second = step(box, "2. On the computer, open Chrome, Edge or Safari and type this address:");
        address = Ui.medium(this, "", 21, Ui.accent);
        address.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        address.setTextIsSelectable(true);
        second.addView(address);
        TextView copy = Ui.chip(this, L.t("Copy address"), false);
        copy.setOnClickListener(v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Aura", address.getText()));
            Toast.makeText(this, L.t("Address copied"), Toast.LENGTH_SHORT).show();
        });
        second.addView(copy);
        LinearLayout third = step(box, "3. Type this PIN");
        pin = Ui.medium(this, "", 40, Ui.text);
        pin.setGravity(Gravity.CENTER);
        pin.setLetterSpacing(0.25f);
        pin.setShadowLayer(Ui.dp(this, 12), 0, 0, Ui.accent);
        third.addView(pin, new LinearLayout.LayoutParams(-1, -2));

        changes = new Switch(this);
        changes.setText(L.t("Allow the computer to change files"));
        changes.setTextColor(Ui.text);
        ColorStateList tint = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.accent, Ui.subtext});
        changes.setThumbTintList(tint);
        changes.setTrackTintList(tint);
        changes.setChecked(Ui.prefs(this).getBoolean("pc_changes", true));
        changes.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 10));
        changes.setOnCheckedChangeListener((b, on) -> {
            Ui.prefs(this).edit().putBoolean("pc_changes", on).apply();
            if (server != null) server.allowChanges = on;
        });
        box.addView(changes);
        TextView note = Ui.label(this, L.t("Keep this screen open. The connection is not encrypted, so use only a Wi-Fi you trust."), 12, Ui.subtext);
        note.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        box.addView(note);

        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);
    }

    private LinearLayout step(LinearLayout parent, String text) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.round(this, Ui.raised, Ui.line, 18));
        int p = Ui.dp(this, 16);
        card.setPadding(p, p, p, p);
        card.addView(Ui.label(this, L.t(text), 14, Ui.text));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        parent.addView(card, lp);
        return card;
    }

    @Override protected void onStart() {
        super.onStart();
        String ip = localAddress();
        if (ip == null) {
            address.setText(L.t("Connect the phone to Wi-Fi first"));
            pin.setText("------");
            return;
        }
        try (InputStream in = getAssets().open("web.html")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bytes.write(buf, 0, n);
            byte[] page = new String(bytes.toByteArray(), StandardCharsets.UTF_8)
                    .replace("{{VERSION}}", BuildConfig.VERSION_NAME)
                    .replace("{{LANG}}", L.es ? "es" : "en")
                    .replace("{{ACCENT}}", String.format("#%06x", Ui.accent & 0xFFFFFF))
                    .getBytes(StandardCharsets.UTF_8);
            try {
                server = new WebServer(Places.home(), page, 8765, BuildConfig.VERSION_NAME);
            } catch (IOException busyPort) {
                server = new WebServer(Places.home(), page, 0, BuildConfig.VERSION_NAME);
            }
            server.allowChanges = changes.isChecked();
            address.setText("http://" + ip + ":" + server.port());
            pin.setText(server.pin);
        } catch (IOException e) {
            address.setText(L.t("Could not start the connection"));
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
