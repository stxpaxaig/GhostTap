package dev.virtualesp32;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Owns the Classic Xtensa/QEMU runtime in a dedicated app process.
 * Native QEMU faults are isolated from Ghost Tap's command-center UI process.
 */
public final class ClassicEsp32RuntimeService extends Service {
    private static final String CHANNEL_ID = "ghosttap_classic_esp32";
    private static final int NOTIFICATION_ID = 19;
    private boolean foreground;

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Classic ESP32 runtime",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Embedded Xtensa ESP32 firmware execution");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        boolean statusOnly = "dev.virtualesp32.action.QUERY_STATUS".equals(action);
        if (!statusOnly) promoteToForeground();

        try {
            new BridgeCommandReceiver().handleCommand(getApplicationContext(), intent);
        } catch (Throwable failure) {
            Intent error = new Intent("dev.virtualesp32.event.ERROR");
            error.putExtra("message", "Classic ESP32 runtime service failed: " +
                    (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
            error.setPackage("com.ghosttap");
            sendBroadcast(error);
        }

        String state = FirmwareEmulatorRuntime.status();
        boolean active = "running".equals(state) || "starting".equals(state) || "stopping".equals(state);
        if (active) {
            if (!foreground) promoteToForeground();
        } else {
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                foreground = false;
            }
            stopSelfResult(startId);
        }
        return START_NOT_STICKY;
    }

    private void promoteToForeground() {
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Ghost Tap · Classic ESP32")
                .setContentText("Xtensa QEMU runtime active")
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        foreground = true;
    }

    @Override public void onDestroy() {
        try {
            if (FirmwareEmulatorRuntime.running()) FirmwareEmulatorRuntime.stop();
        } catch (Throwable ignored) {
            // The process is already being torn down; native cleanup is best effort.
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
