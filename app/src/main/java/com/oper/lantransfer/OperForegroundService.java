package com.oper.lantransfer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import java.io.IOException;

/**
 * Foreground Service keeping OperHttpServer alive in the background with WifiLock and Auto-Stop idle timer.
 */
public final class OperForegroundService extends Service {

    public static final String ACTION_START = "com.oper.lantransfer.START";
    public static final String ACTION_STOP = "com.oper.lantransfer.STOP";
    private static final String CHANNEL_ID = "oper_server_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int PORT = 8080;

    private OperHttpServer httpServer;
    private WifiManager.WifiLock wifiLock;

    public static void start(Context context) {
        Intent intent = new Intent(context, OperForegroundService.class);
        intent.setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        Intent intent = new Intent(context, OperForegroundService.class);
        intent.setAction(ACTION_STOP);
        context.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopServerAndSelf();
            return START_NOT_STICKY;
        }
        startServer();
        return START_STICKY;
    }

    private void startServer() {
        if (TransferState.get().isServerRunning()) {
            String currentUrl = TransferState.get().getServerUrl();
            if (!currentUrl.isEmpty()) {
                startForeground(NOTIFICATION_ID, buildNotification(currentUrl));
            }
            return;
        }
        String ip = OperHttpServer.detectLanIp();
        String url = "http://" + ip + ":" + PORT;

        startForeground(NOTIFICATION_ID, buildNotification(url));

        acquireWifiLock();
        httpServer = new OperHttpServer(this, PORT);
        try {
            httpServer.start();
            TransferState.get().setServerRunning(true, url);
        } catch (IOException e) {
            stopServerAndSelf();
        }
    }

    private void stopServerAndSelf() {
        if (httpServer != null) {
            httpServer.stop();
            httpServer = null;
        }
        releaseWifiLock();
        TransferState.get().setServerRunning(false, "");
        stopForeground(true);
        stopSelf();
    }

    private void acquireWifiLock() {
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null && wifiLock == null) {
            int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wm.createWifiLock(mode, "Oper:WifiLock");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        }
    }

    private void releaseWifiLock() {
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
        wifiLock = null;
    }

    private Notification buildNotification(String url) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, OperForegroundService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_oper_logo)
                .setContentTitle("Oper • LAN File Transfer Active")
                .setContentText(url)
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(openPending)
                .addAction(0, "Open", openPending)
                .addAction(0, "Stop", stopPending)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Oper Local Server",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.setDescription("Keeps Oper file transfer server running");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        stopServerAndSelf();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
