package com.atlascompany.aura;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

/** Keeps the link to another device alive with the screen off or another app in front. */
public class LinkService extends Service {
    private static final String CHANNEL = "link", STOP = "stop";
    /** How long the phone is still kept awake after the other device goes, waiting for it. */
    private static final long PATIENCE = 10 * 60 * 1000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock awake;
    private WifiManager.WifiLock wifi;
    private WifiManager.MulticastLock everyone;
    private NotificationManager notices;
    private long lastLive;
    private String shown = "";

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, LinkService.class));
        } catch (RuntimeException refused) {
            // Android refuses when the app is not on screen; the link still works while the app lives.
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        notices = getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL, L.t("Connection"), NotificationManager.IMPORTANCE_LOW));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aura:link");
        awake.setReferenceCounted(false);
        WifiManager w = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifi = w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "aura:link");
        wifi.setReferenceCounted(false);
        everyone = w.createMulticastLock("aura:link");
        everyone.setReferenceCounted(false);
        lastLive = SystemClock.elapsedRealtime();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        shown = text();
        ServiceCompat.startForeground(this, 8, notice(shown),
                Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE : 0);
        if (intent == null) {
            // Android restarted the app: go back to what was connected.
            LinkSession.resume(this);
            HostSession.resume(this);
        } else if (STOP.equals(intent.getAction())) {
            LinkSession.disconnect();
            HostSession.stop(this);
        }
        main.removeCallbacksAndMessages(null);
        main.postDelayed(this::tick, 1000);
        return START_STICKY;
    }

    private void tick() {
        if (!LinkSession.wanted() && !HostSession.running()) {
            stopForeground(true);
            stopSelf();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (LinkSession.state == LinkSession.CONNECTED || HostSession.joined()) lastLive = now;
        boolean hold = now - lastLive < PATIENCE;
        if (hold != awake.isHeld()) {
            if (hold) {
                awake.acquire();
                wifi.acquire();
            } else {
                awake.release();
                wifi.release();
            }
        }
        if (HostSession.running()) everyone.acquire();
        else if (everyone.isHeld()) everyone.release();
        String text = text();
        if (!text.equals(shown)) {
            shown = text;
            notices.notify(8, notice(text));
        }
        main.postDelayed(this::tick, 1500);
    }

    private String text() {
        if (LinkSession.state == LinkSession.CONNECTED) return L.f("Connected to %s", LinkSession.computer);
        if (HostSession.joined()) return L.f("Connected to %s", HostSession.guest);
        if (LinkSession.wanted()) return L.f("Waiting for %s to come back…", LinkSession.computer);
        return L.t("Sharing this phone: waiting for the other one");
    }

    private Notification notice(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, LinkActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, LinkService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_computer)
                .setContentTitle("Aura Explorer")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, L.t("Disconnect"), stop)
                .build();
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (awake.isHeld()) awake.release();
        if (wifi.isHeld()) wifi.release();
        if (everyone.isHeld()) everyone.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
