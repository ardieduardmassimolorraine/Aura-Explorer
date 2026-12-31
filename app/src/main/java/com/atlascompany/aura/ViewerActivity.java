package com.atlascompany.aura;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full screen image viewer: swipe between pictures, pinch or double tap to zoom. */
public class ViewerActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private List<File> files;
    private ViewPager2 pager;
    private LinearLayout bar;
    private TextView name;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        File start = new File(getIntent().getStringExtra("path"));
        files = Opener.siblings(start);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        pager = new ViewPager2(this);
        pager.setAdapter(new Pages());
        root.addView(pager);

        bar = Ui.row(this);
        bar.setBackgroundColor(0x99000000);
        android.widget.ImageView back = Ui.iconButton(this, R.drawable.ic_up, "Back", v -> finish());
        back.setColorFilter(0xFFFFFFFF);
        bar.addView(back);
        name = Ui.label(this, "", 14, 0xFFFFFFFF);
        name.setSingleLine();
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageView about = Ui.iconButton(this, R.drawable.ic_info, "Details", v -> Details.show(this, current()));
        about.setColorFilter(0xFFFFFFFF);
        bar.addView(about);
        android.widget.ImageView open = Ui.iconButton(this, R.drawable.ic_file, "Open with…", v -> Opener.external(this, current()));
        open.setColorFilter(0xFFFFFFFF);
        bar.addView(open);
        android.widget.ImageView share = Ui.iconButton(this, R.drawable.ic_share, "Share", v -> Opener.share(this, Collections.singletonList(current())));
        share.setColorFilter(0xFFFFFFFF);
        bar.addView(share);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2));
        setContentView(root);

        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) { label(position); }
        });
        pager.setCurrentItem(Math.max(0, files.indexOf(start)), false);
        label(pager.getCurrentItem());
    }

    private File current() { return files.get(pager.getCurrentItem()); }

    private void label(int i) {
        name.setText((i + 1) + "/" + files.size() + "   " + files.get(i).getName());
    }

    private void toggleBar() {
        bar.setVisibility(bar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    private Drawable decode(File f) {
        int max = Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 2;
        try {
            if (Ui.ext(f).equals("psd")) return new BitmapDrawable(getResources(), Images.decode(f, Math.min(max, 4096)));
            if (Build.VERSION.SDK_INT >= 28) {
                return ImageDecoder.decodeDrawable(ImageDecoder.createSource(f), (decoder, info, source) -> {
                    int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    if (big > max) decoder.setTargetSampleSize((int) Math.ceil(big / (double) max));
                });
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            o.inSampleSize = Math.max(1, (int) Math.ceil(Math.max(o.outWidth, o.outHeight) / (double) max));
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            return b == null ? null : new BitmapDrawable(getResources(), b);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    private final class Zoom extends FrameLayout {
        final ImageView image;
        final TextView error;
        private float scale = 1f;
        private final ScaleGestureDetector pinch;
        private final GestureDetector taps;

        Zoom() {
            super(ViewerActivity.this);
            image = new ImageView(ViewerActivity.this);
            addView(image, new FrameLayout.LayoutParams(-1, -1));
            error = Ui.label(ViewerActivity.this, "", 14, 0xFFBBBBBB);
            error.setGravity(android.view.Gravity.CENTER);
            addView(error, new FrameLayout.LayoutParams(-1, -1));
            pinch = new ScaleGestureDetector(ViewerActivity.this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    zoom(scale * d.getScaleFactor());
                    return true;
                }
            });
            taps = new GestureDetector(ViewerActivity.this, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onSingleTapConfirmed(MotionEvent e) { toggleBar(); return true; }
                @Override public boolean onDoubleTap(MotionEvent e) { zoom(scale > 1.05f ? 1f : 2.8f); return true; }
                @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    if (scale <= 1.01f) return false;
                    move(image.getTranslationX() - dx, image.getTranslationY() - dy);
                    return true;
                }
            });
        }

        void zoom(float s) {
            scale = Math.max(1f, Math.min(6f, s));
            image.setScaleX(scale);
            image.setScaleY(scale);
            move(image.getTranslationX(), image.getTranslationY());
        }

        private void move(float x, float y) {
            float mx = getWidth() * (scale - 1) / 2, my = getHeight() * (scale - 1) / 2;
            image.setTranslationX(Math.max(-mx, Math.min(mx, x)));
            image.setTranslationY(Math.max(-my, Math.min(my, y)));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            // While zoomed or pinching, the gesture belongs to the picture, not the pager.
            getParent().requestDisallowInterceptTouchEvent(e.getPointerCount() > 1 || scale > 1.01f);
            pinch.onTouchEvent(e);
            taps.onTouchEvent(e);
            return true;
        }
    }

    private final class Pages extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            Zoom z = new Zoom();
            z.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new RecyclerView.ViewHolder(z) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) {
            Zoom z = (Zoom) h.itemView;
            File f = files.get(position);
            z.setTag(f);
            z.zoom(1f);
            z.image.setImageDrawable(null);
            z.error.setText("");
            io.execute(() -> {
                if (z.getTag() != f) return;
                Drawable d = decode(f);
                main.post(() -> {
                    if (z.getTag() != f) return;
                    if (d == null) z.error.setText(L.t("Cannot show this file"));
                    z.image.setImageDrawable(d);
                    if (Build.VERSION.SDK_INT >= 28 && d instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) d).start();
                });
            });
        }

        @Override public int getItemCount() { return files.size(); }
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}
