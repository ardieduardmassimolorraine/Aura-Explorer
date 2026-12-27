package com.atlascompany.aura;

import android.app.PendingIntent;
import android.content.Intent;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.List;

/** Keeps music playing in the background, with controls in the notification. */
public class AudioService extends MediaSessionService {
    private MediaSession session;
    /** True while the service exists, so the main screen only connects when there may be music. */
    static boolean active;

    @Override public void onCreate() {
        super.onCreate();
        active = true;
        ExoPlayer player = new ExoPlayer.Builder(this)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                .setHandleAudioBecomingNoisy(true).build();
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, AudioActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaSession.Builder(this, player).setSessionActivity(open).setCallback(new MediaSession.Callback() {
            @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(MediaSession s,
                    MediaSession.ControllerInfo controller, List<MediaItem> items) {
                List<MediaItem> out = new ArrayList<>();
                for (MediaItem m : items) out.add(m.buildUpon().setUri(m.requestMetadata.mediaUri).build());
                return Futures.immediateFuture(out);
            }
        }).build();
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo info) { return session; }

    @Override public void onTaskRemoved(Intent root) {
        if (session != null && !session.getPlayer().getPlayWhenReady()) stopSelf();
    }

    @Override public void onDestroy() {
        active = false;
        if (session != null) {
            session.getPlayer().release();
            session.release();
            session = null;
        }
        super.onDestroy();
    }
}
