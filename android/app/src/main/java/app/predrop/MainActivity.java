package app.predrop;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.widget.Toast;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Switch;

import app.predrop.network.DeviceDiscovery;
import app.predrop.pairing.PairingActivity;
import app.predrop.security.TrustedDeviceStore;
import app.predrop.security.DeviceProfileStore;
import app.predrop.transfer.PendingFileQueue;
import app.predrop.transfer.TransferForegroundService;
import app.predrop.transfer.IncomingTransferRequests;
import app.predrop.transfer.TransferProtocol;
import app.predrop.transfer.ReceiveLocationStore;
import app.predrop.transfer.FolderArchiveBuilder;
import app.predrop.transfer.TransferHistoryStore;
import app.predrop.transfer.TransferPreferences;

import java.util.ArrayList;
import java.util.List;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Main Predrop Android UI for pairing, discovery, file selection, and local transfers. */
public class MainActivity extends Activity {
    private int NAVY = Color.rgb(11, 18, 32);
    private int PANEL = Color.rgb(20, 32, 50);
    private int MINT = Color.rgb(116, 224, 189);
    private int MUTED = Color.rgb(151, 166, 187);
    private int WHITE = Color.WHITE;
    private static final int PICK_FILES = 101;
    private static final int REQUEST_NOTIFICATIONS = 102;
    private static final int PICK_RECEIVE_FOLDER = 103;
    private static final int PICK_SEND_FOLDER = 104;
    private final ExecutorService folderWorker = Executors.newSingleThreadExecutor();

