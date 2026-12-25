package app.predrop.transfer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Foreground lifetime holder for long-running transfers.
 * Network work is injected by the transfer engine; this service does not accept sockets
 * or bypass receiver approval by itself.
 */
public final class TransferForegroundService extends Service {
    public static final String ACTION_START = "app.predrop.action.TRANSFER_START";
    public static final String ACTION_STOP = "app.predrop.action.TRANSFER_STOP";
    private static final String CHANNEL_ID = "predrop_transfers";
    private static final int NOTIFICATION_ID = 4201;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopForeground(true);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification("Predrop is ready for transfers"));
        return START_NOT_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Predrop transfers", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows the status of ongoing Predrop file transfers.");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String message) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("Predrop")
                .setContentText(message)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_PROGRESS);
        return builder.build();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
