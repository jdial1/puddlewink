package app.puddlewink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Keeps the downloads running while the app is not on the screen or the screen is off. */
public final class DownloadService extends Service {
    private static final String CHANNEL = "downloads";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, CHANNEL)
                .setContentTitle("Puddlewink").setContentText("Videos are downloading")
                .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .build());
        worker.execute(() -> {
            PowerManager.WakeLock awake = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "puddlewink:downloads");
            awake.acquire(6 * 60 * 60 * 1000L); // Android permits such a service for 6 hours each day
            try {
                Downloads.get(this).work();
            } finally {
                if (awake.isHeld()) awake.release();
            }
            stopSelf(startId);
        });
        return START_NOT_STICKY;
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        stopSelf();
    }

    @Override
    public void onDestroy() {
        worker.shutdown();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