    private final List<Uri> queuedUris = new ArrayList<>();
    private TrustedDeviceStore trustedStore;
    private PendingFileQueue pendingQueue;
    private DeviceDiscovery discovery;
    private List<DeviceDiscovery.Peer> discoveredPeers = new ArrayList<>();
    private String discoveryStatus = "Discovery has not started.";
    private String currentPage = "Home";
    private final List<String> pageHistory = new ArrayList<>();
    private LinearLayout content;
    private ScrollView mainScroll;
    private TransferForegroundService transferService;
    private boolean serviceBound;
    private String selectedPeerId;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        applySavedTheme();
        trustedStore = new TrustedDeviceStore(this);
        pendingQueue = new PendingFileQueue(this);
        queuedUris.addAll(pendingQueue.getAll());
        discovery = new DeviceDiscovery(this);
        Intent launchIntent = getIntent();
        handleIncomingShare(launchIntent);
        if (launchIntent != null && (Intent.ACTION_SEND.equals(launchIntent.getAction())
                || Intent.ACTION_SEND_MULTIPLE.equals(launchIntent.getAction()))) {
            currentPage = "Send";
            setIntent(new Intent());
        }
        render();
        promptForUsernameIfNeeded();
    }

    @Override protected void onStart() {
        super.onStart();
        // The service may finish queued sends while this Activity is in the background.
        // Refresh persisted state instead of keeping stale in-memory queue entries.
        queuedUris.clear();
        queuedUris.addAll(pendingQueue.getAll());
        bindService(new Intent(this, TransferForegroundService.class), serviceConnection, BIND_AUTO_CREATE);
    }

    @Override protected void onStop() {
        if (discovery != null) discovery.stop();
        if (serviceBound) {
            transferService.setListener(null);
            unbindService(serviceConnection);
            serviceBound = false;
            transferService = null;
        }
        super.onStop();
    }

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            transferService = ((TransferForegroundService.LocalBinder) binder).getService();
            serviceBound = true;
            transferService.setListener(new TransferForegroundService.ServiceListener() {
                @Override public void onIncomingRequest(IncomingTransferRequests.Request request,
                        TransferForegroundService.ApprovalDecision decision) {
                    new android.app.AlertDialog.Builder(MainActivity.this)
                            .setTitle("Incoming file")
                            .setMessage(request.displayName + " wants to send " + request.fileName
                                    + " (" + request.fileSize + " bytes). Accept?")
                            .setPositiveButton("Accept", (dialog, which) -> decision.accept())
                            .setNegativeButton("Reject", (dialog, which) -> decision.reject())
                            .setOnCancelListener(dialog -> decision.reject())
                            .show();
                }
                @Override public void onTransferCompleted(TransferProtocol.Result result, boolean incoming) {
                    if (!incoming && result.sourceUri != null
                            && !pendingQueue.getAll().contains(result.sourceUri)) {
                        queuedUris.remove(result.sourceUri);
                    }
                    String completionMessage = result.duplicate
                            ? (incoming ? "Already received on this device: " : "Already exists on receiving device: ")
                            : (incoming ? "Received " : "Sent ");
                    Toast.makeText(MainActivity.this, completionMessage + result.fileName,
                            Toast.LENGTH_LONG).show();
                    if ("Transfers".equals(currentPage) || "Send".equals(currentPage)
                            || "Home".equals(currentPage)) render();
                }
                @Override public void onTransferProgress(String jobId, app.predrop.transfer.TransferProgress.Snapshot progress) {
                    if ("Transfers".equals(currentPage)) renderPreservingScroll();
                }
                @Override public void onTrustRemoved(String deviceId, boolean remoteConfirmed) {
                    Toast.makeText(MainActivity.this,
                            remoteConfirmed ? "Trust removed on both devices." :
                                    "Trust removed locally. Remote device was offline; remove it there too.",
                            Toast.LENGTH_LONG).show();
                    if ("Devices".equals(currentPage)) render();
                }
                @Override public void onServiceError(String message) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    if ("Transfers".equals(currentPage)) render();
                }
            });
            if (!isFinishing()) render();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
            transferService = null;
            if (!isFinishing()) render();
        }
    };

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingShare(intent);
        if (Intent.ACTION_SEND.equals(intent.getAction())
                || Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            currentPage = "Send";
            setIntent(new Intent());
        }
        render();
    }

    private void handleIncomingShare(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri == null && intent.getClipData() != null
                    && intent.getClipData().getItemCount() > 0) {
                uri = intent.getClipData().getItemAt(0).getUri();
            }
            if (uri != null) importSharedUriAsync(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> items = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (items != null) {
                for (Uri uri : items) importSharedUriAsync(uri);
            } else if (intent.getClipData() != null) {
                for (int i = 0; i < intent.getClipData().getItemCount(); i++) {
                    importSharedUriAsync(intent.getClipData().getItemAt(i).getUri());
                }
            }
        }
    }

    /** Copy temporary share-sheet grants off the UI thread before persisting the queue entry. */
    private void importSharedUriAsync(Uri source) {
        if (source == null) return;
        try {
            folderWorker.execute(() -> {
                Uri imported = importSharedUri(source);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        if (imported != null && "file".equals(imported.getScheme())) {
                            new File(imported.getPath()).delete();
                        }
                        return;
                    }
                    if (imported != null && addUri(imported)) {
                        currentPage = "Send";
                        render();
                        Toast.makeText(this, "Shared file added to Predrop.", Toast.LENGTH_SHORT).show();
                    } else if (imported != null) {
                        new File(imported.getPath()).delete();
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            Toast.makeText(this, "Predrop is closing. Share the file again.", Toast.LENGTH_LONG).show();
        }
    }

    private Uri importSharedUri(Uri source) {
        if (source == null) return null;
        File target = null;
        try {
            File inbox = new File(getFilesDir(), "shared_inbox");
            if (!inbox.exists() && !inbox.mkdirs()) throw new java.io.IOException("Cannot create share inbox.");
            long maxBytes = 2L * 1024 * 1024 * 1024;
            android.os.StatFs stats = new android.os.StatFs(inbox.getAbsolutePath());
            long available = Math.max(0L, stats.getAvailableBytes() - 64L * 1024 * 1024);
            long size = -1;
            if ("file".equals(source.getScheme()) && source.getPath() != null) {
                size = new File(source.getPath()).length();
            } else {
                try (Cursor cursor = getContentResolver().query(source,
                        new String[]{OpenableColumns.SIZE}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                        if (index >= 0 && !cursor.isNull(index)) size = cursor.getLong(index);
                    }
                } catch (Exception ignored) { }
            }
            if (size > maxBytes || (size >= 0 && size > available)) {
                throw new java.io.IOException("Shared file exceeds Predrop's safe import/storage limit.");
            }
            String name = displayName(source).replaceAll("[^A-Za-z0-9._ -]", "_").trim();
            if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "shared-file";
            if (name.length() > 120) name = name.substring(name.length() - 120);
            target = new File(inbox, UUID.randomUUID().toString() + "_" + name);
            long copied = 0;
            try (InputStream input = getContentResolver().openInputStream(source);
                 FileOutputStream output = new FileOutputStream(target, false)) {
                if (input == null) throw new java.io.IOException("Cannot read shared file.");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new java.io.IOException("Share import was cancelled.");
                    }
                    if (count == 0) continue;
                    if (copied > maxBytes - count || copied > available - count) {
                        throw new java.io.IOException("Shared file exceeded the available import quota.");
                    }
                    output.write(buffer, 0, count);
                    copied += count;
                }
                output.getFD().sync();
            }
            return Uri.fromFile(target);
        } catch (Exception e) {
            if (target != null && target.exists()) target.delete();
            android.util.Log.w("Predrop", "Could not import shared file.", e);
            String message = "Could not import shared file: " + e.getMessage();
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }
            });
            return null;
        }
    }

    private boolean addUri(Uri uri) {
        if (uri == null) return false;
        if (queuedUris.contains(uri)) return true;
        try {
            if (pendingQueue != null) pendingQueue.add(uri);
            queuedUris.add(uri);
            return true;
        } catch (RuntimeException e) {
            Toast.makeText(this, "Could not add file to Predrop's queue: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void applySavedTheme() {
        String theme = getSharedPreferences("predrop_ui_preferences", MODE_PRIVATE)
                .getString("theme", "Dark");
        boolean light = "Light".equals(theme);
        if (light) {
            NAVY = Color.rgb(245, 248, 252);
            PANEL = Color.rgb(255, 255, 255);
            MINT = Color.rgb(0, 137, 105);
            MUTED = Color.rgb(91, 106, 124);
            WHITE = Color.rgb(24, 35, 49);
        } else {
            NAVY = Color.rgb(11, 18, 32);
            PANEL = Color.rgb(20, 32, 50);
            MINT = Color.rgb(116, 224, 189);
            MUTED = Color.rgb(151, 166, 187);
            WHITE = Color.WHITE;
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout.LayoutParams params(int height) {
        return new LinearLayout.LayoutParams(-1, height);
    }

    private void gap(LinearLayout parent, int height) {
        parent.addView(new View(this), params(dp(height)));
    }

    private void card(LinearLayout parent, View child) {
        LinearLayout shell = column();
        shell.setPadding(dp(17), dp(16), dp(17), dp(16));
        android.graphics.drawable.GradientDrawable surface =
                new android.graphics.drawable.GradientDrawable();
        surface.setColor(PANEL);
        surface.setCornerRadius(dp(20));
        surface.setStroke(dp(1), Color.argb(24, 190, 220, 230));
        shell.setBackground(surface);
        shell.setElevation(dp(1));
        shell.addView(child);
        LinearLayout.LayoutParams p = params(-2);
        p.bottomMargin = dp(13);
        parent.addView(shell, p);
    }

    private Button action(String title, boolean primary, Runnable callback) {
        Button b = new Button(this);
        b.setText(title);
        b.setContentDescription(title);
        b.setMinHeight(dp(54));
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setPadding(dp(18), dp(12), dp(18), dp(12));
        b.setTextColor(primary ? Color.rgb(8, 35, 27) : WHITE);
        b.setStateListAnimator(null);
        b.setElevation(dp(2));
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setColor(primary ? MINT : Color.rgb(39, 54, 74));
        shape.setCornerRadius(dp(15));
        android.graphics.drawable.RippleDrawable ripple =
                new android.graphics.drawable.RippleDrawable(
                        ColorStateList.valueOf(Color.argb(48, 255, 255, 255)), shape, null);
        b.setBackground(ripple);
        b.setOnClickListener(v -> callback.run());
        return b;
    }

    private void render() {
        renderAtScrollPosition(0);
    }

    private void renderPreservingScroll() {
        renderAtScrollPosition(mainScroll == null ? 0 : mainScroll.getScrollY());
    }

    private void renderAtScrollPosition(int scrollY) {
        LinearLayout appRoot = column();
        appRoot.setBackgroundColor(NAVY);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(NAVY);
        LinearLayout pageRoot = column();
        pageRoot.setPadding(dp(18), dp(20), dp(18), dp(18));
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            appRoot.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                view.setPadding(0, bars.top, 0, bars.bottom);
                return insets;
            });
        }
        scroll.addView(pageRoot);
        appRoot.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (!"Home".equals(currentPage)) {
            TextView backHome = label("‹ Home", 13, MINT, true);
            backHome.setPadding(0, dp(8), dp(12), dp(8));
            backHome.setOnClickListener(v -> {
                pageHistory.clear();
                currentPage = "Home";
                render();
            });
            top.addView(backHome);
        }
        LinearLayout brand = column();
        brand.addView(label("PREDROP", 11, MINT, true));
        brand.addView(label("Share without limits.", 20, WHITE, true));
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        TextView privacy = label("●  LOCAL & PRIVATE", 9, MINT, true);
        privacy.setPadding(dp(9), dp(7), dp(9), dp(7));
        privacy.setBackground(roundBackground(Color.argb(35, 116, 224, 189), 20));
        top.addView(privacy);
        pageRoot.addView(top);
        gap(pageRoot, 12);

        LinearLayout quickNav = new LinearLayout(this);
        quickNav.setOrientation(LinearLayout.HORIZONTAL);
        quickNav.setGravity(Gravity.CENTER);
        quickNav.addView(topNavButton("⌂   Home", "Home"), new LinearLayout.LayoutParams(0, dp(50), 1));
        View quickGap = new View(this);
        quickNav.addView(quickGap, new LinearLayout.LayoutParams(dp(10), 1));
        quickNav.addView(topNavButton("＋   Send files", "Send"), new LinearLayout.LayoutParams(0, dp(50), 1));
        pageRoot.addView(quickNav);
        gap(pageRoot, 20);

        content = column();
        switch (currentPage) {
            case "Send": renderSend(); break;
            case "Transfers": renderTransfers(); break;
            case "Devices": renderDevices(); break;
            case "Settings": renderSettings(); break;
            default: renderHome();
        }
        pageRoot.addView(content, params(-2));

        // Fixed navigation stays visible while page content scrolls.
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(8), dp(7), dp(8), dp(7));
        nav.setBackground(roundBackground(PANEL, 19));
        nav.setElevation(dp(8));
        String[][] pages = {
                {"⌂", "Home"}, {"↗", "Send"}, {"⇄", "Transfers"},
                {"▣", "Devices"}, {"⚙", "Settings"}
        };
        for (String[] item : pages) {
            String page = item[1];
            boolean selected = currentPage.equals(page);
            TextView tab = label(item[0] + "\n" + page, 11,
                    selected ? MINT : MUTED, selected);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(8), 0, dp(8));
            tab.setFocusable(true);
            tab.setClickable(true);
            tab.setContentDescription(page + (selected ? ", selected tab" : " tab"));
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(selected ? Color.argb(48, 116, 224, 189) : PANEL);
            bg.setCornerRadius(dp(15));
            tab.setBackground(bg);
            tab.setOnClickListener(v -> navigate(page));
            nav.addView(tab, new LinearLayout.LayoutParams(0, dp(54), 1));
        }
        appRoot.addView(nav, params(-2));
        mainScroll = scroll;
        setContentView(appRoot);
        if (scrollY > 0) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private TextView topNavButton(String title, String page) {
        TextView button = label(title, 14, currentPage.equals(page) ? Color.rgb(8, 35, 27) : WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        button.setContentDescription(title + ", navigate to " + page);
        button.setBackground(roundBackground(currentPage.equals(page) ? MINT : PANEL, 16));
        button.setPadding(dp(10), dp(8), dp(10), dp(8));
        button.setOnClickListener(v -> {
            if (!page.equals(currentPage)) {
                pageHistory.add(currentPage);
                currentPage = page;
                render();
            }
        });
        return button;
    }

    private android.graphics.drawable.GradientDrawable roundBackground(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable drawable = new android.graphics.drawable.GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private void heading(String title, String subtitle) {
        content.addView(label(title, 29, WHITE, true));
        gap(content, 7);
        TextView supporting = label(subtitle, 14, MUTED, false);
        supporting.setLineSpacing(dp(2), 1.0f);
        content.addView(supporting);
        gap(content, 21);
    }

    private void renderHome() {
        DeviceProfileStore homeProfile = new DeviceProfileStore(this);
        heading("Hello, " + homeProfile.getDisplayName() + " 👋", "Your private space to move files between devices on the same Wi-Fi.");
        LinearLayout summary = column();
        summary.addView(label("READY TO SHARE", 10, MINT, true));
        gap(summary, 9);
        summary.addView(label(queuedUris.size() + " file(s) in your send queue", 20, WHITE, true));
        gap(summary, 7);
        summary.addView(label("No cloud upload. No account. Your files stay on your devices.", 12, MUTED, false));
        card(content, summary);
        content.addView(action("＋   Select files to send", true, this::openPicker), params(-2));
        gap(content, 9);
        content.addView(action("▣   Manage my devices", false, () -> navigate("Devices")), params(-2));
        gap(content, 10);
        content.addView(action(
                serviceBound && transferService != null && transferService.isListening()
                        ? "Stop receiving" : "Start receiving",
                false, serviceBound && transferService != null && transferService.isListening()
                        ? this::stopReceiving : this::startReceiving), params(-2));
        gap(content, 22);
        LinearLayout how = column();
        how.addView(label("GET STARTED", 10, MINT, true));
        gap(how, 10);
        how.addView(label("01   Connect both devices to the same Wi-Fi or hotspot.", 13, WHITE, false));
        gap(how, 9);
        how.addView(label("02   Pair once and choose whether to trust the device.", 13, WHITE, false));
        gap(how, 9);
        how.addView(label("03   Select files and approve incoming transfers.", 13, WHITE, false));
        card(content, how);
        gap(content, 18);
        content.addView(action("Find Predrop devices", false, this::startDiscovery), params(-2));
        gap(content, 8);
        content.addView(label(discoveryStatus, 12, MUTED, false));
        addDiscoveredPeers();
        renderHomeRecentActivity();
    }

    private void renderHomeRecentActivity() {
        gap(content, 20);
        content.addView(label("RECENT ACTIVITY", 11, MINT, true));
        List<TransferHistoryStore.Entry> recent = new TransferHistoryStore(this).list();
        if (recent.isEmpty()) {
            gap(content, 8);
            content.addView(label("Your completed transfers will appear here.", 13, MUTED, false));
            return;
        }
        int limit = Math.min(5, recent.size());
        for (int i = 0; i < limit; i++) {
            TransferHistoryStore.Entry entry = recent.get(i);
            LinearLayout row = column();
            row.addView(label(("SEND".equals(entry.direction) ? "↗ Sent  " : "↓ Received  ")
                    + entry.fileName, 13, WHITE, true));
            row.addView(label(formatBytes(entry.bytes) + " • "
                    + java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                    .format(new java.util.Date(entry.timestamp)), 11, MUTED, false));
            card(content, row);
        }
        content.addView(action("View all transfers", false, () -> navigate("Transfers")), params(-2));
    }

    private void renderSend() {
        heading("Send files", "Choose one or more files. They stay queued until a secure connection is available.");
        content.addView(action("Browse files", true, this::openPicker), params(-2));
        gap(content, 8);
        content.addView(action("Choose folder as ZIP", false, this::openSendFolderPicker), params(-2));
        gap(content, 16);
        content.addView(label("QUEUED FILES  •  " + queuedUris.size(), 11, MINT, true));
        gap(content, 8);
        if (queuedUris.isEmpty()) content.addView(label("No files selected yet.", 14, MUTED, false));
        for (Uri uri : new ArrayList<>(queuedUris)) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(label(displayName(uri), 13, WHITE, false),
                    new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(action("Remove", false, () -> {
                queuedUris.remove(uri);
                pendingQueue.remove(uri);
                render();
            }));
            content.addView(row, params(-2));
        }
        gap(content, 18);
        content.addView(label("1  CHOOSE A CONNECTED DEVICE", 11, MINT, true));
        gap(content, 7);
        content.addView(label("Connected means ready. Your files will NOT send until you press the Send button below.", 12, MUTED, false));
        gap(content, 10);
        DeviceDiscovery.Peer selectedPeer = null;
        int onlineTrusted = 0;
        for (DeviceDiscovery.Peer peer : discoveredPeers) {
            if (!trustedStore.isTrusted(peer.deviceId)) continue;
            onlineTrusted++;
            boolean selected = peer.deviceId.equals(selectedPeerId);
            LinearLayout peerRow = column();
            peerRow.addView(label((selected ? "✓  " : "") + "@" + peer.name, 14,
                    selected ? MINT : WHITE, true));
            peerRow.addView(label(selected ? "Selected • ready to send" : "Connected • ready",
                    11, selected ? MINT : MUTED, false));
            content.addView(action(selected ? "Selected" : "Choose this device", selected,
                    () -> { selectedPeerId = peer.deviceId; render(); }), params(-2));
            if (selected) selectedPeer = peer;
            gap(content, 6);
        }
        if (onlineTrusted == 0) {
            content.addView(label("No trusted device connected. Open Devices and connect/pair a device first.", 13, MUTED, false));
            gap(content, 8);
        }
        content.addView(action("Find devices", false, () -> navigate("Devices")), params(-2));
        gap(content, 18);
        content.addView(label("2  SEND FILES", 11, MINT, true));
        gap(content, 8);
        final DeviceDiscovery.Peer targetPeer = selectedPeer;
        Button sendButton = action("Send", true, () -> {
            if (targetPeer == null) {
                showMessage("Choose a connected trusted device first.");
                return;
            }
            sendQueuedFiles(targetPeer);
            navigate("Transfers");
        });
        sendButton.setEnabled(targetPeer != null && !queuedUris.isEmpty()
                && serviceBound && transferService != null);
        sendButton.setAlpha(sendButton.isEnabled() ? 1f : 0.45f);
        content.addView(sendButton, params(-2));
        gap(content, 7);
        content.addView(label("The receiver may need to approve the incoming transfer. Track progress in Transfers.", 11, MUTED, false));
    }

    private void renderTransfers() {
        heading("Transfers", "Live progress, speed, pause and cancel.");
        List<String> active = serviceBound && transferService != null
                ? transferService.getActiveTransferIds() : new ArrayList<>();
        java.util.Map<String, app.predrop.transfer.TransferProgress.Snapshot> snapshots =
                serviceBound && transferService != null
                        ? transferService.getActiveTransferProgress() : new java.util.HashMap<>();
        java.util.Map<String, String> transferNames = serviceBound && transferService != null
                ? transferService.getActiveTransferNames() : new java.util.HashMap<>();
        if (active.isEmpty()) {
            card(content, label("No active transfers", 17, WHITE, true));
        } else {
            for (String jobId : active) {
                LinearLayout item = column();
                String transferName = transferNames.get(jobId);
                item.addView(label((transferName == null ? "Transfer" : transferName)
                        + "  •  " + jobId.substring(0, 8), 15, WHITE, true));
                app.predrop.transfer.TransferProgress.Snapshot progress = snapshots.get(jobId);
                if (progress != null) {
                    item.addView(label(progress.percent + "%  •  " + formatBytes(progress.bytesTransferred)
                            + " / " + formatBytes(progress.totalBytes), 13, WHITE, false));
                    item.addView(label(formatBytes(progress.bytesPerSecond) + "/s  •  ETA "
                            + formatEta(progress.etaSeconds), 12, MUTED, false));
                    android.widget.ProgressBar bar = new android.widget.ProgressBar(
                            this, null, android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(100);
                    bar.setProgress(progress.percent);
                    bar.setContentDescription("Transfer progress " + progress.percent + " percent");
                    item.addView(bar, params(dp(8)));
                }
                item.addView(action("Pause", false, () -> transferService.pauseTransfer(jobId)));
                item.addView(action("Resume", false, () -> transferService.resumeTransfer(jobId)));
                item.addView(action("Cancel", false, () -> transferService.cancelTransfer(jobId)));
                card(content, item);
            }
        }
        gap(content, 20);
        content.addView(label("RECENT TRANSFERS", 11, MINT, true));
        List<TransferHistoryStore.Entry> history = new TransferHistoryStore(this).list();
        if (history.isEmpty()) {
            gap(content, 8);
            content.addView(label("No completed transfers yet.", 13, MUTED, false));
        } else {
            int count = Math.min(10, history.size());
            for (int i = 0; i < count; i++) {
                TransferHistoryStore.Entry entry = history.get(i);
                String when = java.text.DateFormat.getDateTimeInstance(
                        java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                        .format(new java.util.Date(entry.timestamp));
                LinearLayout item = column();
                item.addView(label(entry.direction + "  •  " + entry.fileName, 13, WHITE, true));
                item.addView(label(formatBytes(entry.bytes) + "  •  " + when, 11, MUTED, false));
                card(content, item);
            }
            content.addView(action("Clear transfer history", false, () -> {
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Clear transfer history?")
                        .setMessage("This removes history entries only. It does not delete received files.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Clear", (dialog, which) -> {
                            new TransferHistoryStore(this).clear();
                            render();
                        }).show();
            }), params(-2));
        }
        content.addView(label("Files are streamed in bounded chunks and SHA-256 is checked before finalization. Resume after a connection drop is still pending.", 12, MUTED, false));
    }

    private String formatBytes(long value) {
        if (value < 1024) return value + " B";
        double amount = value;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int index = 0;
        while (amount >= 1024 && index < units.length - 1) { amount /= 1024; index++; }
        return String.format(java.util.Locale.ROOT, "%.1f %s", amount, units[index]);
    }

    private String formatEta(long seconds) {
        if (seconds <= 0) return "calculating";
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s";
        return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
    }

    private void renderDevices() {
        heading("Your devices", "Find devices by username. No IP address entry is needed.");
        content.addView(label("Nearby devices appear here by username. Both devices must be on the same Wi-Fi or hotspot.", 12, MUTED, false));
        gap(content, 10);
        content.addView(action("Pair a new device", true,
                () -> startActivity(new Intent(this, PairingActivity.class))), params(-2));
        gap(content, 8);
        content.addView(action(
                serviceBound && transferService != null && transferService.isListening()
                        ? "Stop receiving" : "Start receiving",
                false, serviceBound && transferService != null && transferService.isListening()
                        ? this::stopReceiving : this::startReceiving), params(-2));
        gap(content, 8);
        content.addView(action("Refresh nearby devices", false, this::startDiscovery), params(-2));
        gap(content, 12);
        content.addView(label(discoveryStatus, 12, MUTED, false));
        addDiscoveredPeers();
        gap(content, 18);
        content.addView(label("TRUSTED DEVICES", 11, MINT, true));
        gap(content, 10);
        try {
            List<TrustedDeviceStore.TrustedDevice> devices = trustedStore.listTrustedDevices();
            if (devices.isEmpty()) {
                content.addView(label("No trusted devices yet. Use Pair a new device to create and scan reciprocal QR codes.", 13, MUTED, false));
            }
            for (TrustedDeviceStore.TrustedDevice device : devices) {
                LinearLayout item = column();
                item.addView(label(device.displayName, 16, WHITE, true));
                item.addView(label(device.deviceId, 11, MUTED, false));
                item.addView(label("Auto Accept: " + (device.autoAccept ? "ON" : "OFF"),
                        12, device.autoAccept ? MINT : MUTED, false));
                gap(item, 8);
                item.addView(action(device.autoAccept ? "Turn Auto Accept off" : "Turn Auto Accept on",
                        false, () -> {
                            String explanation = device.autoAccept
                                    ? "Incoming transfers from @" + device.displayName + " will need your approval again."
                                    : "Only @" + device.displayName + " can send without asking. Enable only if you trust this device.";
                            new android.app.AlertDialog.Builder(this)
                                    .setTitle(device.autoAccept ? "Disable Auto Accept?" : "Enable Auto Accept?")
                                    .setMessage(explanation)
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton(device.autoAccept ? "Turn off" : "Enable", (dialog, which) -> {
                                        try {
                                            trustedStore.setAutoAccept(device.deviceId, !device.autoAccept);
                                            render();
                                        } catch (Exception e) {
                                            showMessage("Could not change Auto Accept: " + e.getMessage());
                                        }
                                    }).show();
                        }));
                DeviceDiscovery.Peer onlinePeer = null;
                for (DeviceDiscovery.Peer candidate : discoveredPeers) {
                    if (candidate.deviceId.equals(device.deviceId)) { onlinePeer = candidate; break; }
                }
                final DeviceDiscovery.Peer selectedPeer = onlinePeer;
                item.addView(action(selectedPeer == null ? "Find this device nearby" : "Select for sending",
                        selectedPeer != null, () -> {
                            if (selectedPeer != null) {
                                selectedPeerId = selectedPeer.deviceId;
                                navigate("Send");
                            } else startDiscovery();
                        }));
                item.addView(action("Remove trust", false,
                        () -> confirmRemoveTrust(device.deviceId)));
                card(content, item);
            }
        } catch (Exception e) {
            content.addView(label("Secure device storage is unavailable. Trust actions are disabled.",
                    13, Color.rgb(255, 150, 130), false));
        }
        gap(content, 12);
        content.addView(label("Unknown devices cannot start transfers before pairing. Remote trust removal is sent when the peer is reachable.",
                12, MUTED, false));
    }

    private void addDiscoveredPeers() {
        for (DeviceDiscovery.Peer peer : discoveredPeers) {
            gap(content, 8);
            LinearLayout item = column();
            item.addView(label("@" + peer.name, 15, WHITE, true));
            item.addView(label(peer.deviceId, 10, MUTED, false));
            boolean trusted = trustedStore.isTrusted(peer.deviceId);
            item.addView(label(trusted ? "Trusted device" : "Not paired",
                    11, trusted ? MINT : MUTED, false));
            if (trusted) {
                item.addView(action("Select for sending", false, () -> {
                    selectedPeerId = peer.deviceId;
                    navigate("Send");
                }));
            } else {
                item.addView(action("Pair this device", false,
                        () -> startActivity(new Intent(this, PairingActivity.class))));
            }
            card(content, item);
        }
    }

    private void stopReceiving() {
        Intent intent = new Intent(this, TransferForegroundService.class);
        intent.setAction(TransferForegroundService.ACTION_STOP);
        startService(intent);
        Toast.makeText(this, "Predrop receiving stopped.", Toast.LENGTH_SHORT).show();
        render();
    }

    private void startReceiving() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
            return;
        }
        startReceivingService();
    }

    private void startReceivingService() {
        Intent intent = new Intent(this, TransferForegroundService.class);
        intent.setAction(TransferForegroundService.ACTION_START);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        Toast.makeText(this, "Starting Predrop receiving…", Toast.LENGTH_SHORT).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startReceivingService();
            } else {
                showMessage("Notification permission is needed to show persistent transfer status. Enable it to start receiving.");
            }
        }
    }

    private void sendQueuedFiles(String host, int port, String peerId) {
        if (!app.predrop.network.PrivateAddressValidator.isPrivateLiteral(host)) {
            showMessage("Enter a valid private IPv4 or local IPv6 address. Public IPs and hostnames are not allowed.");
            return;
        }
        if (port < 1 || port > 65535 || !trustedStore.isTrusted(peerId)) {
            showMessage("The selected device is not trusted or the connection details are invalid.");
            return;
        }
        if (queuedUris.isEmpty()) {
            Toast.makeText(this, "Choose files before sending.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!serviceBound || transferService == null) {
            showMessage("Receiving service connection is not ready. Try again.");
            return;
        }
        int accepted = 0;
        for (Uri uri : new ArrayList<>(queuedUris)) {
            if (transferService.sendFile(host, port, peerId, uri, displayName(uri)) != null) accepted++;
        }
        if (accepted == 0) {
            showMessage("Predrop could not queue these files. Check the transfer service and try again.");
        } else {
            Toast.makeText(this, "Queued " + accepted + " file(s) for secure local transfer.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendQueuedFiles(DeviceDiscovery.Peer peer) {
        if (!serviceBound || transferService == null) {
            showMessage("Predrop transfer service is not connected. Try again.");
            return;
        }
        if (queuedUris.isEmpty()) {
            showMessage("Choose files before sending.");
            return;
        }
        if (!trustedStore.isTrusted(peer.deviceId)) {
            showMessage("Pair and trust this device before sending.");
            return;
        }
        int accepted = 0;
        for (Uri uri : new ArrayList<>(queuedUris)) {
            if (transferService.sendFile(peer.host, peer.port, peer.deviceId, uri, displayName(uri)) != null) accepted++;
        }
        if (accepted == 0) {
            showMessage("Predrop could not queue these files. Check the transfer service and try again.");
        } else {
            Toast.makeText(this, "Queued " + accepted + " file(s) for sending.", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmRemoveTrust(String deviceId) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Remove trusted device?")
                .setMessage("Predrop will delete this device's saved credentials and turn Auto Accept off. If the device is online, Predrop will also request remote trust removal.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (dialog, which) -> {
                    DeviceDiscovery.Peer peer = null;
                    for (DeviceDiscovery.Peer item : discoveredPeers) {
                        if (item.deviceId.equals(deviceId)) { peer = item; break; }
                    }
                    if (serviceBound && transferService != null) {
                        transferService.removeTrustedDevice(deviceId,
                                peer == null ? null : peer.host,
                                peer == null ? 0 : peer.port);
                    } else {
                        try {
                            trustedStore.removeTrustedDevice(deviceId);
                            showMessage("Trust removed locally. Remote revocation could not be confirmed.");
                            render();
                        } catch (Exception e) {
                            showMessage("Could not remove trust: " + e.getMessage());
                        }
                    }
                }).show();
    }

    private void renderSettings() {
        heading("Settings", "Make Predrop work the way you want.");
        android.widget.EditText settingsSearch = new android.widget.EditText(this);
        settingsSearch.setSingleLine(true);
        settingsSearch.setTextColor(WHITE);
        settingsSearch.setHintTextColor(MUTED);
        settingsSearch.setHint("⌕  Search settings");
        settingsSearch.setTextSize(14);
        settingsSearch.setPadding(dp(14), dp(10), dp(14), dp(10));
        settingsSearch.setBackground(roundBackground(PANEL, 15));
        content.addView(settingsSearch, params(dp(50)));
        gap(content, 12);
        settingsSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence query, int start, int before, int count) {
                String needle = query == null ? "" : query.toString().trim().toLowerCase(java.util.Locale.ROOT);
                for (int i = 6; i < content.getChildCount(); i++) {
                    View section = content.getChildAt(i);
                    section.setVisibility(needle.isEmpty() || containsSettingsText(section, needle)
                            ? View.VISIBLE : View.GONE);
                }
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        DeviceProfileStore profile = new DeviceProfileStore(this);

        LinearLayout usernameCard = column();
        usernameCard.addView(label("YOUR USERNAME", 11, MINT, true));
        gap(usernameCard, 8);
        android.widget.EditText deviceNameField = new android.widget.EditText(this);
        deviceNameField.setSingleLine(true);
        deviceNameField.setTextColor(WHITE);
        deviceNameField.setHintTextColor(MUTED);
        deviceNameField.setHint("Choose a name other devices can recognize");
        deviceNameField.setText(profile.getDisplayName());
        deviceNameField.setBackground(roundBackground(PANEL, 14));
        deviceNameField.setPadding(dp(14), dp(10), dp(14), dp(10));
        usernameCard.addView(deviceNameField, params(dp(52)));
        gap(usernameCard, 8);
        usernameCard.addView(action("Save username", true, () -> {
            try {
                profile.setDisplayName(deviceNameField.getText().toString());
                if (serviceBound && transferService != null && transferService.isListening()) {
                    transferService.refreshAdvertisement();
                }
                showMessage("Username saved.");
            } catch (Exception e) {
                showMessage("Could not save username: " + e.getMessage());
            }
        }));
        card(content, usernameCard);

        TransferPreferences preferences = new TransferPreferences(this);
        LinearLayout performanceCard = column();
        performanceCard.addView(label("TRANSFER OPTIMIZATION", 11, MINT, true));
        gap(performanceCard, 6);
        performanceCard.addView(label("Choose how Predrop balances speed and memory use.", 13, MUTED, false));
        gap(performanceCard, 10);
        String profileName = preferences.getProfile();
        performanceCard.addView(label("Current mode: " + profileName, 16, WHITE, true));
        gap(performanceCard, 6);
        performanceCard.addView(action("Change optimization mode", false, () -> {
            String[] modes = {TransferPreferences.BATTERY_SAVER,
                    TransferPreferences.BALANCED, TransferPreferences.PERFORMANCE};
            String current = preferences.getProfile();
            int selected = TransferPreferences.BATTERY_SAVER.equals(current) ? 0
                    : TransferPreferences.PERFORMANCE.equals(current) ? 2 : 1;
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Transfer optimization")
                    .setSingleChoiceItems(modes, selected, (dialog, which) -> {
                        try {
                            preferences.setProfile(modes[which]);
                            dialog.dismiss();
                            render();
                        } catch (Exception e) { showMessage("Could not save mode: " + e.getMessage()); }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }));
        performanceCard.addView(label("Battery saver: 32 KB transfer buffer • Balanced: 64 KB • Performance: 128 KB. Higher buffers can improve throughput but use more memory.",
                12, MUTED, false));
        card(content, performanceCard);

        LinearLayout themeCard = column();
        themeCard.addView(label("APPEARANCE", 11, MINT, true));
        gap(themeCard, 6);
        String savedTheme = getSharedPreferences("predrop_ui_preferences", MODE_PRIVATE)
                .getString("theme", "Dark");
        themeCard.addView(label("Current theme: " + savedTheme, 14, WHITE, true));
        gap(themeCard, 8);
        themeCard.addView(action("Change theme", false, () -> {
            String[] themes = {"Dark", "Light"};
            int selectedTheme = "Light".equals(getSharedPreferences(
                    "predrop_ui_preferences", MODE_PRIVATE).getString("theme", "Dark")) ? 1 : 0;
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Choose appearance")
                    .setSingleChoiceItems(themes, selectedTheme, (dialog, which) -> {
                        String choice = themes[which];
                        getSharedPreferences("predrop_ui_preferences", MODE_PRIVATE)
                                .edit().putString("theme", choice).apply();
                        applySavedTheme();
                        dialog.dismiss();
                        render();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }));
        card(content, themeCard);

        LinearLayout receiveCard = column();
        receiveCard.addView(label("RECEIVING", 11, MINT, true));
        gap(receiveCard, 6);
        Switch autoReceive = new Switch(this);
        autoReceive.setText("Start receiving when Predrop opens");
        autoReceive.setTextColor(WHITE);
        autoReceive.setChecked(preferences.isAutoStartReceiving());
        autoReceive.setOnCheckedChangeListener((buttonView, checked) -> {
            preferences.setAutoStartReceiving(checked);
            showMessage(checked ? "Auto-start receiving enabled." : "Auto-start receiving disabled.");
        });
        receiveCard.addView(autoReceive);
        receiveCard.addView(label("When enabled, Predrop starts its local receiving service on launch. Android may show its required silent foreground-service notification.",
                12, MUTED, false));
        card(content, receiveCard);

        LinearLayout storageCard = column();
        storageCard.addView(label("STORAGE", 11, MINT, true));
        gap(storageCard, 8);
        android.net.Uri receiveTree = new ReceiveLocationStore(this).getTreeUri();
        String receiveFolderName = "Predrop Downloads (default)";
        if (receiveTree != null) {
            androidx.documentfile.provider.DocumentFile folder =
                    androidx.documentfile.provider.DocumentFile.fromTreeUri(this, receiveTree);
            if (folder == null || !folder.exists() || !folder.isDirectory() || !folder.canWrite()) {
                receiveFolderName = "Unavailable — choose again";
            } else if (folder.getName() != null) receiveFolderName = folder.getName();
        }
        storageCard.addView(label("Receive folder: " + receiveFolderName, 13, WHITE, false));
        gap(storageCard, 8);
        storageCard.addView(action("Choose receive folder", false, this::openReceiveFolderPicker));
        storageCard.addView(action("Reset to Predrop Downloads", false, () -> {
            try {
                new ReceiveLocationStore(this).clear();
                showMessage("Receive folder reset.");
                render();
            } catch (Exception e) { showMessage("Could not reset folder: " + e.getMessage()); }
        }));
        storageCard.addView(label("Predrop cache: " + formatBytes(directoryBytes(getCacheDir())),
                12, MUTED, false));
        storageCard.addView(action("Clear temporary cache", false, () -> {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Clear temporary cache?")
                    .setMessage("Only temporary app cache will be deleted. Your queued files, received files, trusted devices and transfer history will stay untouched.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear", (dialog, which) -> {
                        File cache = getCacheDir();
                        File[] items = cache.listFiles();
                        if (items != null) for (File item : items) {
                            if (item.isDirectory()) deleteCacheTree(item);
                            else item.delete();
                        }
                        render();
                        showMessage("Temporary cache cleared.");
                    }).show();
        }));
        card(content, storageCard);

        LinearLayout historyCard = column();
        historyCard.addView(label("TRANSFER HISTORY", 11, MINT, true));
        gap(historyCard, 6);
        historyCard.addView(label("Export a text report of completed transfers, including file names, sizes and SHA-256 checksums.", 12, MUTED, false));
        gap(historyCard, 8);
        historyCard.addView(action("Export transfer history", false, this::exportTransferHistory));
        card(content, historyCard);

        card(content, label("PRIVACY & SECURITY\nFiles stay on your local network. Trusted devices use pinned TLS and encrypted saved credentials. Unknown devices cannot send files until trusted.",
                13, WHITE, false));
        content.addView(label("Predrop • Version 0.1.0 • Development build", 11, MUTED, false));
    }

    private boolean containsSettingsText(View view, String needle) {
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            return text != null && text.toString().toLowerCase(java.util.Locale.ROOT).contains(needle);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsSettingsText(group.getChildAt(i), needle)) return true;
            }
        }
        return false;
    }

    private void deleteCacheTree(File directory) {
        if (directory == null || !directory.exists()) return;
        File[] files = directory.listFiles();
        if (files != null) for (File file : files) {
            if (file.isDirectory()) deleteCacheTree(file);
            else file.delete();
        }
        directory.delete();
    }

    private long directoryBytes(File directory) {
        if (directory == null || !directory.exists()) return 0L;
        long total = 0L;
        File[] files = directory.listFiles();
        if (files == null) return 0L;
        for (File file : files) {
            if (file.isDirectory()) total += directoryBytes(file);
            else total += Math.max(0L, file.length());
        }
        return total;
    }

    private void exportTransferHistory() {
        List<TransferHistoryStore.Entry> entries = new TransferHistoryStore(this).list();
        StringBuilder report = new StringBuilder("Predrop transfer history\n");
        for (TransferHistoryStore.Entry entry : entries) {
            report.append(entry.direction).append(" | ").append(entry.fileName)
                    .append(" | ").append(formatBytes(entry.bytes)).append(" | ")
                    .append(new java.util.Date(entry.timestamp)).append(" | SHA-256 ")
                    .append(entry.sha256).append('\n');
        }
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, "Predrop transfer history");
        share.putExtra(Intent.EXTRA_TEXT, report.toString());
        startActivity(Intent.createChooser(share, "Export transfer history"));
    }

    private void promptForUsernameIfNeeded() {
        DeviceProfileStore profile = new DeviceProfileStore(this);
        if (profile.hasCustomDisplayName()) {
            if (new TransferPreferences(this).isAutoStartReceiving()) {
                new android.os.Handler(getMainLooper()).postDelayed(this::startReceiving, 500L);
            }
            return;
        }
        android.widget.EditText field = new android.widget.EditText(this);
        field.setSingleLine(true);
        field.setHint("e.g. Predex");
        field.setText(profile.getDisplayName().equals(android.os.Build.MODEL) ? "" : profile.getDisplayName());
        new android.app.AlertDialog.Builder(this)
                .setTitle("Choose your Predrop username")
                .setMessage("This name is shown to nearby devices.")
                .setView(field)
                .setCancelable(false)
                .setPositiveButton("Continue", (dialog, which) -> {
                    String name = field.getText().toString().trim();
                    if (name.isEmpty()) {
                        showMessage("Please enter a username.");
                        promptForUsernameIfNeeded();
                        return;
                    }
                    try {
                        profile.setDisplayName(name);
                        if (new TransferPreferences(this).isAutoStartReceiving()) startReceiving();
                        render();
                    } catch (Exception e) {
                        showMessage("Could not save username: " + e.getMessage());
                        promptForUsernameIfNeeded();
                    }
                })
                .show();
    }

    private void navigate(String page) {
        if (page == null || page.equals(currentPage)) return;
        pageHistory.add(currentPage);
        currentPage = page;
        render();
        if ("Devices".equals(page)) startDiscovery();
    }

    private void startDiscovery() {
        discovery.stop();
        discoveryStatus = "Searching for nearby Predrop usernames…";
        discoveredPeers.clear();
        render();
        discovery.start(new DeviceDiscovery.Listener() {
            @Override public void onDevicesChanged(List<DeviceDiscovery.Peer> peers) {
                discoveredPeers = new ArrayList<>(peers);
                discoveryStatus = peers.isEmpty()
                        ? "No nearby devices yet. Keep both devices on the same Wi-Fi or hotspot and retry."
                        : peers.size() + " nearby device(s) found.";
                if (!isFinishing()) render();
            }
            @Override public void onError(String message) {
                discoveryStatus = message;
                if (!isFinishing()) render();
            }
        });
    }

    private void openPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_FILES);
    }

    private void openSendFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_SEND_FOLDER);
    }

    private void importFolderAsZip(Uri treeUri, int grantedFlags) {
        try {
            getContentResolver().takePersistableUriPermission(
                    treeUri, grantedFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
            showMessage("Could not access the selected folder: " + e.getMessage());
            return;
        }
        Toast.makeText(this, "Preparing folder archive…", Toast.LENGTH_SHORT).show();
        folderWorker.execute(() -> {
            try {
                File inbox = new File(getFilesDir(), "shared_inbox");
                File archive = FolderArchiveBuilder.createZip(this, treeUri, inbox);
                getContentResolver().releasePersistableUriPermission(
                        treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> {
                    boolean added = addUri(Uri.fromFile(archive));
                    currentPage = "Send";
                    render();
                    if (added) {
                        Toast.makeText(this, "Folder added as a ZIP file.", Toast.LENGTH_LONG).show();
                    } else {
                        archive.delete();
                    }
                });
            } catch (Exception e) {
                try { getContentResolver().releasePersistableUriPermission(
                        treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
                runOnUiThread(() -> showMessage("Could not prepare folder: " + e.getMessage()));
            }
        });
    }

    private void openReceiveFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_RECEIVE_FOLDER);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_SEND_FOLDER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importFolderAsZip(data.getData(), data.getFlags());
            return;
        }
        if (requestCode == PICK_RECEIVE_FOLDER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                int availableFlags = data.getFlags();
                boolean canRead = (availableFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0;
                boolean canWrite = (availableFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0;
                if (!canRead || !canWrite) {
                    throw new SecurityException("The selected folder did not grant persistent read and write access.");
                }
                getContentResolver().takePersistableUriPermission(data.getData(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
                getContentResolver().takePersistableUriPermission(data.getData(),
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                new ReceiveLocationStore(this).setTreeUri(data.getData());
                Toast.makeText(this, "Receive folder saved.", Toast.LENGTH_LONG).show();
                render();
            } catch (Exception e) {
                showMessage("Could not save receive folder: " + e.getMessage());
            }
            return;
        }
        if (requestCode != PICK_FILES || resultCode != RESULT_OK || data == null) return;
        try {
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    Uri uri = data.getClipData().getItemAt(i).getUri();
                    if (keepPermission(data, uri)) addUri(uri);
                    else showMessage("Android could not keep access to " + displayName(uri)
                            + ". Please choose it again from the system file picker.");
                }
            } else if (data.getData() != null) {
                if (keepPermission(data, data.getData())) addUri(data.getData());
                else showMessage("Android could not keep access to the selected file. Please choose it again.");
            }
        } catch (Exception e) {
            showMessage("Could not add selected file: " + e.getMessage());
        }
        currentPage = "Send";
        render();
    }

    private boolean keepPermission(Intent data, Uri uri) {
        if (uri == null) return false;
        if (!"content".equals(uri.getScheme())) return false;
        int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
        if (flags == 0) return false;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return true;
        } catch (SecurityException e) {
            android.util.Log.w("Predrop", "Could not persist selected file permission.", e);
            return false;
        }
    }

    private String displayName(Uri uri) {
        String name = uri.getLastPathSegment();
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int index = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) name = c.getString(index);
            }
        } catch (Exception ignored) { }
        if (name == null) return "Selected file";
        if ("file".equals(uri.getScheme()) && name.length() > 37
                && name.substring(0, 36).matches("[0-9a-fA-F-]{36}")
                && name.charAt(36) == '_') {
            name = name.substring(37);
        }
        return name;
    }

    private void showMessage(String message) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Predrop").setMessage(message)
                .setPositiveButton("OK", null).show();
    }

    @Override public void onBackPressed() {
        if (!pageHistory.isEmpty()) {
            currentPage = pageHistory.remove(pageHistory.size() - 1);
            render();
            if ("Devices".equals(currentPage)) startDiscovery();
            return;
        }
        if (!"Home".equals(currentPage)) {
            currentPage = "Home";
            render();
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (discovery != null) discovery.stop();
        folderWorker.shutdownNow();
        super.onDestroy();
    }
}
