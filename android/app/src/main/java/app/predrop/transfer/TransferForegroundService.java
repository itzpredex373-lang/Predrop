package app.predrop.transfer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.StatFs;
import android.os.PowerManager;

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
    public static final String ACTION_TRANSFER_ONLY = "app.predrop.action.TRANSFER_ONLY";
    public static final String ACTION_STOP = "app.predrop.action.TRANSFER_STOP";
    public static final String ACTION_APPROVE = "app.predrop.action.RECEIVE_APPROVE";
    public static final String ACTION_REJECT = "app.predrop.action.RECEIVE_REJECT";
    private static final String EXTRA_REQUEST_ID = "request_id";
    private static final String REQUEST_CHANNEL_ID = "predrop_receive_requests";
    private static final String CHANNEL_ID = "predrop_transfers";
    private static final int NOTIFICATION_ID = 4201;

    public interface ApprovalDecision { void accept(); void reject(); }
    public interface ServiceListener {
        void onIncomingRequest(IncomingTransferRequests.Request request, ApprovalDecision decision);
        void onTransferCompleted(TransferProtocol.Result result, boolean incoming);
        void onTransferProgress(String jobId, TransferProgress.Snapshot progress);
        void onTrustRemoved(String deviceId, boolean remoteConfirmed);
        void onServiceError(String message);
    }

    public final class LocalBinder extends Binder {
        public TransferForegroundService getService() { return TransferForegroundService.this; }
    }

    private final IBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService transferWorkers = new java.util.concurrent.ThreadPoolExecutor(
            3, 3, 0L, TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(16),
            new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
    private final ExecutorService sendWorkers = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(500),
            new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
    private final IncomingTransferRequests requests = new IncomingTransferRequests();
    private final PeerRateLimiter requestRateLimiter = new PeerRateLimiter();
    private final Map<String, PendingApproval> pendingApprovals = new ConcurrentHashMap<>();
    private final Map<String, TransferControl> activeControls = new ConcurrentHashMap<>();
    private final Map<String, String> activePeerIds = new ConcurrentHashMap<>();
    private final Map<String, String> activeTransferNames = new ConcurrentHashMap<>();
    private final Map<String, String> activeSendJobs = new ConcurrentHashMap<>();
    private final Map<String, TransferProgress> progressTrackers = new ConcurrentHashMap<>();
    private TrustedDeviceStore trustedStore;
    private TrustedPeerServer server;
    private DeviceAdvertiser advertiser;
    private PowerManager.WakeLock transferWakeLock;
    private long lastWakeLockRefreshMillis;
    private long lastProgressNotificationMillis;
    private volatile ServiceListener listener;
    private volatile boolean listening;
    private volatile boolean stopWhenIdle;
    private volatile boolean foregroundStarted;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        trustedStore = new TrustedDeviceStore(this);
        transferWorkers.execute(() -> TransferCleanup.run(this, System.currentTimeMillis()));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopListening(true);
            stopWhenIdle = true;
            if (activeControls.isEmpty()) {
                stopForeground(true);
                foregroundStarted = false;
                stopSelf(startId);
            } else {
                updateNotification("Receiving stopped • finishing active transfers");
            }
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification("Predrop is preparing local sharing"));
        foregroundStarted = true;
        if (intent != null && ACTION_TRANSFER_ONLY.equals(intent.getAction())) {
            stopWhenIdle = true;
            if (activeControls.isEmpty()) {
                stopForeground(true);
                foregroundStarted = false;
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            updateNotification("Sending files over your local network");
            return START_STICKY;
        }
        if (intent != null && (ACTION_APPROVE.equals(intent.getAction()) || ACTION_REJECT.equals(intent.getAction()))) {
            String requestId = intent.getStringExtra(EXTRA_REQUEST_ID);
            PendingApproval pending = requestId == null ? null : pendingApprovals.get(requestId);
            if (pending != null) {
                if (ACTION_APPROVE.equals(intent.getAction())) pending.accept();
                else pending.reject();
            } else {
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null && requestId != null) manager.cancel(requestNotificationId(requestId));
                // A stale notification can outlive the process that owned its approval latch.
                if (!listening && activeControls.isEmpty()) {
                    stopForeground(true);
                    foregroundStarted = false;
                    stopSelf(startId);
                    return START_NOT_STICKY;
                }
            }
            return START_STICKY;
        }
        if (intent == null) {
            if (new TransferPreferences(this).isReceivingEnabled()) {
                try { startListening(); }
                catch (Exception e) {
                    notifyError("Could not restore Predrop receiving: " + e.getMessage());
                    stopListening(false);
                    stopForeground(true);
                    foregroundStarted = false;
                    return START_NOT_STICKY;
                }
            } else {
                stopForeground(true);
                foregroundStarted = false;
                stopSelf(startId);
                return START_NOT_STICKY;
            }
        } else if (ACTION_START.equals(intent.getAction())) {
            try { startListening(); }
            catch (Exception e) {
                stopListening(false);
                notifyError("Could not start Predrop receiving: " + e.getMessage());
            }
        }
        return START_STICKY;
    }

    public void setListener(ServiceListener callback) { listener = callback; }
    public boolean isListening() { return listening; }

    public synchronized void startListening() throws Exception {
        stopWhenIdle = false;
        if (listening) return;
        server = new TrustedPeerServer(this, trustedStore);
        server.start(TrustedPeerServer.DEFAULT_PORT, new TrustedPeerServer.Listener() {
            @Override public void onAuthenticatedSession(
                    TrustedDeviceStore.TrustedDevice peer,
                    app.predrop.network.AuthenticatedTlsSession session) {
                try {
                    transferWorkers.execute(() -> receiveFromPeer(peer, session));
                } catch (java.util.concurrent.RejectedExecutionException rejected) {
                    // Close the authenticated socket if the bounded worker queue is full.
                    try { session.close(); } catch (Exception ignored) { }
                    notifyError("Predrop is busy receiving other transfers. Try again shortly.");
                }
            }
            @Override public void onRejectedConnection(String reason) {
                // Unauthenticated LAN probes and stale discovery attempts are expected noise.
                // Do not turn each rejected socket into a toast/notification for the user.
                android.util.Log.d("Predrop", "Ignored unauthenticated local connection: " + reason);
            }
            @Override public void onServerError(String reason) { notifyError(reason); }
        });
        listening = true;
        new TransferPreferences(this).setReceivingEnabled(true);
        startAdvertiser();
        updateNotification("Predrop is receiving on your local network");
    }

    private synchronized void startAdvertiser() {
        if (!listening || advertiser != null) return;
        advertiser = new DeviceAdvertiser(this);
        advertiser.start(this, TrustedPeerServer.DEFAULT_PORT, new DeviceAdvertiser.Listener() {
            @Override public void onRegistered(String serviceName) {
                updateNotification("Receiving is on • " + serviceName);
            }
            @Override public void onError(String message) { notifyError(message); }
        });
    }

    /** Re-publish the public device label after the user changes it in Settings. */
    public synchronized void refreshAdvertisement() {
        if (!listening) return;
        if (advertiser != null) {
            advertiser.stop();
            advertiser = null;
        }
        main.postDelayed(() -> {
            synchronized (TransferForegroundService.this) {
                startAdvertiser();
            }
        }, 750L);
    }

    public synchronized void stopListening() { stopListening(true); }

    private synchronized void stopListening(boolean clearSavedState) {
        listening = false;
        if (clearSavedState) new TransferPreferences(this).setReceivingEnabled(false);
        if (advertiser != null) { advertiser.stop(); advertiser = null; }
        if (server != null) { server.close(); server = null; }
        updateNotification("Predrop receiving is paused");
    }

    public synchronized String sendFile(String host, int port, String peerId,
                           android.net.Uri source, String fileName) {
        if (host == null || peerId == null || source == null || fileName == null
                || port < 1 || port > 65535) {
            notifyError("Invalid Predrop send request.");
            return null;
        }
        String jobId = UUID.randomUUID().toString();
        String sendKey = peerId + "\n" + source.toString();
        // sendFile is synchronized, so the get/put pair is atomic for all enqueue callers.
        String existingJob = activeSendJobs.get(sendKey);
        if (existingJob != null) return existingJob;
        activeSendJobs.put(sendKey, jobId);
        try {
            ensureForegroundForTransfer();
        } catch (RuntimeException startFailure) {
            activeSendJobs.remove(sendKey);
            notifyError("Could not start the transfer service: " + startFailure.getMessage());
            return null;
        }
        TransferControl control = new TransferControl();
        TransferProgress tracker = new TransferProgress();
        activeControls.put(jobId, control);
        activePeerIds.put(jobId, peerId);
        activeTransferNames.put(jobId, fileName);
        progressTrackers.put(jobId, tracker);
        acquireTransferWakeLock();
        try {
            sendWorkers.execute(() -> {
            try {
                // A queued job may be cancelled before its worker starts; do not open a socket then.
                control.checkpoint();
                try (app.predrop.network.AuthenticatedTlsSession session =
                         new TrustedPeerClient(this, trustedStore).connect(host, port, peerId)) {
                control.setCancelAction(session::close);
                String transferId = new PendingFileQueue(this).getOrCreateTransferId(source);
                TransferProtocol.Result result = TransferProtocol.sendOne(this, session, source, fileName, control,
                        (bytes, total) -> reportProgress(jobId, tracker, bytes, total), transferId);
                if (!result.duplicate) {
                    new TransferHistoryStore(this).record("SEND", result.fileName, result.bytes, result.sha256);
                }
                boolean queueEntryRemoved = true;
                try {
                    new PendingFileQueue(this).remove(source);
                } catch (RuntimeException bookkeepingError) {
                    queueEntryRemoved = false;
                    notifyError("File was sent successfully, but Predrop could not clear its queued entry. Remove it manually to avoid sending it again.");
                }
                if (queueEntryRemoved) deleteImportedShare(source);
                ServiceListener callback = listener;
                if (callback != null) main.post(() -> callback.onTransferCompleted(result, false));
                }
            } catch (Exception e) {
                notifyError("Send failed: " + e.getMessage());
            } finally {
                activeControls.remove(jobId);
                activePeerIds.remove(jobId);
                activeTransferNames.remove(jobId);
                activeSendJobs.remove(sendKey);
                progressTrackers.remove(jobId);
                releaseTransferWakeLockIfIdle();
                stopForegroundWhenIdle();
            }
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            activeControls.remove(jobId);
            activePeerIds.remove(jobId);
            activeTransferNames.remove(jobId);
            activeSendJobs.remove(sendKey);
            progressTrackers.remove(jobId);
            releaseTransferWakeLockIfIdle();
            stopForegroundWhenIdle();
            notifyError("Predrop is busy. Wait for an active transfer to finish.");
            return null;
        }
        return jobId;
    }

    private void deleteImportedShare(android.net.Uri source) {
        if (source == null || !"file".equals(source.getScheme()) || source.getPath() == null) return;
        try {
            File inbox = new File(getFilesDir(), "shared_inbox");
            String prefix = inbox.getCanonicalPath() + File.separator;
            File file = new File(source.getPath()).getCanonicalFile();
            if (file.getPath().startsWith(prefix)) file.delete();
        } catch (Exception ignored) { }
    }

    public java.util.List<String> getActiveTransferIds() {
        return new java.util.ArrayList<>(activeControls.keySet());
    }

    public Map<String, String> getActiveTransferNames() {
        return new java.util.HashMap<>(activeTransferNames);
    }

    public Map<String, TransferProgress.Snapshot> getActiveTransferProgress() {
        Map<String, TransferProgress.Snapshot> snapshot = new java.util.HashMap<>();
        for (Map.Entry<String, TransferProgress> entry : progressTrackers.entrySet()) {
            snapshot.put(entry.getKey(), entry.getValue().snapshot());
        }
        return snapshot;
    }

    private void reportProgress(String jobId, TransferProgress tracker, long bytes, long total) {
        acquireTransferWakeLock();
        TransferProgress.Snapshot snapshot = tracker.update(bytes, total);
        if (!tracker.shouldNotify()) return;
        ServiceListener callback = listener;
        if (callback != null) main.post(() -> callback.onTransferProgress(jobId, snapshot));
        long now = System.currentTimeMillis();
        if (now - lastProgressNotificationMillis >= 2000L) {
            lastProgressNotificationMillis = now;
            int activeCount = activeControls.size();
            updateNotification(activeCount == 1
                    ? "Transferring • " + snapshot.percent + "% • " + snapshot.bytesPerSecond + " B/s"
                    : "Transferring " + activeCount + " files");
        }
    }

    public void removeTrustedDevice(String peerId, String host, int port) {
        try {
            transferWorkers.execute(() -> {
            boolean remoteConfirmed = false;
            if (host != null && !host.trim().isEmpty()) {
                try (app.predrop.network.AuthenticatedTlsSession session =
                             new TrustedPeerClient(this, trustedStore).connect(host, port, peerId)) {
                    TransferProtocol.sendTrustRevocation(session);
                    remoteConfirmed = true;
                } catch (Exception ignored) {
                    // Local removal still proceeds; the remote device may be offline.
                }
            }
            try {
                trustedStore.removeTrustedDevice(peerId);
                if (server != null) server.closeSessionsForPeer(peerId);
                cancelTransfersForPeer(peerId);
                boolean confirmed = remoteConfirmed;
                ServiceListener callback = listener;
                if (callback != null) main.post(() -> callback.onTrustRemoved(peerId, confirmed));
            } catch (Exception e) {
                notifyError("Could not remove trusted device: " + e.getMessage());
            }
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            notifyError("Predrop is busy. Try removing trust again shortly.");
        }
    }

    public void pauseTransfer(String jobId) {
        TransferControl control = activeControls.get(jobId);
        if (control != null) control.pause();
    }

    public void resumeTransfer(String jobId) {
        TransferControl control = activeControls.get(jobId);
        if (control != null) {
            acquireTransferWakeLock();
            control.resume();
        }
    }

    public void cancelTransfer(String jobId) {
        TransferControl control = activeControls.get(jobId);
        if (control != null) control.cancel();
    }

    private void receiveFromPeer(TrustedDeviceStore.TrustedDevice peer,
                                 app.predrop.network.AuthenticatedTlsSession session) {
        String jobId = UUID.randomUUID().toString();
        TransferControl control = new TransferControl();
        TransferProgress tracker = new TransferProgress();
        activeControls.put(jobId, control);
        activePeerIds.put(jobId, peer.deviceId);
        activeTransferNames.put(jobId, "Incoming file");
        progressTrackers.put(jobId, tracker);
        acquireTransferWakeLock();
        control.setCancelAction(session::close);
        try (app.predrop.network.AuthenticatedTlsSession active = session) {
            android.net.Uri selectedTree = new ReceiveLocationStore(this).getTreeUri();
            TransferProtocol.Result result;
            if (selectedTree != null) {
                long quota = 2L * 1024 * 1024 * 1024;
                result = TransferProtocol.receiveOneToTree(
                        this, active, selectedTree, trustedStore, requests,
                        request -> awaitUserApproval(request), quota, control,
                        (bytes, total) -> reportProgress(jobId, tracker, bytes, total), requestRateLimiter);
            } else {
                File downloads = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (downloads == null) downloads = new File(getFilesDir(), "received");
                File statsRoot = downloads.exists() ? downloads : downloads.getParentFile();
                if (statsRoot == null || !statsRoot.exists()) statsRoot = getFilesDir();
                StatFs stats = new StatFs(statsRoot.getAbsolutePath());
                long free = stats.getAvailableBytes();
                long quota = Math.max(0L, Math.min(2L * 1024 * 1024 * 1024, free - 64L * 1024 * 1024));
                result = TransferProtocol.receiveOne(
                        this, active, downloads, trustedStore, requests,
                        request -> awaitUserApproval(request), quota, control,
                        (bytes, total) -> reportProgress(jobId, tracker, bytes, total), requestRateLimiter);
            }
            if (!result.duplicate) {
                new TransferHistoryStore(this).record("RECEIVE", result.fileName, result.bytes, result.sha256);
            }
            ServiceListener callback = listener;
            if (callback != null) main.post(() -> callback.onTransferCompleted(result, true));
        } catch (TransferProtocol.RemoteRevocationException e) {
            if (server != null) server.closeSessionsForPeer(peer.deviceId, session);
            cancelTransfersForPeer(peer.deviceId, jobId);
            updateNotification("A trusted device revoked this connection");
        } catch (Exception e) {
            notifyError("Receive failed: " + e.getMessage());
        } finally {
            activeControls.remove(jobId);
            activePeerIds.remove(jobId);
            activeTransferNames.remove(jobId);
            progressTrackers.remove(jobId);
            releaseTransferWakeLockIfIdle();
            stopForegroundWhenIdle();
        }
    }

    private void ensureForegroundForTransfer() {
        if (listening || foregroundStarted) return;
        stopWhenIdle = true;
        Intent intent = new Intent(this, TransferForegroundService.class);
        intent.setAction(ACTION_TRANSFER_ONLY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
        else startService(intent);
        // Prevent repeated start requests when several files are queued in one UI action.
        foregroundStarted = true;
    }

    private synchronized void stopForegroundWhenIdle() {
        if (stopWhenIdle && activeControls.isEmpty()) {
            stopForeground(true);
            foregroundStarted = false;
            stopSelf();
        }
    }

    private synchronized void acquireTransferWakeLock() {
        long now = System.currentTimeMillis();
        if (transferWakeLock != null && transferWakeLock.isHeld()) {
            if (now - lastWakeLockRefreshMillis < 10L * 60L * 1000L) return;
            try { transferWakeLock.release(); } catch (RuntimeException ignored) { }
        }
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power == null) return;
        transferWakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Predrop:Transfer");
        transferWakeLock.setReferenceCounted(false);
        transferWakeLock.acquire(30L * 60L * 1000L);
        lastWakeLockRefreshMillis = now;
    }

    private synchronized void releaseTransferWakeLockIfIdle() {
        if (!activeControls.isEmpty()) return;
        if (transferWakeLock != null) {
            try { if (transferWakeLock.isHeld()) transferWakeLock.release(); } catch (RuntimeException ignored) { }
            transferWakeLock = null;
        }
    }

    private void cancelTransfersForPeer(String peerId) {
        cancelTransfersForPeer(peerId, null);
    }

    private void cancelTransfersForPeer(String peerId, String exceptJobId) {
        for (Map.Entry<String, String> entry : activePeerIds.entrySet()) {
            if (peerId.equals(entry.getValue()) && !entry.getKey().equals(exceptJobId)) {
                TransferControl control = activeControls.get(entry.getKey());
                if (control != null) control.cancel();
            }
        }
    }

    private boolean awaitUserApproval(IncomingTransferRequests.Request request) throws InterruptedException {
        PendingApproval pending = new PendingApproval(request.requestId);
        pendingApprovals.put(request.requestId, pending);
        ServiceListener callback = listener;
        // While Predrop is open, the in-app approval dialog is enough.
        // Avoid posting a duplicate system notification for the same request.
        if (callback == null) showApprovalNotification(request);
        if (callback != null) {
            main.post(() -> {
                ServiceListener current = listener;
                if (current != null) current.onIncomingRequest(request, pending);
            });
        }
        try {
            return pending.await(60, TimeUnit.SECONDS);
        } finally {
            pendingApprovals.remove(request.requestId);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.cancel(requestNotificationId(request.requestId));
        }
    }

    private final class PendingApproval implements ApprovalDecision {
        private final String requestId;
        private final CountDownLatch latch = new CountDownLatch(1);
        private volatile boolean accepted;
        private volatile boolean decided;

        PendingApproval(String requestId) { this.requestId = requestId; }

        @Override public synchronized void accept() {
            if (decided) return;
            decided = true;
            accepted = true;
            latch.countDown();
        }

        @Override public synchronized void reject() {
            if (decided) return;
            decided = true;
            accepted = false;
            latch.countDown();
        }

        boolean await(long timeout, TimeUnit unit) throws InterruptedException {
            return latch.await(timeout, unit) && accepted;
        }
    }

    private int requestNotificationId(String requestId) {
        return 5000 + (requestId.hashCode() & 0x0fffffff);
    }

    private void showApprovalNotification(IncomingTransferRequests.Request request) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        Intent accept = new Intent(this, TransferForegroundService.class)
                .setAction(ACTION_APPROVE).putExtra(EXTRA_REQUEST_ID, request.requestId);
        Intent reject = new Intent(this, TransferForegroundService.class)
                .setAction(ACTION_REJECT).putExtra(EXTRA_REQUEST_ID, request.requestId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent acceptPending = PendingIntent.getService(this,
                request.requestId.hashCode() ^ 0x31, accept, flags);
        PendingIntent rejectPending = PendingIntent.getService(this,
                request.requestId.hashCode() ^ 0x72, reject, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, REQUEST_CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Incoming Predrop file")
                .setContentText(request.fileName + " • " + request.fileSize + " bytes")
                .setAutoCancel(true)
                .addAction(android.R.drawable.checkbox_on_background, "Accept", acceptPending)
                .addAction(android.R.drawable.ic_menu_delete, "Reject", rejectPending)
                .build();
        try {
            manager.notify(requestNotificationId(request.requestId), notification);
        } catch (SecurityException notificationDenied) {
            // The in-app approval callback may still be visible; otherwise the request times out safely.
            android.util.Log.w("Predrop", "Incoming approval notification was blocked by Android.", notificationDenied);
        }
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
            channel.setDescription("Silent background service required while Predrop is ready to receive files.");
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.enableLights(false);
            channel.setShowBadge(false);
            NotificationChannel requestsChannel = new NotificationChannel(
                    REQUEST_CHANNEL_ID, "Incoming file requests", NotificationManager.IMPORTANCE_HIGH);
            requestsChannel.setDescription("Alerts only when a file arrives and needs your approval.");
            requestsChannel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
                manager.createNotificationChannel(requestsChannel);
            }
        }
    }

    private Notification buildNotification(String message) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setOnlyAlertOnce(true)
                .setContentTitle("Predrop")
                .setContentText(message)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .build();
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public void onDestroy() {
        stopListening(false);
        for (TransferControl control : activeControls.values()) control.cancel();
        sendWorkers.shutdownNow();
        transferWorkers.shutdownNow();
        synchronized (this) {
            if (transferWakeLock != null) {
                try { if (transferWakeLock.isHeld()) transferWakeLock.release(); } catch (RuntimeException ignored) { }
                transferWakeLock = null;
            }
        }
        super.onDestroy();
    }
}
