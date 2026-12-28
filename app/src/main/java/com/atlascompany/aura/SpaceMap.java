package com.atlascompany.aura;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A picture of the storage: every block is as big as what it holds. */
final class SpaceMap extends View {
    private static final int MOST = 11;

    private static final class Block {
        final File file; final String name; final long size; final RectF at = new RectF();
        Block(File f, String n, long s) { file = f; name = n; size = s; }
    }

    private final List<Block> blocks = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint ink = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private Consumer<File> open;

    SpaceMap(Context c) {
        super(c);
        setContentDescription("Storage map");
    }

    void onOpen(Consumer<File> action) { open = action; }

    /** Takes entries already ordered from the largest; the small ones share the last block. */
    void set(List<File> files, List<Long> sizes) {
        blocks.clear();
        long rest = 0;
        for (int i = 0; i < files.size(); i++) {
            if (sizes.get(i) <= 0) continue;
            if (blocks.size() < MOST) blocks.add(new Block(files.get(i), files.get(i).getName(), sizes.get(i)));
            else rest += sizes.get(i);
        }
        if (rest > 0) {
            int at = 0;
            while (at < blocks.size() && blocks.get(at).size >= rest) at++;
            blocks.add(at, new Block(null, L.t("Other"), rest));
        }
        setVisibility(blocks.isEmpty() ? GONE : VISIBLE);
        arrange();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        arrange();
    }

    /** Cuts the list in two halves of similar weight and splits the longer side, again and again. */
    private void arrange() {
        if (getWidth() > 0 && !blocks.isEmpty()) split(0, blocks.size(), new RectF(0, 0, getWidth(), getHeight()));
    }

    private void split(int from, int to, RectF area) {
        if (to - from == 1) {
            blocks.get(from).at.set(area);
            return;
        }
        double total = 0, first = 0;
        for (int i = from; i < to; i++) total += blocks.get(i).size;
        int cut = from;
        while (cut < to - 1) {
            long next = blocks.get(cut).size;
            if (cut > from && first + next / 2.0 > total / 2) break;
            first += next;
            cut++;
        }
        float share = (float) (first / total);
        RectF a = new RectF(area), b = new RectF(area);
        if (area.width() >= area.height()) a.right = b.left = area.left + area.width() * share;
        else a.bottom = b.top = area.top + area.height() * share;
        split(from, cut, a);
        split(cut, to, b);
    }

    @Override protected void onDraw(Canvas c) {
        Context x = getContext();
        float gap = Ui.dp(x, 1.5f), round = Ui.dp(x, 6), pad = Ui.dp(x, 8);
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            // One color, fading as the blocks get smaller.
            int strength = b.file == null ? 0x1A : Math.max(0x30, 0xB0 - i * 0x10);
            fill.setColor(Ui.alpha(Ui.accent, strength));
            RectF r = new RectF(b.at);
            r.inset(gap, gap);
            if (r.width() <= 0 || r.height() <= 0) continue;
            c.drawRoundRect(r, round, round, fill);
            if (r.width() < Ui.dp(x, 58) || r.height() < Ui.dp(x, 40)) continue;
            ink.setColor(Ui.text);
            ink.setTextSize(Ui.dp(x, 13));
            ink.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            float room = r.width() - pad * 2;
            c.drawText(TextUtils.ellipsize(b.name, ink, room, TextUtils.TruncateAt.END).toString(),
                    r.left + pad, r.top + pad + Ui.dp(x, 11), ink);
            ink.setTextSize(Ui.dp(x, 11));
            ink.setTypeface(Typeface.DEFAULT);
            c.drawText(TextUtils.ellipsize(Ui.size(b.size), ink, room, TextUtils.TruncateAt.END).toString(),
                    r.left + pad, r.top + pad + Ui.dp(x, 26), ink);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            for (Block b : blocks)
                if (b.file != null && b.at.contains(e.getX(), e.getY())) {
                    performClick();
                    if (open != null) open.accept(b.file);
                    break;
                }
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }
}
