package app.predrop;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.predrop.security.TrustedDeviceStore;\nimport app.predrop.network.DeviceDiscovery;\nimport app.predrop.transfer.PendingFileQueue;

import java.util.ArrayList;
import java.util.List;

/** Main native Predrop interface. Network transfer is deliberately kept in dedicated services. */
public class MainActivity extends Activity {
    private static final int NAVY = Color.rgb(11, 18, 32);
    private static final int PANEL = Color.rgb(20, 32, 50);
    private static final int MINT = Color.rgb(116, 224, 189);
    private static final int MUTED = Color.rgb(151, 166, 187);
    private static final int WHITE = Color.WHITE;
    private static final int PICK_FILES = 101;
    private final List<Uri> queuedUris = new ArrayList<>();
    private LinearLayout content;
    private TrustedDeviceStore trustedStore;\n    private PendingFileQueue pendingQueue;
    private String currentPage = "Home";\n    private DeviceDiscovery discovery;\n    private List<DeviceDiscovery.Peer> discoveredPeers = new ArrayList<>();\n    private String discoveryStatus = "Discovery has not started.";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        trustedStore = new TrustedDeviceStore(this);
        handleIncomingShare(getIntent());
        render();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingShare(intent);
        render();
    }

    private void handleIncomingShare(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) addUri(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> items = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (items != null) for (Uri uri : items) addUri(uri);
        }
    }

    private void addUri(Uri uri) {
        if (uri != null && !queuedUris.contains(uri)) {\n            queuedUris.add(uri);\n            if (pendingQueue != null) pendingQueue.add(uri);\n        }
    }

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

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
        View v = new View(this);
        parent.addView(v, params(dp(height)));
    }

    private void card(LinearLayout parent, View child) {
        LinearLayout shell = column();
        shell.setPadding(dp(16), dp(16), dp(16), dp(16));
        shell.setBackgroundTintList(ColorStateList.valueOf(PANEL));
        shell.setBackground(getDrawable(android.R.drawable.dialog_holo_dark_frame));
        shell.addView(child);
        LinearLayout.LayoutParams p = params(-2);
        p.bottomMargin = dp(12);
        parent.addView(shell, p);
    }

    private Button action(String title, boolean primary, Runnable callback) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.rgb(8, 35, 27) : WHITE);
        b.setBackgroundTintList(ColorStateList.valueOf(primary ? MINT : Color.rgb(43, 59, 79)));
        b.setOnClickListener(v -> callback.run());
        return b;
    }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(NAVY);
        LinearLayout root = column();
        root.setPadding(dp(20), dp(28), dp(20), dp(24));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = label("◈  Predrop", 21, WHITE, true);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(label("LOCAL • PRIVATE", 10, MINT, true));
        root.addView(top);
        gap(root, 28);

        content = column();
        switch (currentPage) {
            case "Send": renderSend(); break;
            case "Transfers": renderTransfers(); break;
            case "Devices": renderDevices(); break;
            case "Settings": renderSettings(); break;
            default: renderHome();
        }
        root.addView(content, params(-2));
        gap(root, 18);

        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER);
        String[] pages = {"Home", "Send", "Transfers", "Devices", "Settings"};
        for (String page : pages) {
            Button tab = new Button(this);
            tab.setText(page);
            tab.setAllCaps(false);
            tab.setTextSize(10);
            tab.setMinWidth(0);
            tab.setPadding(dp(5), 0, dp(5), 0);
            tab.setTextColor(currentPage.equals(page) ? MINT : MUTED);
            tab.setBackgroundTintList(ColorStateList.valueOf(NAVY));
            tab.setOnClickListener(v -> { currentPage = page; render(); });
            nav.addView(tab, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        root.addView(nav);
        setContentView(scroll);
    }

    private void heading(String title, String subtitle) {
        content.addView(label(title, 32, WHITE, true));
        gap(content, 8);
        content.addView(label(subtitle, 14, MUTED, false));
        gap(content, 24);
    }

    private void renderHome() {
        heading("Share without limits.", "Send files directly between devices on your local network.");
        LinearLayout summary = column();
        summary.addView(label("READY TO SEND", 11, MINT, true));
        gap(summary, 8);
        summary.addView(label(queuedUris.size() + " file(s) waiting in your send queue", 17, WHITE, true));
        gap(summary, 6);
        summary.addView(label("No cloud storage. No account. Your files stay on your devices.", 12, MUTED, false));
        card(content, summary);
        content.addView(action("Choose files", true, this::openPicker), params(-2));
        gap(content, 10);
        content.addView(action("View trusted devices", false, () -> { currentPage = "Devices"; render(); }), params(-2));
        gap(content, 22);
        content.addView(label("HOW IT WORKS", 11, MINT, true));
        gap(content, 10);
        content.addView(label("1. Connect both devices to the same reachable local network.\n\n2. Pair and approve the other Predrop device.\n\n3. Select files and approve the incoming transfer.", 14, WHITE, false));
        gap(content, 20);
        gap(content, 18);\n        content.addView(action("Find Predrop devices", false, this::startDiscovery), params(-2));\n        gap(content, 8);\n        content.addView(label(discoveryStatus, 12, MUTED, false));\n        for (DeviceDiscovery.Peer peer : discoveredPeers) {\n            gap(content, 8);\n            content.addView(label(peer.name + "  •  " + peer.host + ":" + peer.port, 13, WHITE, false));\n        }\n        gap(content, 10);\n        content.addView(label("Discovery finds Predrop advertisements only. Pairing and the secure transfer server are still being implemented.", 12, MUTED, false));
    }

    private void renderSend() {
        heading("Send files", "Choose one or more files. They will stay queued until a secure connection is available.");
        content.addView(action("Browse files", true, this::openPicker), params(-2));
        gap(content, 16);
        content.addView(label("QUEUED FILES  •  " + queuedUris.size(), 11, MINT, true));
        gap(content, 8);
        if (queuedUris.isEmpty()) content.addView(label("No files selected yet.", 14, MUTED, false));
        for (Uri uri : queuedUris) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(label(displayName(uri), 13, WHITE, false), new LinearLayout.LayoutParams(0, -2, 1));
            Button remove = action("Remove", false, () -> { queuedUris.remove(uri); pendingQueue.remove(uri); render(); });
            row.addView(remove);
            content.addView(row, params(-2));
        }
        gap(content, 16);
        content.addView(label("Transfer starts only after a peer is discovered, paired and approved. No transfer is claimed as complete yet.", 12, MUTED, false));
    }

    private void renderTransfers() {
        heading("Transfers", "Track active and completed file transfers.");
        card(content, label("No active transfers", 17, WHITE, true));
        content.addView(label("The transfer engine, pause/resume and integrity verification are not connected yet.", 13, MUTED, false));
    }

    private void renderDevices() {
        heading("Your devices", "Predrop devices discovered on your local network.");\n        content.addView(action("Refresh nearby devices", true, this::startDiscovery), params(-2));\n        gap(content, 12);\n        content.addView(label(discoveryStatus, 12, MUTED, false));\n        for (DeviceDiscovery.Peer peer : discoveredPeers) {\n            gap(content, 8);\n            content.addView(label(peer.name + "\\n" + peer.host + ":" + peer.port, 14, WHITE, true));\n        }\n        gap(content, 18);
        content.addView(label("TRUSTED DEVICES", 11, MINT, true));
        gap(content, 10);
        try {
            List<TrustedDeviceStore.TrustedDevice> devices = trustedStore.listTrustedDevices();
            if (devices.isEmpty()) content.addView(label("No trusted devices yet. Pairing has not been implemented.", 13, MUTED, false));
            for (TrustedDeviceStore.TrustedDevice device : devices) {
                LinearLayout item = column();
                item.addView(label(device.displayName, 16, WHITE, true));
                item.addView(label(device.deviceId, 11, MUTED, false));
                item.addView(label("Auto Accept: " + (device.autoAccept ? "ON" : "OFF"), 12, device.autoAccept ? MINT : MUTED, false));
                gap(item, 8);
                item.addView(action(device.autoAccept ? "Turn Auto Accept off" : "Turn Auto Accept on",
                        false, () -> {
                            try { trustedStore.setAutoAccept(device.deviceId, !device.autoAccept); render(); }
                            catch (Exception e) { showMessage("Could not change Auto Accept: " + e.getMessage()); }
                        }));
                item.addView(action("Remove trust", false, () -> {
                    try { trustedStore.removeTrustedDevice(device.deviceId); render(); }
                    catch (Exception e) { showMessage("Could not remove trust: " + e.getMessage()); }
                }));
                card(content, item);
            }
        } catch (Exception e) {
            content.addView(label("Secure device storage is unavailable. Trust actions are disabled.", 13, Color.rgb(255, 150, 130), false));
        }
        gap(content, 12);
        content.addView(label("Unknown devices will never be auto-accepted. Pairing and remote trust revocation are still pending.", 12, MUTED, false));
    }

    private void renderSettings() {
        heading("Settings", "Predrop keeps sharing local and under your control.");
        card(content, label("Privacy\nNo account, cloud upload or external relay is part of the design.", 14, WHITE, false));
        card(content, label("Security\nEncrypted local trust storage is present. Authenticated network transport and pairing are still pending.", 14, WHITE, false));
        card(content, label("Storage\nFiles are selected through Android's system document picker. Predrop does not request broad storage access.", 14, WHITE, false));
        content.addView(label("Version 0.1.0 • Development build", 12, MUTED, false));
    }

    private void openPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_FILES);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_FILES || resultCode != RESULT_OK || data == null) return;
        try {
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    Uri uri = data.getClipData().getItemAt(i).getUri();
                    keepPermission(data, uri);
                    addUri(uri);
                }
            } else if (data.getData() != null) {
                keepPermission(data, data.getData());
                addUri(data.getData());
            }
        } catch (Exception ignored) { }
        currentPage = "Send";
        render();
    }

    private void keepPermission(Intent data, Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) { }
    }

    private String displayName(Uri uri) {
        String name = uri.getLastPathSegment();
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int index = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) name = c.getString(index);
            }
        } catch (Exception ignored) { }
        return name == null ? "Selected file" : name;
    }

    private void startDiscovery() {\n        discoveryStatus = "Searching for Predrop devices…";\n        discoveredPeers.clear();\n        render();\n        discovery.start(new DeviceDiscovery.Listener() {\n            @Override public void onDevicesChanged(List<DeviceDiscovery.Peer> peers) {\n                discoveredPeers = new ArrayList<>(peers);\n                discoveryStatus = peers.isEmpty() ? "No Predrop devices found yet." : peers.size() + " Predrop device(s) found.";\n                if (!isFinishing()) render();\n            }\n            @Override public void onError(String message) {\n                discoveryStatus = message;\n                if (!isFinishing()) render();\n            }\n        });\n    }\n\n    @Override protected void onDestroy() {\n        if (discovery != null) discovery.stop();\n        super.onDestroy();\n    }\n\n    private void showMessage(String message) {
        new android.app.AlertDialog.Builder(this).setTitle("Predrop").setMessage(message)
                .setPositiveButton("OK", null).show();
    }
}
