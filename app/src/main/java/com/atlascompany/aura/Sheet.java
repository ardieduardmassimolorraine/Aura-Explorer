package com.atlascompany.aura;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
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

/** Aura's own sheet, rising from the bottom edge, used for every menu, question and input. */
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
        android.graphics.drawable.GradientDrawable paper = Ui.round(c, Ui.surface, 0, 0);
        float r = Ui.dp(c, 24);
        paper.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        root.setBackground(paper);
        root.setPadding(0, 0, 0, Ui.dp(c, 14));
        root.setClipToOutline(true);

        View handle = new View(c);
        handle.setBackground(Ui.round(c, Ui.alpha(Ui.subtext, 0x55), 0, 2));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.setMargins(0, Ui.dp(c, 10), 0, Ui.dp(c, 4));
        root.addView(handle, grip);

        if (title != null) {
            TextView t = Ui.medium(c, title, 18, Ui.text);
            t.setPadding(Ui.dp(c, 24), Ui.dp(c, 10), Ui.dp(c, 24), Ui.dp(c, 10));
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

    /** Runs when the sheet goes away, however it goes. */
    Sheet onClose(Runnable action) {
        dialog.setOnDismissListener(d -> action.run());
        return this;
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

    /** A grid of big icons with a name under each, such as folders to jump to. */
    static final class Tile {
        final Drawable icon; final String name; final Runnable action, hold;
        Tile(Drawable icon, String name, Runnable action, Runnable hold) {
            this.icon = icon; this.name = name; this.action = action; this.hold = hold;
        }
    }

    Sheet tiles(java.util.List<Tile> tiles, int columns) {
        LinearLayout line = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % columns == 0) {
                line = Ui.row(c);
                line.setGravity(Gravity.TOP);
                line.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
                body.addView(line);
            }
            Tile tile = tiles.get(i);
            LinearLayout cell = Ui.column(c);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8));
            android.widget.ImageView icon = new android.widget.ImageView(c);
            icon.setImageDrawable(tile.icon);
            cell.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)));
            TextView name = Ui.label(c, tile.name, 12, Ui.text);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(name);
            cell.setOnClickListener(v -> { dialog.dismiss(); tile.action.run(); });
            if (tile.hold != null) cell.setOnLongClickListener(v -> { dialog.dismiss(); tile.hold.run(); return true; });
            line.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (line != null) for (int i = tiles.size() % columns; i > 0 && i < columns; i++)
            line.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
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

    java.util.List<CheckBox> checks() {
        java.util.List<CheckBox> out = new java.util.ArrayList<>();
        for (int i = 0; i < body.getChildCount(); i++)
            if (body.getChildAt(i) instanceof CheckBox) out.add((CheckBox) body.getChildAt(i));
        return out;
    }

    /** A button that closes the sheet and then runs the action (which may be null). */
    Sheet button(String text, boolean primary, Runnable action) {
        TextView b = addButton(text, primary);
        b.setOnClickListener(v -> { dialog.dismiss(); if (action != null) action.run(); });
        return this;
    }

    TextView addButton(String text, boolean primary) {
        TextView b = Ui.medium(c, text, 14, primary ? Ui.on(Ui.accent) : Ui.text);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(c, 18), Ui.dp(c, 11), Ui.dp(c, 18), Ui.dp(c, 11));
        b.setBackground(Ui.round(c, primary ? Ui.accent : Ui.raised, primary ? 0 : Ui.line, 8));
        Ui.ripple(b, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(Ui.dp(c, 8), 0, 0, 0);
        buttons.addView(b, lp);
        return b;
    }

    /** Three answers, or long ones, go one under another so that none leaves the box. */
    private void fitButtons(int width) {
        int free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int needed = buttons.getPaddingLeft() + buttons.getPaddingRight();
        for (int i = 0; i < buttons.getChildCount(); i++) {
            buttons.getChildAt(i).measure(free, free);
            needed += buttons.getChildAt(i).getMeasuredWidth() + Ui.dp(c, 8);
        }
        if (buttons.getChildCount() < 3 && needed <= width) return;
        java.util.List<View> all = new java.util.ArrayList<>();
        for (int i = buttons.getChildCount() - 1; i >= 0; i--) all.add(buttons.getChildAt(i));
        buttons.removeAllViews();
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.setPadding(Ui.dp(c, 18), Ui.dp(c, 10), Ui.dp(c, 18), Ui.dp(c, 4));
        for (View b : all) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, Ui.dp(c, 4), 0, Ui.dp(c, 4));
            buttons.addView(b, lp);
        }
    }

    Sheet show() {
        int width = Math.min(c.getResources().getDisplayMetrics().widthPixels, Ui.dp(c, 520));
        fitButtons(width);
        dialog.show();
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        w.getDecorView().setPadding(0, 0, 0, 0);
        w.setLayout(width, -2);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0.55f);
        w.setWindowAnimations(Ui.animations(c) ? R.style.SheetAnimation : 0);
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
        e.setBackground(Ui.round(c, Ui.raised, Ui.accent, 8));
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
        s.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        e.requestFocus();
        e.postDelayed(() -> {
            android.view.inputmethod.InputMethodManager keys = (android.view.inputmethod.InputMethodManager)
                    c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keys != null && s.dialog.isShowing()) keys.showSoftInput(e, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }, 180);
        // Select the name without its extension so it can be replaced quickly.
        int dot = initial.lastIndexOf('.');
        e.setSelection(0, dot > 0 ? dot : initial.length());
    }
}
