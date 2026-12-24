package com.atlascompany.aura;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Aura's own bottom sheet, used for every menu, question and input. */
final class Sheet {
    interface Text { void accept(String value); }

    final Dialog dialog;
    private final Context c;
    private final LinearLayout body, buttons;

    Sheet(Context c, String title) {
        this.c = c;
        dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = Ui.column(c);
        GradientDrawable back = new GradientDrawable();
        back.setColor(Ui.surface);
        float r = Ui.dp(c, 26);
        back.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        back.setStroke(Ui.dp(c, 1), Ui.alpha(Ui.accent, 0x66));
        root.setBackground(back);
        root.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 14));

        View handle = new View(c);
        handle.setBackground(Ui.round(c, Ui.accent, 0, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(handle, hp);

        if (title != null) {
            TextView t = Ui.medium(c, title, 17, Ui.text);
            t.setPadding(Ui.dp(c, 22), Ui.dp(c, 14), Ui.dp(c, 22), Ui.dp(c, 8));
            t.setMaxLines(2);
            root.addView(t);
        }
        ScrollView scroll = new ScrollView(c);
        body = Ui.column(c);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        buttons = Ui.row(c);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), 0);
        root.addView(buttons);
        dialog.setContentView(root);
    }

    Sheet message(String s) {
        TextView t = Ui.label(c, s, 14, Ui.subtext);
        t.setPadding(Ui.dp(c, 22), Ui.dp(c, 4), Ui.dp(c, 22), Ui.dp(c, 8));
        body.addView(t);
        return this;
    }

    Sheet view(View v) {
        body.addView(v);
        return this;
    }

    private TextView line(String s, int icon, int color) {
        TextView t = Ui.label(c, s, 15, Ui.text);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.dp(c, 22), Ui.dp(c, 13), Ui.dp(c, 22), Ui.dp(c, 13));
        if (icon != 0) {
            Drawable d = c.getDrawable(icon).mutate();
            d.setTint(color);
            d.setBounds(0, 0, Ui.dp(c, 22), Ui.dp(c, 22));
            t.setCompoundDrawables(d, null, null, null);
            t.setCompoundDrawablePadding(Ui.dp(c, 18));
        }
        Ui.ripple(t, false);
        body.addView(t);
        return t;
    }

    Sheet item(int icon, String text, Runnable action) {
        line(text, icon, Ui.accent).setOnClickListener(v -> { dialog.dismiss(); action.run(); });
        return this;
    }

    Sheet item(int icon, String text, Runnable action, Runnable longPress) {
        TextView t = line(text, icon, Ui.accent);
        t.setOnClickListener(v -> { dialog.dismiss(); action.run(); });
        t.setOnLongClickListener(v -> { dialog.dismiss(); longPress.run(); return true; });
        return this;
    }

    Sheet choice(String text, boolean on, Runnable action) {
        TextView t = line(text, on ? R.drawable.ic_check : R.drawable.ic_dot, on ? Ui.accent : Ui.line);
        if (on) t.setTextColor(Ui.accent);
        t.setOnClickListener(v -> { dialog.dismiss(); action.run(); });
        return this;
    }

    CheckBox check(String text) {
        CheckBox box = new CheckBox(c);
        box.setText(text);
        box.setTextColor(Ui.subtext);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(Ui.dp(c, 18), Ui.dp(c, 4), Ui.dp(c, 18), 0);
        body.addView(box, lp);
        return box;
    }

    /** A button that closes the sheet and then runs the action (which may be null). */
    Sheet button(String text, boolean primary, Runnable action) {
        TextView b = addButton(text, primary);
        b.setOnClickListener(v -> { dialog.dismiss(); if (action != null) action.run(); });
        return this;
    }

    TextView addButton(String text, boolean primary) {
        TextView b = Ui.medium(c, text, 14, primary ? 0xFFFFFFFF : Ui.text);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(c, 18), Ui.dp(c, 11), Ui.dp(c, 18), Ui.dp(c, 11));
        b.setBackground(Ui.round(c, primary ? Ui.accent : Ui.raised, primary ? 0 : Ui.line, 22));
        Ui.ripple(b, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(Ui.dp(c, 8), 0, 0, 0);
        buttons.addView(b, lp);
        return b;
    }

    Sheet show() {
        dialog.show();
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM);
        w.setLayout(Math.min(c.getResources().getDisplayMetrics().widthPixels, Ui.dp(c, 560)), -2);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0.55f);
        if (Ui.animations(c)) w.setWindowAnimations(R.style.SheetAnimation);
        else w.setWindowAnimations(0);
        return this;
    }

    static void input(Context c, String title, String initial, boolean password, Text result) {
        Sheet s = new Sheet(c, title);
        EditText e = new EditText(c);
        e.setText(initial);
        e.setSingleLine();
        e.setTextColor(Ui.text);
        e.setTextSize(16);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setBackground(Ui.round(c, Ui.raised, Ui.accent, 14));
        e.setPadding(Ui.dp(c, 16), Ui.dp(c, 13), Ui.dp(c, 16), Ui.dp(c, 13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(c, 20), Ui.dp(c, 6), Ui.dp(c, 20), Ui.dp(c, 6));
        s.body.addView(e, lp);
        Runnable ok = () -> result.accept(e.getText().toString());
        e.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            s.dialog.dismiss();
            ok.run();
            return true;
        });
        s.button(L.t("Cancel"), false, null).button(L.t("OK"), true, ok);
        s.show();
        s.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        e.requestFocus();
        // Select the name without its extension so it can be replaced quickly.
        int dot = initial.lastIndexOf('.');
        e.setSelection(0, dot > 0 ? dot : initial.length());
    }
}
