package com.starkindustries.jarvis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

public class JarvisWakeService extends Service {
    public static final String ACTION_START = "com.starkindustries.jarvis.START_WAKE";
    public static final String ACTION_STOP = "com.starkindustries.jarvis.STOP_WAKE";
    public static final String ACTION_WAKE_STOPPED_BY_USER = "com.starkindustries.jarvis.WAKE_STOPPED_BY_USER";
    public static final String EXTRA_MODE = "wake_mode";
    public static final String EXTRA_AI_NAME = "ai_name";

    private static final String CHANNEL_ID = "jarvis_wake_channel";
    private static final int NOTIF_ID = 4208;

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "J.A.R.V.I.S. Auto-Wake",
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("Keeps hands-free wake-word listening active.");
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String mode, String aiName) {
        String label = (aiName == null || aiName.trim().isEmpty()) ? "J.A.R.V.I.S." : aiName.trim();
        String sub = "direct".equals(mode)
            ? "Direct listening active — speak to command"
            : "Say \"Hey Jarvis\" or \"Javis\" to activate";

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent openPi = PendingIntent.getActivity(this, 1, openIntent, piFlags);

        Intent stopIntent = new Intent(this, JarvisWakeService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);

        b.setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle(label + " Auto-Wake Active")
            .setContentText(sub)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(new Notification.Action.Builder(null, "STOP", stopPi).build());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            Intent br = new Intent(ACTION_WAKE_STOPPED_BY_USER);
            br.setPackage(getPackageName());
            sendBroadcast(br);
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            ensureChannel();
            String mode = intent != null ? intent.getStringExtra(EXTRA_MODE) : "wake";
            String aiName = intent != null ? intent.getStringExtra(EXTRA_AI_NAME) : "J.A.R.V.I.S.";
            Notification n = buildNotification(mode, aiName);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onDestroy() {
        stopForegroundCompat();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
