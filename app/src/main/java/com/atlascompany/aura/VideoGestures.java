package com.atlascompany.aura;

import android.app.Activity;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.Player;

/**
 * Over the video: slide up or down on the left half for brightness, on the right half for volume,
 * and sideways to move through the film. A tap still shows the controls.
 */
final class VideoGestures extends FrameLayout {
    private static final int NONE = 0, BRIGHTNESS = 1, VOLUME = 2, SEEK = 3, HOLD = 4;

    private final Activity activity;
    private final Player player;
    private final AudioManager audio;
    private final TextView badge;
    private final int slop;
    private final Runnable hide;
    private float downX, downY, startValue;
    private long startPosition, seekTo;
    private final Runnable hold = this::faster;
    private float speedBefore;
    private int mode;
    private boolean ignored, doubling;
    private long tapAt;
    private float tapX;
    /** Set while the screen is locked. */
    boolean locked;

    VideoGestures(Activity activity, View video, Player player) {
        super(activity);
        this.activity = activity;
        this.player = player;
        audio = (AudioManager) activity.getSystemService(Activity.AUDIO_SERVICE);
        slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        addView(video, new LayoutParams(-1, -1));
        badge = Ui.medium(activity, "", 16, 0xFFFFFFFF);
        badge.setBackground(Ui.round(activity, 0xB0000000, 0, 10));
        int p = Ui.dp(activity, 16);
        badge.setPadding(p, p / 2, p, p / 2);
        badge.setVisibility(GONE);
        addView(badge, new LayoutParams(-2, -2, Gravity.CENTER));
        hide = () -> badge.setVisibility(GONE);
    }

    /** A finger kept still plays twice as fast until it lifts. */
    private void faster() {
        if (locked || ignored || mode != NONE || !player.isPlaying()) return;
        mode = HOLD;
        speedBefore = player.getPlaybackParameters().speed;
        player.setPlaybackSpeed(Math.max(2, speedBefore));
        show("2x  ▶▶");
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) removeCallbacks(hold);
        if (mode == HOLD && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            player.setPlaybackSpeed(speedBefore);
            mode = NONE;
            hide.run();
            // Whatever is underneath must not take the lifted finger for a tap.
            MotionEvent cancel = MotionEvent.obtain(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (locked) return false;
        if (action == MotionEvent.ACTION_UP && mode == NONE && !ignored
                && Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop) {
            tapAt = e.getEventTime();
            tapX = e.getX();
        }
        if (action == MotionEvent.ACTION_DOWN) {
            mode = NONE;
            downX = e.getX();
            downY = e.getY();
            // The edges belong to the system bars and to the time line of the controls.
            ignored = downY < getHeight() * 0.14f || downY > getHeight() * 0.8f;
            // A second quick tap near one side jumps ten seconds.
            doubling = !ignored && e.getEventTime() - tapAt < 320 && side(downX) != 0 && side(downX) == side(tapX);
            if (doubling) return true;
            if (!ignored) postDelayed(hold, 500);
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            ignored = true;
            removeCallbacks(hold);
        } else if (action == MotionEvent.ACTION_MOVE && !ignored && mode == NONE) {
            begin(e);
        }
        return mode != NONE;
    }

    private void begin(MotionEvent e) {
        float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
        if (dy > slop && dy > dx * 1.3f) {
            mode = downX < getWidth() / 2f ? BRIGHTNESS : VOLUME;
            startValue = mode == VOLUME
                    ? audio.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    : brightness();
        } else if (dx > slop * 2 && dx > dy * 1.5f && player.getDuration() > 0) {
            mode = SEEK;
            startPosition = seekTo = player.getCurrentPosition();
        }
        if (mode != NONE) {
            removeCallbacks(hold);
            // Measure from here so the value does not jump by the distance it took to recognise the gesture.
            downX = e.getX();
            downY = e.getY();
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) return true;
        if (doubling) {
            if (action == MotionEvent.ACTION_UP) {
                int side = side(e.getX());
                long length = Math.max(0, player.getDuration());
                player.seekTo(Math.max(0, Math.min(length, player.getCurrentPosition() + side * 10_000L)));
                show(side < 0 ? "−10 s" : "+10 s");
                postDelayed(hide, 600);
                tapAt = e.getEventTime();
                doubling = false;
            } else if (action == MotionEvent.ACTION_CANCEL) doubling = false;
            return true;
        }
        if (mode == NONE) {
            if (action == MotionEvent.ACTION_MOVE && !ignored) begin(e);
            return true;
        }
        if (mode == HOLD) return true;
        if (action == MotionEvent.ACTION_MOVE) {
            // Three quarters of the height runs through the whole range.
            float change = (downY - e.getY()) / (getHeight() * 0.75f);
            if (mode == VOLUME) volume(startValue + change);
            else if (mode == BRIGHTNESS) brighten(startValue + change);
            else {
                long length = player.getDuration(), span = Math.min(length, 120_000);
                seekTo = Math.max(0, Math.min(length, startPosition + (long) ((e.getX() - downX) / getWidth() * span)));
                show(clock(seekTo) + " / " + clock(length));
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (mode == SEEK && action == MotionEvent.ACTION_UP) player.seekTo(seekTo);
            mode = NONE;
            postDelayed(hide, 600);
        }
        return true;
    }

    /** -1 for the left third, 1 for the right third, 0 for the middle. */
    private int side(float x) { return x < getWidth() / 3f ? -1 : x > getWidth() * 2 / 3f ? 1 : 0; }

    private void volume(float to) {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int level = Math.round(Math.max(0, Math.min(1, to)) * max);
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0);
        } catch (SecurityException doNotDisturb) {
            return;
        }
        show(L.f("Volume %d%%", Math.round(level * 100f / max)));
    }

    private float brightness() {
        float own = activity.getWindow().getAttributes().screenBrightness;
        if (own >= 0) return own;
        return Settings.System.getInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
    }

    /** Changes this screen only; the phone's own setting stays as it was. */
    private void brighten(float to) {
        float value = Math.max(0.01f, Math.min(1, to));
        WindowManager.LayoutParams attributes = activity.getWindow().getAttributes();
        attributes.screenBrightness = value;
        activity.getWindow().setAttributes(attributes);
        show(L.f("Brightness %d%%", Math.round(value * 100)));
    }

    private void show(String text) {
        removeCallbacks(hide);
        badge.setText(text);
        badge.setVisibility(VISIBLE);
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
