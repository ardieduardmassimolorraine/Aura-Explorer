package com.atlascompany.aura;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Built-in video player: previous and next move through the folder, position is remembered. */
public class VideoActivity extends Activity {
    private ExoPlayer player;
    private List<File> files;

    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        File start = new File(getIntent().getStringExtra("path"));
        files = Opener.siblings(start);
        int index = Math.max(0, files.indexOf(start));

        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true).build();
        PlayerView view = new PlayerView(this);
        view.setBackgroundColor(0xFF000000);
        view.setPlayer(player);
        view.setShowSubtitleButton(true);
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> fullscreen(visibility != View.VISIBLE));
        setContentView(new VideoGestures(this, view, player));
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);

        List<MediaItem> items = new ArrayList<>();
        for (File f : files) items.add(MediaItem.fromUri(Uri.fromFile(f)));
        player.setMediaItems(items, index, Ui.prefs(this).getLong("pos_" + start.getPath(), 0));
        player.addListener(new Player.Listener() {
            @Override public void onPlayerError(PlaybackException error) {
                Toast.makeText(VideoActivity.this, L.t("Cannot play this file"), Toast.LENGTH_LONG).show();
                Opener.external(VideoActivity.this, files.get(player.getCurrentMediaItemIndex()));
            }
        });
        player.prepare();
        player.play();
    }

    private void fullscreen(boolean on) {
        getWindow().getDecorView().setSystemUiVisibility(on ? View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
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
        if (player != null) player.release();
        super.onDestroy();
    }
}
