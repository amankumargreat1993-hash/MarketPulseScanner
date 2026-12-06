package com.marketpulse.scanner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

final class NotificationHelper {
    static final String STATUS_CHANNEL = "marketpulse_scanner_status_v1";
    static final String SIGNAL_CHANNEL = "marketpulse_signal_alerts_v1";
    static final int STATUS_NOTIFICATION_ID = 4100;

    private NotificationHelper() {}

    static void createChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;

        NotificationChannel status = new NotificationChannel(
                STATUS_CHANNEL, "Scanner status", NotificationManager.IMPORTANCE_LOW);
        status.setDescription("Shows whether the five-minute scanner is running");
        status.setShowBadge(false);
        manager.createNotificationChannel(status);

        NotificationChannel signals = new NotificationChannel(
                SIGNAL_CHANNEL, "Trading signal alerts", NotificationManager.IMPORTANCE_HIGH);
        signals.setDescription("Sound and vibration when a qualifying BUY or SELL setup appears");
        signals.enableVibration(true);
        signals.setVibrationPattern(new long[]{0, 350, 180, 350});
        signals.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        signals.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(signals);
    }

    static Notification persistent(Context context, String text) {
        createChannels(context);
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, STATUS_CHANNEL)
                : new Notification.Builder(context);
        return builder.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("MarketPulse Scanner is active")
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    static void signal(Context context, String title, String body, int id) {
        createChannels(context);
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, SIGNAL_CHANNEL)
                : new Notification.Builder(context);
        Notification notification = builder.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .build();
        manager.notify(id, notification);
    }
}
