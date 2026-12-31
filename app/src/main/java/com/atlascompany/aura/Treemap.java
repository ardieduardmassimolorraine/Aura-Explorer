package com.atlascompany.aura;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A storage map: every file or folder is a block as big as the room it takes. */
final class Treemap extends View {
    static final class Block {
        final File file;
        final long size;
        final boolean folder;
        final RectF at = new RectF();
        Block(File file, long size, boolean folder) { this.file = file; this.size = size; this.folder = folder; }
    }

    private final List<Block> blocks = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector touch;

    Treemap(Context c, Consumer<Block> tap, Consumer<Block> hold) {
        super(c);
        setContentDescription("Storage map");
        touch = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                Block b = under(e);
                if (b != null) tap.accept(b);
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                Block b = under(e);
                if (b != null) hold.accept(b);
            }
        });
    }

    private Block under(MotionEvent e) {
        for (Block b : blocks) if (b.at.contains(e.getX(), e.getY())) return b;
        return null;
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return touch.onTouchEvent(e); }

    /** Biggest first. The tiny ones past the first eighty would be invisible anyway. */
    void show(List<Block> biggestFirst) {
        blocks.clear();
        for (Block b : biggestFirst) if (b.size > 0 && blocks.size() < 80) blocks.add(b);
        layoutBlocks();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { layoutBlocks(); }

    private void layoutBlocks() {
        if (getWidth() > 0 && getHeight() > 0) split(0, blocks.size(), new RectF(0, 0, getWidth(), getHeight()));
    }

    /** Cuts the room in two halves of about equal weight, across its longer side, and goes on in each. */
    private void split(int from, int to, RectF room) {
        if (from >= to) return;
        if (to - from == 1) {
            blocks.get(from).at.set(room);
            return;
        }
        double total = 0, first = 0;
        for (int i = from; i < to; i++) total += blocks.get(i).size;
        int cut = from;
        while (cut < to - 1 && (cut == from || first + blocks.get(cut).size / 2.0 <= total / 2)) first += blocks.get(cut++).size;
        float share = (float) (first / total);
        if (room.width() >= room.height()) {
            float x = room.left + room.width() * share;
            split(from, cut, new RectF(room.left, room.top, x, room.bottom));
            split(cut, to, new RectF(x, room.top, room.right, room.bottom));
        } else {
            float y = room.top + room.height() * share;
            split(from, cut, new RectF(room.left, room.top, room.right, y));
            split(cut, to, new RectF(room.left, y, room.right, room.bottom));
        }
    }

    @Override protected void onDraw(Canvas c) {
        float gap = Ui.dp(getContext(), 1.5f), pad = Ui.dp(getContext(), 6), round = Ui.dp(getContext(), 6);
        words.setTextSize(Ui.dp(getContext(), 11.5f));
        RectF r = new RectF();
        for (Block b : blocks) {
            r.set(b.at.left + gap, b.at.top + gap, b.at.right - gap, b.at.bottom - gap);
            if (r.width() <= 0 || r.height() <= 0) continue;
            int color = Ui.colorFor(b.file, b.folder);
            fill.setColor(androidx.core.graphics.ColorUtils.compositeColors(Ui.alpha(color, b.folder ? 0x55 : 0x38), Ui.surface));
            c.drawRoundRect(r, round, round, fill);
            float wide = r.width() - pad * 2;
            if (wide < Ui.dp(getContext(), 26) || r.height() < Ui.dp(getContext(), 22)) continue;
            words.setColor(Ui.text);
            c.drawText(TextUtils.ellipsize(b.file.getName(), words, wide, TextUtils.TruncateAt.MIDDLE).toString(),
                    r.left + pad, r.top + pad + words.getTextSize(), words);
            if (r.height() < Ui.dp(getContext(), 40)) continue;
            words.setColor(Ui.subtext);
            c.drawText(TextUtils.ellipsize(Ui.size(b.size), words, wide, TextUtils.TruncateAt.END).toString(),
                    r.left + pad, r.top + pad + words.getTextSize() * 2.3f, words);
        }
    }
}
