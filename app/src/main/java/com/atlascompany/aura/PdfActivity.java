package com.atlascompany.aura;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** PDF reader using the renderer built into Android. */
public class PdfActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private PdfRenderer pdf;
    private ParcelFileDescriptor descriptor;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        File file = new File(getIntent().getStringExtra("path"));
        try {
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            pdf = new PdfRenderer(descriptor);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Cannot show this file"), Toast.LENGTH_LONG).show();
            Opener.external(this, file);
            finish();
            return;
        }
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.iconButton(this, R.drawable.ic_up, "Back", v -> finish()));
        TextView name = Ui.label(this, file.getName() + "  ·  " + pdf.getPageCount(), 15, Ui.text);
        name.setSingleLine();
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Ui.iconButton(this, R.drawable.ic_share, "Share", v -> Opener.share(this, Collections.singletonList(file))));
        root.addView(bar);
        RecyclerView list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(new Pages());
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);
    }

    private final class Pages extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            ImageView v = new ImageView(PdfActivity.this);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
            lp.setMargins(0, 0, 0, Ui.dp(PdfActivity.this, 8));
            v.setLayoutParams(lp);
            v.setAdjustViewBounds(true);
            v.setMinimumHeight(Ui.dp(PdfActivity.this, 420));
            v.setBackgroundColor(0xFFFFFFFF);
            return new RecyclerView.ViewHolder(v) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) {
            ImageView v = (ImageView) h.itemView;
            v.setTag(position);
            v.setImageBitmap(null);
            int width = getResources().getDisplayMetrics().widthPixels;
            io.execute(() -> {
                if (!Integer.valueOf(position).equals(v.getTag())) return;
                try (PdfRenderer.Page page = pdf.openPage(position)) {
                    int height = (int) (width * (long) page.getHeight() / page.getWidth());
                    Bitmap b = Bitmap.createBitmap(width, Math.min(height, width * 4), Bitmap.Config.ARGB_8888);
                    b.eraseColor(0xFFFFFFFF);
                    page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    main.post(() -> { if (Integer.valueOf(position).equals(v.getTag())) v.setImageBitmap(b); });
                } catch (Exception | OutOfMemoryError ignored) { }
            });
        }

        @Override public int getItemCount() { return pdf.getPageCount(); }
    }

    @Override protected void onDestroy() {
        io.execute(() -> {
            try {
                if (pdf != null) pdf.close();
                if (descriptor != null) descriptor.close();
            } catch (Exception ignored) { }
        });
        io.shutdown();
        super.onDestroy();
    }
}
