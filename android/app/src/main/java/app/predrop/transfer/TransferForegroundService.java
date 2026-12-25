package app.predrop.transfer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.StatFs;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import app.predrop.network.DeviceAdvertiser;
import app.predrop.network.TrustedPeerClient;
import app.predrop.network.TrustedPeerServer;
import app.predrop.security.IncomingRequestPolicy;
import app.predrop.security.TrustedDeviceStore;

/** Owns the Android foreground lifetime and worker threads for Predrop transfers. */
public final class TransferForegroundService extends Service {
    public static final String ACTION_START = "app.predrop.action.TRANSFER_START";
    public static final String ACTION_STOP = "app.predrop.action.TRANSFER_STOP";
    private static final String CHANNEL_ID = "predrop_transfers";
    private static final int NOTIFICATION_ID = 4201;

    public interface ApprovalDecision { void accept(); void reject(); }
    public interface ServiceListener {
        void onIncomingRequest(IncomingTransferRequests.Request request, ApprovalDecision decision);
        void onTransferCompleted(TransferProtocol.Result result, boolean incoming);
        void onServiceError(String message);
    }

    public final class LocalBinder extends Binder {
        public TransferForegroundService getService() { return TransferForegroundService.this; }
    }

    private final IBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService transferWorkers = Executors.newFixedThreadPool(3);
    private final IncomingTransferRequests requests = new IncomingTransferRequests();
    private final Map<String, TransferControl> activeControls = new ConcurrentHashMap<>();
    private TrustedDeviceStore trustedStore;
    private TrustedPeerServer server;
    private DeviceAdvertiser advertiser;
    private volatile ServiceListener listener;
    private volatile boolean listening;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        trustedStore = new TrustedDeviceStore(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopListening();
            stopForeground(true);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification("Predrop is preparing local sharing"));
        if (intent == null || ACTION_START.equals(intent.getAction())) {
            try { startListening(); }
            catch (Exception e) {
                stopListening();
                notifyError("Could not start Predrop receiving: " + e.getMessage());
            }
        }
        return START_STICKY;
    }

    public void setListener(ServiceListener callback) { listener = callback; }

    public synchronized void startListening() throws Exception {
        if (listening) return;
        server = new TrustedPeerServer(this, trustedStore);
        server.start(TrustedPeerServer.DEFAULT_PORT, new TrustedPeerServer.Listener() {
            @Override public void onAuthenticatedSession(
                    TrustedDeviceStore.TrustedDevice peer,
                    app.predrop.network.AuthenticatedTlsSession session) {
                transferWorkers.execute(() -> receiveFromPeer(peer, session));
            }
            @Override public void onRejectedConnection(String reason) {
                notifyError("A local connection was rejected: " + reason);
            }
            @Override public void onServerError(String reason) { notifyError(reason); }
        });
        advertiser = new DeviceAdvertiser(this);
        advertiser.start(this, TrustedPeerServer.DEFAULT_PORT, new DeviceAdvertiser.Listener() {
            @Override public void onRegistered(String serviceName) {
                updateNotification("Receiving is on • " + serviceName);
            }
            @Override public void onError(String message) { notifyError(message); }
        });
        listening = true;
        updateNotification("Predrop is receiving on your local network");
    }

    public synchronized void stopListening() {
        listening = false;
        if (advertiser != null) { advertiser.stop(); advertiser = null; }
        if (server != null) { server.close(); server = null; }
        updateNotification("Predrop receiving is paused");
    }

    public String sendFile(String host, int port, String peerId,
                           android.net.Uri source, String fileName) {
        String jobId = UUID.randomUUID().toString();
        TransferControl control = new TransferControl();
        activeControls.put(jobId, control);
        transferWorkers.execute(() -> {
            try (app.predrop.network.AuthenticatedTlsSession session =
                         new TrustedPeerClient(this, trustedStore).connect(host, port, peerId)) {
                TransferProtocol.Result result = TransferProtocol.sendOne(this, session, source, fileName, control);
                ServiceListener callback = listener;
                if (callback != null) main.post(() -> callback.onTransferCompleted(result, false));
            } catch (Exception e) {
                notifyError("Send failed: " + e.getMessage());
            } finally {
                activeControls.remove(jobId);
            }
        });
        return jobId;
    }

    public java.util.List<String> getActiveTransferIds() {
        return new java.util.ArrayList<>(activeControls.keySet());
    }

    public void pauseTransfer(String jobId) {
        TransferControl control = activeControls.get(jobId);
        if (control != null) control.pause();
    }

    public void resumeTransfer(String jobId) {
        TransferControl control = activeControls.get(jobId);
        if (control != null) control.resume();
    }

    public void cancelTransfer(String jobId) {
        TransferControl control = activeControls.get(jobId);
        if (control != null) control.cancel();
    }

    private void receiveFromPeer(TrustedDeviceStore.TrustedDevice peer,
                                 app.predrop.network.AuthenticatedTlsSession session) {
        String jobId = UUID.randomUUID().toString();
        TransferControl control = new TransferControl();
        activeControls.put(jobId, control);
        try (app.predrop.network.AuthenticatedTlsSession active = session) {
            File downloads = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (downloads == null) downloads = new File(getFilesDir(), "received");
            if (!downloads.exists() && !downloads.mkdirs()) throw new IllegalStateException("Cannot create receive folder.");
            StatFs stats = new StatFs(downloads.getAbsolutePath());
            long free = stats.getAvailableBytes();
            long quota = Math.max(0L, Math.min(2L * 1024 * 1024 * 1024, free - 64L * 1024 * 1024));
            TransferProtocol.Result result = TransferProtocol.receiveOne(
                    this, active, downloads, trustedStore, requests,
                    request -> awaitUserApproval(request), quota, control);
            ServiceListener callback = listener;
            if (callback != null) main.post(() -> callback.onTransferCompleted(result, true));
        } catch (Exception e) {
            notifyError("Receive failed: " + e.getMessage());
        } finally {
            activeControls.remove(jobId);
        }
    }

    private boolean awaitUserApproval(IncomingTransferRequests.Request request) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        boolean[] accepted = new boolean[]{false};
        ServiceListener callback = listener;
        if (callback == null) return false;
        main.post(() -> {
            ServiceListener current = listener;
            if (current == null) { latch.countDown(); return; }
            current.onIncomingRequest(request, new ApprovalDecision() {
                private boolean decided;
                @Override public synchronized void accept() {
                    if (decided) return;
                    decided = true; accepted[0] = true; latch.countDown();
                }
                @Override public synchronized void reject() {
                    if (decided) return;
                    decided = true; accepted[0] = false; latch.countDown();
                }
            });
        });
        return latch.await(60, TimeUnit.SECONDS) && accepted[0];
    }

    private void notifyError(String message) {
        ServiceListener callback = listener;
        if (callback != null) main.post(() -> callback.onServiceError(message));
        updateNotification(message);
    }

    private void updateNotification(String message) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(message));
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
        return builder.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("Predrop")
                .setContentText(message)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .build();
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public void onDestroy() {
        stopListening();
        transferWorkers.shutdownNow();
        super.onDestroy();
    }
}
