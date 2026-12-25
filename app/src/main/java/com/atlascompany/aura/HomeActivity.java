package com.atlascompany.aura;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The dashboard: how full the phone is, every category, and pinned places. */
public class HomeActivity extends Activity {
    private static final int[] KINDS = {Ui.IMAGE, Ui.VIDEO, Ui.AUDIO, Ui.DOC, Ui.ARCHIVE, Ui.APK, Index.DOWNLOADS, Index.RECENT};
    private static final String[] NAMES = {"Images", "Videos", "Audio", "Documents", "Archives", "Apps (APK)", "Downloads", "Recent"};
    private static final int[] ICONS = {R.drawable.ic_image, R.drawable.ic_video, R.drawable.ic_audio, R.drawable.ic_text,
            R.drawable.ic_archive, R.drawable.ic_apk, R.drawable.ic_down, R.drawable.ic_refresh};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView[] counts = new TextView[KINDS.length];
    private LinearLayout pins;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, "AURA"));

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = Ui.column(this);
        page.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 16));
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        File home = Places.home();
        long all = home.getTotalSpace(), free = home.getFreeSpace();
        Ring ring = new Ring(this, all == 0 ? 0 : (all - free) / (float) all);
        ring.setOnClickListener(v -> Opener.screen(this, new Intent(this, AnalyzerActivity.class).putExtra("path", home.getPath())));
        ring.setContentDescription(L.t("Storage"));
        page.addView(ring, new LinearLayout.LayoutParams(-1, Ui.dp(this, 190)));
        TextView space = Ui.label(this, L.f("%s free of %s", Ui.size(free), Ui.size(all)), 13, Ui.subtext);
        space.setGravity(Gravity.CENTER);
        space.setPadding(0, 0, 0, Ui.dp(this, 14));
        page.addView(space);

        LinearLayout line = null;
        for (int i = 0; i < KINDS.length; i++) {
            if (i % 2 == 0) {
                line = Ui.row(this);
                page.addView(line);
            }
            View tile = tile(i);
            line.addView(tile, tileParams());
            if (Ui.animations(this)) Ui.rise(tile, i * 2);
        }

        pins = Ui.column(this);
        page.addView(pins);
        root.addView(Ui.footer(this));
        setContentView(root);
    }

    private LinearLayout.LayoutParams tileParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        int m = Ui.dp(this, 4);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private View tile(int i) {
        int color = KINDS[i] >= 100 ? Ui.accent : Ui.kindColor(KINDS[i]);
        LinearLayout tile = Ui.row(this);
        int p = Ui.dp(this, 12);
        tile.setPadding(p, p, p, p);
        tile.setBackground(Ui.round(this, Ui.surface, 0, 14));
        Ui.ripple(tile, false);
        Ui.bounce(tile);
        ImageView icon = new ImageView(this);
        icon.setImageResource(ICONS[i]);
        icon.setColorFilter(color);
        icon.setBackground(Ui.round(this, Ui.alpha(color, 0x26), 0, 12));
        int q = Ui.dp(this, 8);
        icon.setPadding(q, q, q, q);
        tile.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        LinearLayout texts = Ui.column(this);
        texts.setPadding(Ui.dp(this, 10), 0, 0, 0);
        TextView title = Ui.medium(this, L.t(NAMES[i]), 14, Ui.text);
        title.setSingleLine();
        counts[i] = Ui.label(this, "…", 11, Ui.subtext);
        counts[i].setSingleLine();
        texts.addView(title);
        texts.addView(counts[i]);
        tile.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        tile.setOnClickListener(v -> Opener.screen(this, new Intent(this, CategoryActivity.class)
                .putExtra("category", KINDS[i]).putExtra("title", NAMES[i])));
        return tile;
    }

    @Override protected void onResume() {
        super.onResume();
        io.execute(() -> {
            count(Index.quick(this));
            List<Index.Entry> scanned = Index.scan(this);
            if (scanned != null) count(scanned);
        });
        pins.removeAllViews();
        List<String> saved = Places.pins(this);
        if (saved.isEmpty()) return;
        TextView heading = Ui.medium(this, L.t("Pinned"), 13, Ui.accent);
        heading.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), 0, Ui.dp(this, 6));
        pins.addView(heading);
        for (String path : saved) {
            File f = new File(path);
            if (!f.exists()) continue;
            TextView t = Ui.label(this, "★  " + f.getName(), 14, Ui.text);
            t.setSingleLine();
            t.setPadding(Ui.dp(this, 14), Ui.dp(this, 13), Ui.dp(this, 14), Ui.dp(this, 13));
            t.setBackground(Ui.round(this, Ui.surface, 0, 12));
            Ui.ripple(t, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(Ui.dp(this, 4), Ui.dp(this, 3), Ui.dp(this, 4), Ui.dp(this, 3));
            t.setOnClickListener(v -> Opener.goTo(this, f.isDirectory() ? "goto" : "reveal", f));
            pins.addView(t, lp);
        }
    }

    private void count(List<Index.Entry> all) {
        for (int i = 0; i < KINDS.length; i++) {
            final int at = i;
            List<Index.Entry> list = Index.of(all, KINDS[i]);
            long size = 0;
            for (Index.Entry e : list) size += e.size;
            final String text = list.size() + "  ·  " + Ui.size(size);
            main.post(() -> counts[at].setText(text));
        }
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    /** Glowing storage ring that sweeps in when the dashboard opens. */
    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float used;
        private float shown;

        Ring(Context c, float used) {
            super(c);
            this.used = used;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            if (Ui.animations(c)) {
                android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, used);
                a.setDuration(800);
                a.setInterpolator(new DecelerateInterpolator(2f));
                a.addUpdateListener(v -> { shown = (float) v.getAnimatedValue(); invalidate(); });
                a.start();
            } else shown = used;
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight()) - Ui.dp(getContext(), 40);
            RectF r = new RectF((getWidth() - size) / 2f, (getHeight() - size) / 2f, (getWidth() + size) / 2f, (getHeight() + size) / 2f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Ui.dp(getContext(), 14));
            paint.setMaskFilter(null);
            paint.setColor(Ui.line);
            canvas.drawArc(r, 0, 360, false, paint);
            paint.setColor(Ui.alpha(Ui.accent, 0x99));
            paint.setMaskFilter(new BlurMaskFilter(Ui.dp(getContext(), 10), BlurMaskFilter.Blur.NORMAL));
            canvas.drawArc(r, -90, 360 * shown, false, paint);
            paint.setMaskFilter(null);
            paint.setColor(Ui.accent);
            canvas.drawArc(r, -90, 360 * shown, false, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            paint.setColor(Ui.text);
            paint.setTextSize(Ui.dp(getContext(), 40));
            canvas.drawText(Math.round(shown * 100) + "%", getWidth() / 2f, getHeight() / 2f + Ui.dp(getContext(), 14), paint);
        }
    }
}
