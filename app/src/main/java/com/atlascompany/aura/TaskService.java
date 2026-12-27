package com.atlascompany.aura;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.core.app.ServiceCompat;

/** Keeps the phone awake and shows a notification while the task list has work. */
public class TaskService extends Service {
    private static final String CHANNEL = "tasks";
    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock awake;
    private NotificationManager notices;

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, TaskService.class));
        } catch (RuntimeException refused) {
            // Android refuses when the app is not on screen; the job still runs while the app lives.
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        notices = getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL, L.t("Tasks"), NotificationManager.IMPORTANCE_LOW));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aura:tasks");
        awake.acquire(6 * 60 * 60 * 1000L);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        ServiceCompat.startForeground(this, 7, notice(),
                Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : 0);
        main.removeCallbacksAndMessages(null);
        main.postDelayed(this::tick, 600);
        return START_NOT_STICKY;
    }

    private void tick() {
        if (!Tasks.busy()) {
            stopForeground(true);
            stopSelf();
            return;
        }
        notices.notify(7, notice());
        main.postDelayed(this::tick, 600);
    }

    private Notification notice() {
        Tasks.Task t = Tasks.current();
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_copy)
                .setContentTitle(t == null ? "Aura Explorer" : t.title)
                .setContentText(t == null ? "" : t.file)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE));
        if (t != null) b.setProgress(100, Math.max(0, t.percent()), t.percent() < 0);
        return b.build();
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (awake.isHeld()) awake.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
