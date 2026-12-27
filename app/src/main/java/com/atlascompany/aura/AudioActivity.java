package com.atlascompany.aura;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Music player screen: cover, controls and the queue of the folder. */
public class AudioActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private ListenableFuture<MediaController> future;
    private MediaController player;
    private ImageView art, playButton, shuffle, repeat;
    private TextView name, artist, elapsed, total;
    private SeekBar seek;
    private RecyclerView queue;
    private final Adapter adapter = new Adapter();
    private boolean dragging;
    private String pending;
    private TextView count;
    private int shown = -1;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        pending = state == null ? getIntent().getStringExtra("path") : null;

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.bg);
        root.addView(Ui.header(this, "AUDIO"));

        art = new ImageView(this);
        art.setBackground(Ui.round(this, Ui.alpha(Ui.accent, 0x22), Ui.alpha(Ui.accent, 0x88), 28));
        art.setClipToOutline(true);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(this, 172), Ui.dp(this, 172));
        alp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(art, alp);

        name = Ui.medium(this, "", 18, Ui.text);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        name.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), 0);
        root.addView(name);
        artist = Ui.label(this, "", 13, Ui.subtext);
        artist.setGravity(Gravity.CENTER);
        artist.setSingleLine();
        root.addView(artist);

        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(Ui.accent));
        seek.setThumbTintList(ColorStateList.valueOf(Ui.accent));
        seek.setPadding(Ui.dp(this, 24), Ui.dp(this, 14), Ui.dp(this, 24), Ui.dp(this, 4));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) elapsed.setText(time(p)); }
            public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (player != null) player.seekTo(s.getProgress());
            }
        });
        root.addView(seek);
        LinearLayout times = Ui.row(this);
        times.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 24), 0);
        elapsed = Ui.label(this, "0:00", 11, Ui.subtext);
        total = Ui.label(this, "0:00", 11, Ui.subtext);
        total.setGravity(Gravity.END);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(total, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(times);

        LinearLayout controls = Ui.row(this);
        controls.setGravity(Gravity.CENTER);
        shuffle = Ui.iconButton(this, R.drawable.ic_shuffle, "Shuffle", v -> {
            if (player != null) player.setShuffleModeEnabled(!player.getShuffleModeEnabled());
        });
        ImageView previous = Ui.iconButton(this, R.drawable.ic_previous, "Previous", v -> { if (player != null) player.seekToPrevious(); });
        playButton = Ui.iconButton(this, R.drawable.ic_play, "Play", v -> {
            if (player == null) return;
            if (player.isPlaying()) player.pause();
            else {
                if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0, 0);
                player.play();
            }
        });
        playButton.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 64)));
        playButton.setBackground(Ui.round(this, Ui.accent, 0, 32));
        playButton.setColorFilter(0xFFFFFFFF);
        ImageView next = Ui.iconButton(this, R.drawable.ic_next, "Next", v -> { if (player != null) player.seekToNext(); });
        repeat = Ui.iconButton(this, R.drawable.ic_repeat, "Repeat", v -> {
            if (player != null) player.setRepeatMode((player.getRepeatMode() + 1) % 3);
        });
        controls.addView(shuffle);
        controls.addView(previous);
        controls.addView(playButton);
        controls.addView(next);
        controls.addView(repeat);
        root.addView(controls);

        LinearLayout head = Ui.row(this);
        TextView heading = Ui.medium(this, L.t("Queue"), 13, Ui.accent);
        heading.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 6));
        head.addView(heading);
        count = Ui.label(this, "", 12, Ui.subtext);
        count.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        head.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView find = Ui.medium(this, L.t("Show playing"), 12.5f, Ui.accent);
        find.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 6));
        find.setOnClickListener(v -> showPlaying());
        head.addView(find);
        root.addView(head);
        root.addView(Ui.divider(this));
        queue = new RecyclerView(this);
        queue.setLayoutManager(new LinearLayoutManager(this));
        queue.setAdapter(adapter);
        root.addView(queue, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Ui.footer(this));
        setContentView(root);

        future = new MediaController.Builder(this, new SessionToken(this, new ComponentName(this, AudioService.class))).buildAsync();
        future.addListener(this::connected, ContextCompat.getMainExecutor(this));
    }

    private void connected() {
        if (isDestroyed() || future.isCancelled()) return;
        try {
            player = future.get();
        } catch (Exception e) {
            name.setText(L.t("Cannot play this file"));
            return;
        }
        if (pending != null) load(new File(pending));
        pending = null;
        player.addListener(new Player.Listener() {
            @Override public void onEvents(Player p, Player.Events events) { refresh(); }
        });
        refresh();
        tick();
    }

    private void load(File start) {
        List<File> files = Opener.siblings(start);
        List<MediaItem> items = new ArrayList<>();
        for (File f : files) {
            Uri uri = Uri.fromFile(f);
            items.add(new MediaItem.Builder().setMediaId(f.getPath())
                    .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
                    .build());
        }
        player.setMediaItems(items, Math.max(0, files.indexOf(start)), 0);
        player.prepare();
        player.play();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String path = intent.getStringExtra("path");
        if (path != null && player != null) load(new File(path));
    }

    private void refresh() {
        MediaItem item = player.getCurrentMediaItem();
        MediaMetadata m = player.getMediaMetadata();
        String file = item == null ? "" : new File(item.mediaId).getName();
        name.setText(m.title != null ? m.title : file);
        artist.setText(m.artist != null ? m.artist : "");
        if (m.artworkData != null) {
            art.setPadding(0, 0, 0, 0);
            art.setColorFilter(null);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setImageBitmap(BitmapFactory.decodeByteArray(m.artworkData, 0, m.artworkData.length));
        } else {
            int p = Ui.dp(this, 48);
            art.setPadding(p, p, p, p);
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
            art.setImageResource(R.drawable.ic_audio);
            art.setColorFilter(Ui.accent);
        }
        playButton.setImageResource(player.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
        shuffle.setColorFilter(player.getShuffleModeEnabled() ? Ui.accent : Ui.subtext);
        repeat.setColorFilter(player.getRepeatMode() == Player.REPEAT_MODE_OFF ? Ui.subtext : Ui.accent);
        repeat.setImageResource(player.getRepeatMode() == Player.REPEAT_MODE_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        adapter.notifyDataSetChanged();
        int at = player.getCurrentMediaItemIndex();
        count.setText(player.getMediaItemCount() == 0 ? "" : (at + 1) + " / " + player.getMediaItemCount());
        // The list follows the music: song 100 of a thousand opens at song 100.
        if (at != shown && player.getMediaItemCount() > 0) {
            shown = at;
            showPlaying();
        }
    }

    private void showPlaying() {
        if (player == null || player.getMediaItemCount() == 0) return;
        ((LinearLayoutManager) queue.getLayoutManager()).scrollToPositionWithOffset(player.getCurrentMediaItemIndex(),
                Ui.dp(this, 44));
    }

    private void tick() {
        main.removeCallbacksAndMessages(null);
        if (player == null) return;
        long length = Math.max(0, player.getDuration()), position = Math.max(0, player.getCurrentPosition());
        seek.setMax((int) length);
        total.setText(time(length));
        if (!dragging) {
            seek.setProgress((int) position);
            elapsed.setText(time(position));
        }
        main.postDelayed(this::tick, 500);
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            TextView t = Ui.label(AudioActivity.this, "", 14, Ui.text);
            t.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            int p = Ui.dp(AudioActivity.this, 13);
            t.setPadding(Ui.dp(AudioActivity.this, 18), p, Ui.dp(AudioActivity.this, 18), p);
            Ui.ripple(t, false);
            return new RecyclerView.ViewHolder(t) { };
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int position) {
            TextView t = (TextView) h.itemView;
            MediaItem item = player.getMediaItemAt(position);
            boolean on = position == player.getCurrentMediaItemIndex();
            t.setText((position + 1) + ".  " + new File(item.mediaId).getName());
            t.setTextColor(on ? Ui.accent : Ui.text);
            t.setBackgroundColor(on ? Ui.alpha(Ui.accent, 0x22) : 0);
            t.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p < 0) return;
                player.seekTo(p, 0);
                player.play();
            });
        }

        @Override public int getItemCount() { return player == null ? 0 : player.getMediaItemCount(); }
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        MediaController.releaseFuture(future);
        player = null;
        super.onDestroy();
    }
}
