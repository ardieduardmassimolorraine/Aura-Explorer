package com.atlascompany.aura;

import android.app.Activity;
import android.net.Uri;
import android.app.PictureInPictureParams;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.ui.AspectRatioFrameLayout;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.ui.PlayerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Built-in video player: previous and next move through the folder, position is remembered. */
public class VideoActivity extends Activity {
    private ExoPlayer player;
    private List<File> files;
    private PlayerView view;
    private VideoGestures gestures;
    private LinearLayout top;
    private TextView name, speedButton, shapeButton, unlock;
    private float speed = 1f;
    /** Set when the video stays on another device and is streamed from there. */
    private String device;
    private RemoteSource.Factory stream;
    private TextView waiting;
    private long since;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int shape;
    private boolean locked;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        File start = new File(getIntent().getStringExtra("path"));
        if (Remote.is(start)) {
            Remote folder = Remote.of(start.getParentFile());
            start = folder.child(start.getName(), false);
            device = folder.device;
            files = new ArrayList<>(Collections.singletonList(start));
        } else files = Opener.siblings(start);
        int index = Math.max(0, files.indexOf(start));

        ExoPlayer.Builder builder = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000);
        if (device != null) {
            stream = new RemoteSource.Factory();
            builder.setMediaSourceFactory(new DefaultMediaSourceFactory(stream).setLoadErrorHandlingPolicy(patient()))
                    // Plenty ahead and some behind, so a short cut in the Wi-Fi is not seen.
                    .setLoadControl(new DefaultLoadControl.Builder()
                            .setBufferDurationsMs(30_000, 120_000, 800, 2000)
                            .setBackBuffer(20_000, true)
                            .setTargetBufferBytes(48 * 1024 * 1024)
                            .build());
        }
        player = builder.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true).build();
        // Jumping goes to the nearest complete picture, which is immediate even in heavy files.
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
        view = new PlayerView(this);
        view.setBackgroundColor(0xFF000000);
        view.setPlayer(player);
        view.setShowSubtitleButton(true);
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            fullscreen(visibility != View.VISIBLE);
            if (top != null) top.setVisibility(visibility);
        });
        gestures = new VideoGestures(this, view, player);
        FrameLayout root = new FrameLayout(this);
        root.addView(gestures, new FrameLayout.LayoutParams(-1, -1));
        buildControls(root);
        setContentView(root);
        getWindow().setStatusBarColor(0x99000000);
        getWindow().setNavigationBarColor(0x99000000);
        fullscreen(false);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            // The bars lie over the video, so only the controls move out of their way.
            top.setPadding(Ui.dp(this, 4) + insets.getSystemWindowInsetLeft(), Ui.dp(this, 6) + insets.getSystemWindowInsetTop(),
                    Ui.dp(this, 4) + insets.getSystemWindowInsetRight(), Ui.dp(this, 6));
            int controls = getResources().getIdentifier("exo_controller", "id", getPackageName());
            View c = controls == 0 ? null : view.findViewById(controls);
            if (c != null) c.setPadding(insets.getSystemWindowInsetLeft(), 0,
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);

        player.setMediaItems(items(files), index, Ui.prefs(this).getLong("pos_" + start.getPath(), 0));
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem item, int reason) { title(); }

            @Override public void onPlayerError(PlaybackException error) {
                Toast.makeText(VideoActivity.this, L.t("Cannot play this file"), Toast.LENGTH_LONG).show();
                if (device != null) return;
                Opener.external(VideoActivity.this, files.get(player.getCurrentMediaItemIndex()));
            }
        });
        player.prepare();
        player.play();
        title();
        if (device != null) {
            buildWaiting(root);
            watch();
            neighbours((Remote) start);
        }
    }

    private List<MediaItem> items(List<File> of) {
        List<MediaItem> items = new ArrayList<>();
        for (File f : of) items.add(MediaItem.fromUri(f instanceof Remote ? RemoteSource.uri((Remote) f) : Uri.fromFile(f)));
        return items;
    }

    /** A cut connection is waited out, however long; only a refusal is an error. */
    private static LoadErrorHandlingPolicy patient() {
        return new DefaultLoadErrorHandlingPolicy() {
            @Override public int getMinimumLoadableRetryCount(int type) { return Integer.MAX_VALUE; }

            @Override public long getRetryDelayMsFor(LoadErrorInfo info) {
                long usual = super.getRetryDelayMsFor(info);
                return usual == C.TIME_UNSET ? usual : 1500;
            }
        };
    }

    private void buildWaiting(FrameLayout root) {
        waiting = Ui.medium(this, "", 14, 0xFFFFFFFF);
        waiting.setBackground(Ui.round(this, 0xCC000000, 0, 12));
        waiting.setPadding(Ui.dp(this, 18), Ui.dp(this, 11), Ui.dp(this, 18), Ui.dp(this, 11));
        waiting.setGravity(Gravity.CENTER);
        waiting.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Ui.dp(this, 96);
        root.addView(waiting, lp);
    }

    /** Says why the picture has stopped, while it has. */
    private void watch() {
        boolean stopped = player.getPlaybackState() == Player.STATE_BUFFERING;
        if (!stopped) since = 0;
        else if (since == 0) since = SystemClock.elapsedRealtime();
        // A short pause after a jump needs no words; a lost or slow line does.
        boolean say = stopped && (!Devices.connected(device) || SystemClock.elapsedRealtime() - since > 4000);
        if (say) waiting.setText(L.t(Devices.connected(device) ? "Loading…" : "No connection. It continues when the network is back."));
        waiting.setVisibility(say ? View.VISIBLE : View.GONE);
        main.postDelayed(this::watch, 500);
    }

    /** The other videos of the folder join the list once it arrives, without stopping this one. */
    private void neighbours(Remote start) {
        new Thread(() -> {
            List<File> all = Opener.siblings(start);
            main.post(() -> {
                int at = all.indexOf(start);
                if (isDestroyed() || at < 0 || all.size() < 2) return;
                files = all;
                player.addMediaItems(0, items(all.subList(0, at)));
                player.addMediaItems(items(all.subList(at + 1, all.size())));
            });
        }).start();
    }

    private void title() {
        name.setText(files.get(player.getCurrentMediaItemIndex()).getName());
    }

    /** Back, name, speed, picture shape, rotation, lock and a floating window. */
    private void buildControls(FrameLayout root) {
        top = Ui.row(this);
        top.setBackgroundColor(0x99000000);
        top.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        top.addView(white(Ui.iconButton(this, R.drawable.ic_back, "Back", v -> finish())));
        name = Ui.label(this, "", 13.5f, 0xFFFFFFFF);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        speedButton = word("1x", v -> {
            float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
            Sheet s = new Sheet(this, L.t("Speed"));
            for (float option : speeds) s.choice(speedName(option), option == speed, () -> {
                speed = option;
                player.setPlaybackSpeed(option);
                speedButton.setText(speedName(option));
            });
            s.show();
        });
        top.addView(speedButton);
        shapeButton = word(L.t("Fit"), v -> {
            int[] modes = {AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    AspectRatioFrameLayout.RESIZE_MODE_FILL};
            String[] names = {"Fit", "Crop", "Stretch"};
            shape = (shape + 1) % 3;
            view.setResizeMode(modes[shape]);
            shapeButton.setText(L.t(names[shape]));
        });
        top.addView(shapeButton);
        top.addView(word("ⓘ", v -> Details.show(this, files.get(player.getCurrentMediaItemIndex()))));
        top.addView(word("⟳", v -> {
            boolean lying = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            setRequestedOrientation(lying ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }));
        top.addView(word("🔒\uFE0E", v -> lock(true)));
        if (Build.VERSION.SDK_INT >= 26 && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
            top.addView(word("⧉", v -> {
                view.hideController();
                enterPictureInPictureMode(new PictureInPictureParams.Builder().build());
            }));
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        unlock = Ui.medium(this, L.t("Unlock"), 14, 0xFFFFFFFF);
        unlock.setBackground(Ui.round(this, 0x99000000, 0x55FFFFFF, 24));
        unlock.setPadding(Ui.dp(this, 22), Ui.dp(this, 11), Ui.dp(this, 22), Ui.dp(this, 11));
        unlock.setOnClickListener(v -> lock(false));
        unlock.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.dp(this, 36);
        root.addView(unlock, lp);
    }

    private static String speedName(float s) {
        return (s == Math.round(s) ? String.valueOf(Math.round(s)) : String.valueOf(s)) + "x";
    }

    private ImageView white(ImageView v) {
        v.setColorFilter(0xFFFFFFFF);
        return v;
    }

    private TextView word(String text, View.OnClickListener action) {
        TextView t = Ui.medium(this, text, 14, 0xFFFFFFFF);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(Ui.dp(this, 40));
        t.setPadding(Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10));
        Ui.ripple(t, true);
        t.setOnClickListener(action);
        return t;
    }

    /** While locked, touches do nothing but the unlock button. */
    private void lock(boolean on) {
        locked = on;
        gestures.locked = on;
        view.setUseController(!on);
        unlock.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            top.setVisibility(View.GONE);
            fullscreen(true);
        } else view.showController();
    }

    @Override public void onPictureInPictureModeChanged(boolean small, Configuration config) {
        super.onPictureInPictureModeChanged(small, config);
        view.setUseController(!small && !locked);
        if (small) top.setVisibility(View.GONE);
    }

    @Override public void onBackPressed() {
        if (locked) lock(false);
        else super.onBackPressed();
    }

    private void fullscreen(boolean on) {
        int stable = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        getWindow().getDecorView().setSystemUiVisibility(on ? stable | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : stable);
    }

    @Override protected void onStop() {
        if (player != null) {
            File f = files.get(player.getCurrentMediaItemIndex());
            long position = player.getCurrentPosition(), length = player.getDuration();
            // Start over next time if it was watched to the end.
            if (length > 0 && position > length - 5000) position = 0;
            Ui.prefs(this).edit().putLong("pos_" + f.getPath(), position).apply();
            player.pause();
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (stream != null) stream.close();
        if (player != null) player.release();
        super.onDestroy();
    }
}
