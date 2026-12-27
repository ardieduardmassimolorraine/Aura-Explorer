package com.atlascompany.aura;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The dashboard: how full the phone is and with what, every category, favorite folders and the latest files. */
public class HomeActivity extends Activity {
    private static final int[] KINDS = {Ui.IMAGE, Ui.VIDEO, Ui.AUDIO, Ui.DOC, Ui.ARCHIVE, Ui.APK, Index.DOWNLOADS, Index.RECENT};
    private static final String[] NAMES = {"Images", "Videos", "Audio", "Documents", "Archives", "Apps (APK)", "Downloads", "Recent"};
    private static final int[] ICONS = {R.drawable.ic_image, R.drawable.ic_video, R.drawable.ic_audio, R.drawable.ic_text,
            R.drawable.ic_archive, R.drawable.ic_apk, R.drawable.ic_down, R.drawable.ic_refresh};
    /** The first six categories never overlap, so together they can fill the storage bar. */
    private static final int BAR_KINDS = 6;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView[] counts = new TextView[KINDS.length];
    private LinearLayout folders, latest;
    private TextView latestHeading;
    private Ring ring;
    private final TextView[] legend = new TextView[BAR_KINDS + 1];
    private long total, free;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        // Everything scrolls together, header included, so a phone lying down keeps its whole height.
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.bg);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        LinearLayout page = Ui.column(this);
        page.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 4));
        scroll.addView(page);
        page.addView(Ui.header(this, "AURA"));

        total = Places.home().getTotalSpace();
        free = Places.home().getFreeSpace();
        page.addView(hero());
        page.addView(computer());

        page.addView(heading("Categories"));
        LinearLayout line = null;
        int columns = getResources().getConfiguration().screenWidthDp >= 600 ? 8 : 4;
        for (int i = 0; i < KINDS.length; i++) {
            if (i % columns == 0) {
                line = Ui.row(this);
                line.setGravity(Gravity.TOP);
                page.addView(line);
            }
            View tile = tile(i);
            line.addView(tile, new LinearLayout.LayoutParams(0, -2, 1));
        }

        page.addView(heading("Folders"));
        folders = strip(page);
        latestHeading = heading("Latest files");
        page.addView(latestHeading);
        latest = strip(page);
        page.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        page.addView(Ui.footer(this));
        setContentView(scroll);
    }

    private TextView heading(String name) {
        TextView t = Ui.medium(this, L.t(name), 13, Ui.subtext);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), 0, Ui.dp(this, 6));
        return t;
    }

    private LinearLayout strip(LinearLayout page) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.TOP);
        scroll.addView(row);
        page.addView(scroll);
        return row;
    }

    /** How full the storage is: a ring with a color for each kind of file, and the same colors named below. */
    private View hero() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.round(this, Ui.surface, Ui.line, 22));
        int p = Ui.dp(this, 16);
        card.setPadding(p, p, p, p);
        LinearLayout top = Ui.row(this);
        ring = new Ring(this);
        top.addView(ring, new LinearLayout.LayoutParams(Ui.dp(this, 112), Ui.dp(this, 112)));
        LinearLayout words = Ui.column(this);
        words.setPadding(Ui.dp(this, 16), 0, 0, 0);
        words.addView(Ui.medium(this, L.t("Internal storage"), 12.5f, Ui.subtext));
        FitText big = new FitText(this, 26);
        big.setText(L.f("%s free", Ui.size(free)));
        big.setTextColor(Ui.text);
        big.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        words.addView(big, new LinearLayout.LayoutParams(-1, -2));
        long used = total - free;
        words.addView(Ui.label(this, L.f("%s used", Ui.size(used)) + "  ·  " + Ui.size(total), 12, Ui.subtext));
        TextView more = Ui.medium(this, L.t("Analyze") + "  ›", 13, Ui.accent);
        more.setPadding(0, Ui.dp(this, 8), 0, 0);
        words.addView(more);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);
        LinearLayout line = null;
        for (int i = 0; i <= BAR_KINDS; i++) {
            if (i % 2 == 0) {
                line = Ui.row(this);
                line.setPadding(0, i == 0 ? Ui.dp(this, 12) : Ui.dp(this, 5), 0, 0);
                card.addView(line);
            }
            LinearLayout entry = Ui.row(this);
            View dot = new View(this);
            dot.setBackground(Ui.round(this, shade(i), 0, 3));
            entry.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9)));
            legend[i] = Ui.label(this, L.t(i == BAR_KINDS ? "Other" : NAMES[i]), 11.5f, Ui.subtext);
            legend[i].setSingleLine();
            legend[i].setPadding(Ui.dp(this, 7), 0, Ui.dp(this, 6), 0);
            entry.addView(legend[i], new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(entry, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (line != null && BAR_KINDS % 2 == 0) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        card.setContentDescription(L.t("Storage"));
        Ui.ripple(card, false);
        card.setOnClickListener(v -> Opener.screen(this,
                new Intent(this, AnalyzerActivity.class).putExtra("path", Places.home().getPath())));
        return card;
    }

    private static int shade(int i) { return i == BAR_KINDS ? Ui.alpha(Ui.subtext, 0x99) : Ui.kindColor(KINDS[i]); }

    /** The way to the computer link, where it is easy to find. */
    private View computer() {
        TextView t = Ui.medium(this, L.t("Connect to PC"), 14, Ui.text);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 13), Ui.dp(this, 16), Ui.dp(this, 13));
        android.graphics.drawable.Drawable icon = getDrawable(R.drawable.ic_computer).mutate();
        icon.setTint(Ui.accent);
        icon.setBounds(0, 0, Ui.dp(this, 22), Ui.dp(this, 22));
        t.setCompoundDrawables(icon, null, null, null);
        t.setCompoundDrawablePadding(Ui.dp(this, 14));
        t.setBackground(Ui.round(this, Ui.surface, Ui.line, 10));
        t.setOnClickListener(v -> Opener.screen(this, new Intent(this, LinkActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 8), 0, 0);
        t.setLayoutParams(lp);
        return t;
    }

    private int color(int i) { return KINDS[i] == Index.DOWNLOADS || KINDS[i] == Index.RECENT ? Ui.accent : Ui.kindColor(KINDS[i]); }

    private View tile(int i) {
        int color = color(i);
        LinearLayout tile = Ui.column(this);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 7));
        ImageView icon = new ImageView(this);
        icon.setImageResource(ICONS[i]);
        icon.setColorFilter(color);
        icon.setBackground(Ui.round(this, Ui.alpha(color, 0x24), 0, 10));
        int q = Ui.dp(this, 11);
        icon.setPadding(q, q, q, q);
        tile.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        TextView title = Ui.label(this, L.t(NAMES[i]), 12, Ui.text);
        title.setSingleLine();
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Ui.dp(this, 5), 0, 0);
        counts[i] = Ui.label(this, "…", 10.5f, Ui.subtext);
        counts[i].setSingleLine();
        counts[i].setGravity(Gravity.CENTER);
        tile.addView(title);
        tile.addView(counts[i]);
        tile.setOnClickListener(v -> Opener.screen(this, new Intent(this, CategoryActivity.class)
                .putExtra("category", KINDS[i]).putExtra("title", NAMES[i])));
        return tile;
    }

    /** A picture with a name under it, for the two sideways strips. */
    private ImageView card(LinearLayout strip, String name, int size, View.OnClickListener open) {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        ImageView icon = new ImageView(this);
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, size), Ui.dp(this, size)));
        TextView t = Ui.label(this, name, 11.5f, Ui.text);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        box.addView(t, new LinearLayout.LayoutParams(Ui.dp(this, size), -2));
        box.setOnClickListener(open);
        strip.addView(box);
        return icon;
    }

    @Override protected void onResume() {
        super.onResume();
        folders.removeAllViews();
        for (Places.Place p : Places.list(this)) {
            File f = p.file;
            if (!f.exists()) continue;
            card(folders, p.name, 52, v -> Opener.goTo(this, f.isDirectory() ? "goto" : "reveal", f))
                    .setImageDrawable(FileIcon.of(f, f.isDirectory(), Ui.accent, false));
        }
        io.execute(() -> {
            show(Index.quick(this));
            List<Index.Entry> scanned = Index.scan(this);
            if (scanned != null) show(scanned);
        });
    }

    private void show(List<Index.Entry> all) {
        long[] sizes = new long[BAR_KINDS];
        for (int i = 0; i < KINDS.length; i++) {
            final int at = i;
            List<Index.Entry> list = Index.of(all, KINDS[i]);
            long size = 0;
            for (Index.Entry e : list) size += e.size;
            if (i < BAR_KINDS) sizes[i] = size;
            final String text = list.size() + "  ·  " + Ui.size(size);
            main.post(() -> counts[at].setText(text));
        }
        List<Index.Entry> newest = new ArrayList<>(all);
        Collections.sort(newest, (a, b) -> Long.compare(b.modified, a.modified));
        List<Index.Entry> top = new ArrayList<>();
        for (Index.Entry e : newest) {
            if (top.size() >= 12) break;
            if (e.file.isFile()) top.add(e);
        }
        main.post(() -> {
            ring.set(sizes, total - free, total);
            long known = 0;
            for (int i = 0; i < BAR_KINDS; i++) {
                legend[i].setText(L.t(NAMES[i]) + "  " + Ui.size(sizes[i]));
                known += sizes[i];
            }
            legend[BAR_KINDS].setText(L.t("Other") + "  " + Ui.size(Math.max(0, total - free - known)));
            latest.removeAllViews();
            latestHeading.setVisibility(top.isEmpty() ? View.GONE : View.VISIBLE);
            for (Index.Entry e : top)
                Thumbs.bind(card(latest, e.file.getName(), 62, v -> {
                    if (Ui.isArchive(e.file)) Opener.goTo(this, "extract", e.file);
                    else Opener.open(this, e.file);
                }), e.file, false, e.modified, false);
        });
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    /** Storage as a ring: a color for each category, then everything else in use. */
    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final float[] parts = new float[BAR_KINDS + 1];
        private float shown, full;
        private boolean animated;

        Ring(Context c) { super(c); }

        void set(long[] sizes, long used, long total) {
            if (total <= 0) return;
            long known = 0;
            for (int i = 0; i < sizes.length; i++) {
                parts[i] = sizes[i] / (float) total;
                known += sizes[i];
            }
            parts[BAR_KINDS] = Math.max(0, used - known) / (float) total;
            full = used / (float) total;
            if (!animated && Ui.animations(getContext())) {
                android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
                a.setDuration(600);
                a.setInterpolator(new DecelerateInterpolator(2f));
                a.addUpdateListener(v -> { shown = (float) v.getAnimatedValue(); invalidate(); });
                a.start();
            } else shown = 1;
            animated = true;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float thick = Ui.dp(getContext(), 13);
            box.set(thick / 2, thick / 2, getWidth() - thick / 2, getHeight() - thick / 2);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thick);
            paint.setColor(Ui.raised);
            canvas.drawArc(box, 0, 360, false, paint);
            float from = -90;
            for (int i = 0; i < parts.length; i++) {
                float sweep = parts[i] * 360 * shown;
                paint.setColor(shade(i));
                if (sweep > 0) canvas.drawArc(box, from, Math.max(0.6f, sweep - 1f), false, paint);
                from += sweep;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.text);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
            paint.setTextSize(Ui.dp(getContext(), 21));
            canvas.drawText(Math.round(full * 100) + "%", getWidth() / 2f, getHeight() / 2f + Ui.dp(getContext(), 7), paint);
            paint.setFakeBoldText(false);
        }
    }
}
