package com.atlascompany.aura;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.atlascompany.aura.link.LinkCode;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

/** Connects the phone to Aura Explorer on the computer by scanning its QR code. */
public class LinkActivity extends Activity {
    static final String WINDOWS_PAGE = "github.com/ardieduardmassimolorraine/Aura-Explorer/releases";

    private LinearLayout box;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        Ui.page(scroll);
        scroll.setFillViewport(true);
        LinearLayout page = Ui.column(this);
        scroll.addView(page);
        page.addView(Ui.header(this, L.t("CONNECT")));
        box = Ui.column(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 8));
        page.addView(box, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(Ui.footer(this));
        setContentView(scroll);
        // Only this app can start this screen with a code (the activity is not exported).
        LinkCode given = LinkCode.parse(getIntent().getStringExtra("code"));
        if (given != null && state == null) LinkSession.connect(this, given);
    }

    @Override protected void onResume() {
        super.onResume();
        LinkSession.watcher = this::show;
        HostSession.watcher = this::show;
        KeptFolders.watcher = this::show;
        LinkSession.poke();
        KeptFolders.wake(this);
        show();
    }

    @Override protected void onPause() {
        LinkSession.watcher = null;
        HostSession.watcher = null;
        KeptFolders.watcher = null;
        super.onPause();
    }

    private void show() {
        HostSession.refresh();
        box.removeAllViews();
        link();
        kept();
        host();
        boolean on = LinkSession.state == LinkSession.CONNECTED || HostSession.running();
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    }

    /** This phone joins a computer, or another phone that is showing a code. */
    private void link() {
        boolean on = LinkSession.state == LinkSession.CONNECTED;
        if (on) {
            text(L.f("Connected to %s", LinkSession.computer), 20, Ui.accent);
            text(L.t("Manage each device's files from the other. You can go back and keep using the phone."), 13, Ui.subtext);
            CheckBox allow = new CheckBox(this);
            allow.setText(L.t("Let the computer change files"));
            allow.setTextColor(Ui.text);
            allow.setChecked(LinkSession.allowChanges);
            allow.setOnCheckedChangeListener((v, checked) -> LinkSession.allow(checked));
            box.addView(allow);
            button(L.f("Show %s in a panel", LinkSession.computer), true, v -> Opener.goTo(this, "goto", Remote.root(Devices.LINK)));
            button(L.t("Browse in one list"), false, v -> startActivity(new Intent(this, PcActivity.class)));
            button(L.t("Keep a folder on this phone"), false, v -> chooseFolder(""));
            button(L.t("Disconnect"), false, v -> LinkSession.disconnect());
            return;
        }
        if (LinkSession.state == LinkSession.WAITING) {
            text(L.f("Waiting for %s to come back…", LinkSession.computer), 18, Ui.text);
            text(L.t("Aura must be open there, with both on the same Wi-Fi or both on Tailscale. It reconnects by itself."), 13, Ui.subtext);
            button(L.f("Show %s in a panel", LinkSession.computer), true, v -> Opener.goTo(this, "goto", Remote.root(Devices.LINK)));
            if (!LinkSession.trouble.isEmpty()) text(LinkSession.trouble, 13, 0xFFD4605C);
            button(L.t("Add the computer's address"), false, v -> address());
            button(L.t("Disconnect"), false, v -> LinkSession.disconnect());
            button(L.t("Forget this device"), false, v -> LinkSession.forget(this));
            return;
        }
        if (LinkSession.state == LinkSession.CONNECTING) {
            text(L.f("Connecting to %s…", LinkSession.computer), 18, Ui.text);
            button(L.t("Cancel"), false, v -> LinkSession.disconnect());
            return;
        }
        text(L.t("A computer, or a phone showing its code"), 18, Ui.text);
        text(L.t("1.  On the computer, open Aura Explorer for Windows.\n2.  Use the same Wi-Fi on both.\n3.  Scan the code on its screen."), 14, Ui.subtext);
        if (!LinkSession.error.isEmpty()) text(LinkSession.error, 13, 0xFFD4605C);
        LinkCode known = LinkSession.paired(this);
        if (known != null) {
            button(L.f("Connect to %s again", known.name), true, v -> LinkSession.connect(this, known));
            button(L.t("Add the computer's address"), false, v -> address());
            button(L.t("Forget this device"), false, v -> {
                LinkSession.forget(this);
                show();
            });
        }
        button(L.t("Scan QR code"), known == null, v -> scan());
        button(L.t("Paste code"), false, v -> paste());
        text(L.f("Get the Windows program on your computer at %s", WINDOWS_PAGE), 12, Ui.subtext);
    }

    private void address() {
        Sheet.input(this, L.t("Address of the computer (Tailscale shows it)"), "", false, value -> {
            String at = value.trim();
            if (at.matches("[A-Za-z0-9][A-Za-z0-9.-]*")) LinkSession.addAddress(this, at);
            else Toast.makeText(this, L.t("That is not an address"), Toast.LENGTH_LONG).show();
        });
    }

    private void kept() {
        java.util.List<KeptFolders.Folder> all = KeptFolders.list(this);
        if (all.isEmpty()) return;
        View rule = Ui.divider(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
        lp.setMargins(0, Ui.dp(this, 22), 0, Ui.dp(this, 10));
        box.addView(rule, lp);
        text(L.t("Kept on this phone"), 18, Ui.text);
        for (KeptFolders.Folder f : all) {
            String name = new java.io.File(f.local).getName();
            text(name + "   ·   " + f.computer, 15, Ui.text);
            text(KeptFolders.status(f), 12, Ui.subtext);
            button(L.f("Open %s", name), false, v -> {
                java.io.File folder = new java.io.File(f.local);
                if (!folder.isDirectory()) folder.mkdirs();
                Opener.goTo(this, "goto", folder);
            });
            button(L.f("Stop keeping %s", name), false, v -> new Sheet(this, L.f("Stop keeping %s", name))
                    .message(L.t("The copies stay on this phone and on the computer."))
                    .button(L.t("Cancel"), false, null)
                    .button(L.t("OK"), true, () -> { KeptFolders.remove(this, f); show(); }).show());
        }
    }

    /** Walks the computer's folders until one is chosen. */
    private void chooseFolder(String at) {
        new Thread(() -> {
            try {
                java.util.List<String> names = new java.util.ArrayList<>();
                for (com.atlascompany.aura.link.Requester.Item i : LinkSession.browser().list(at).items)
                    if (i.folder) names.add(i.name);
                java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Sheet s = new Sheet(this, at.isEmpty() ? L.t("Choose a folder") : at);
                    for (String name : names)
                        s.item(R.drawable.ic_folder, name, () -> chooseFolder(at.isEmpty() ? name : at + "/" + name));
                    if (!at.isEmpty()) s.button(L.t("Keep this folder"), true, () -> keep(at));
                    s.button(L.t("Cancel"), false, null).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void keep(String remote) {
        String wrong = KeptFolders.add(this, remote);
        if (wrong != null) Toast.makeText(this, L.t(wrong), Toast.LENGTH_LONG).show();
        show();
    }

    /** Another phone joins this one. */
    private void host() {
        View rule = Ui.divider(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
        lp.setMargins(0, Ui.dp(this, 22), 0, Ui.dp(this, 10));
        box.addView(rule, lp);
        text(L.t("Another phone"), 18, Ui.text);
        if (!HostSession.running()) {
            text(L.t("Show a code here, scan it with the other phone, and each one sees the other's files."), 13, Ui.subtext);
            if (!HostSession.error.isEmpty()) text(HostSession.error, 13, 0xFFD4605C);
            button(L.t("Show my code"), false, v -> {
                HostSession.start(this);
                show();
            });
            return;
        }
        if (HostSession.joined()) {
            text(L.f("Connected to %s", HostSession.guest), 17, Ui.accent);
            button(L.f("Show %s in a panel", HostSession.guest), true, v -> Opener.goTo(this, "goto", Remote.root(Devices.GUEST)));
        } else if (!HostSession.code.isEmpty()) {
            text(L.t("On the other phone open Aura, choose Connect a PC or phone, and scan this. Use the same Wi-Fi or this phone's hotspot."), 13, Ui.subtext);
            ImageView qr = new ImageView(this);
            qr.setImageBitmap(picture(HostSession.code));
            qr.setContentDescription("QR");
            LinearLayout.LayoutParams square = new LinearLayout.LayoutParams(Ui.dp(this, 240), Ui.dp(this, 240));
            square.gravity = Gravity.CENTER_HORIZONTAL;
            square.topMargin = Ui.dp(this, 8);
            box.addView(qr, square);
            button(L.t("Copy code"), false, v -> {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(ClipData.newPlainText("aura", HostSession.code));
                Toast.makeText(this, L.t("Copied"), Toast.LENGTH_SHORT).show();
            });
        } else if (!HostSession.error.isEmpty()) text(HostSession.error, 13, 0xFFD4605C);
        CheckBox allow = new CheckBox(this);
        allow.setText(L.t("Let the other phone change files"));
        allow.setTextColor(Ui.text);
        allow.setChecked(HostSession.allowChanges);
        allow.setOnCheckedChangeListener((v, checked) -> HostSession.allow(checked));
        box.addView(allow);
        text(L.t("While this is on, a paired phone comes back by itself."), 12, Ui.subtext);
        button(L.t("New code (unpairs)"), false, v -> {
            HostSession.renew(this);
            show();
        });
        button(L.t("Stop"), false, v -> HostSession.stop(this));
    }

    private static Bitmap picture(String code) {
        try {
            BitMatrix m = new QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 480, 480);
            int[] dots = new int[480 * 480];
            for (int y = 0; y < 480; y++)
                for (int x = 0; x < 480; x++) dots[y * 480 + x] = m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            return Bitmap.createBitmap(dots, 480, 480, Bitmap.Config.RGB_565);
        } catch (WriterException e) {
            return null;
        }
    }

    private void text(String s, int size, int color) {
        TextView t = Ui.label(this, s, size, color);
        t.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        t.setLineSpacing(Ui.dp(this, 4), 1f);
        box.addView(t);
    }

    private void button(String s, boolean primary, View.OnClickListener action) {
        TextView b = Ui.medium(this, s, 15, primary ? Ui.on(Ui.accent) : Ui.text);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
        b.setBackground(Ui.round(this, primary ? Ui.accent : Ui.raised, 0, 8));
        Ui.ripple(b, false);
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 10), 0, 0);
        box.addView(b, lp);
    }

    private void scan() {
        new IntentIntegrator(this)
                .setCaptureActivity(ScanActivity.class)
                .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setOrientationLocked(false)
                .setBeepEnabled(false)
                .setPrompt(L.t("Point at the code on the other screen"))
                .initiateScan();
    }

    private void paste() {
        ClipData clip = ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
        use(clip == null || clip.getItemCount() == 0 ? null : String.valueOf(clip.getItemAt(0).getText()));
    }

    private void use(String text) {
        LinkCode code = LinkCode.parse(text);
        if (code == null) Toast.makeText(this, L.t("That is not an Aura code"), Toast.LENGTH_LONG).show();
        else LinkSession.connect(this, code);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        IntentResult read = IntentIntegrator.parseActivityResult(request, result, data);
        if (read == null) super.onActivityResult(request, result, data);
        else if (read.getContents() != null) use(read.getContents());
    }
}
