package com.atlascompany.aura;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.atlascompany.aura.link.LinkCode;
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
        scroll.setBackgroundColor(Ui.bg);
        scroll.setFillViewport(true);
        LinearLayout page = Ui.column(this);
        scroll.addView(page);
        page.addView(Ui.header(this, L.t("CONNECT TO PC")));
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
        show();
    }

    @Override protected void onPause() {
        LinkSession.watcher = null;
        super.onPause();
    }

    private void show() {
        box.removeAllViews();
        boolean on = LinkSession.state == LinkSession.CONNECTED;
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (on) {
            text(L.f("Connected to %s", LinkSession.computer), 20, Ui.accent);
            text(L.t("Manage each device's files from the other. You can go back and keep using the phone."), 13, Ui.subtext);
            CheckBox allow = new CheckBox(this);
            allow.setText(L.t("Let the computer change files"));
            allow.setTextColor(Ui.text);
            allow.setChecked(LinkSession.allowChanges);
            allow.setOnCheckedChangeListener((v, checked) -> LinkSession.allow(checked));
            box.addView(allow);
            button(L.t("Browse the computer's files"), true,
                    v -> startActivity(new Intent(this, PcActivity.class)));
            button(L.t("Disconnect"), false, v -> LinkSession.disconnect());
            return;
        }
        if (LinkSession.state == LinkSession.CONNECTING) {
            text(L.f("Connecting to %s…", LinkSession.computer), 18, Ui.text);
            button(L.t("Cancel"), false, v -> LinkSession.disconnect());
            return;
        }
        text(L.t("See your phone and your computer side by side."), 18, Ui.text);
        text(L.t("1.  On the computer, open Aura Explorer for Windows.\n2.  Use the same Wi-Fi on both.\n3.  Scan the code on the computer screen."), 14, Ui.subtext);
        if (!LinkSession.error.isEmpty()) text(LinkSession.error, 13, 0xFFD4605C);
        button(L.t("Scan QR code"), true, v -> scan());
        button(L.t("Paste code"), false, v -> paste());
        text(L.f("Get the Windows program on your computer at %s", WINDOWS_PAGE), 12, Ui.subtext);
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
                .setPrompt(L.t("Point at the code on the computer"))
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
