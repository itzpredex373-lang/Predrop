package app.predrop.pairing;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.predrop.network.AuthenticatedTlsSession;
import app.predrop.network.LocalTlsIdentity;
import app.predrop.network.PairingTls;
import app.predrop.security.HandshakeReplayGuard;
import app.predrop.security.InstallationIdentityStore;
import app.predrop.security.DeviceProfileStore;
import app.predrop.security.PairingApprovalCoordinator;
import app.predrop.security.PairingTicket;
import app.predrop.security.PairingTicketReplayStore;
import app.predrop.security.TrustedDeviceStore;

/** Secure QR pairing with automatic code verification and explicit Add Trusted Device approval. */
public final class PairingActivity extends Activity {
    private static final int SCAN_QR = 73;
    private static final int PAIRING_PORT = 45822;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private TextView localAddressLabel;
    private ImageView qrImage;
    private PairingAdvertiser pairingAdvertiser;
    private PairingDeviceDiscovery pairingDiscovery;
    private Button createButton;
    private Button scanButton;
    private Button waitButton;
    private Button connectButton;
    private Button trustButton;
    private Button rejectButton;
    private PairingTicket localTicket;
    private PairingTicket peerTicket;
    private PairingApprovalCoordinator coordinator;
    private AuthenticatedTlsSession session;
    private boolean serverRole;
    private boolean authenticated;
    private String localId;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        localId = new InstallationIdentityStore(this).getOrCreateId();
        buildUi();
        showLocalAddresses();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(11, 18, 32));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(22), dp(20), dp(26));
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                view.setPadding(24, 24 + bars.top, 24, 28 + bars.bottom);
                return insets;
            });
        }
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Connect a device");
        title.setTextSize(30);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        status = new TextView(this);
        status.setText("Pair securely over your local Wi-Fi. Each device scans the other's QR once; no numeric code needs to be entered.");
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(14);
        status.setPadding(dp(15), dp(13), dp(15), dp(13));
        GradientDrawable statusCard = new GradientDrawable();
        statusCard.setColor(Color.rgb(20, 32, 50));
        statusCard.setCornerRadius(dp(18));
        statusCard.setStroke(dp(1), Color.argb(28, 190, 220, 230));
        status.setBackground(statusCard);
        root.addView(status);
        localAddressLabel = new TextView(this);
        localAddressLabel.setTextColor(Color.rgb(116, 224, 189));
        localAddressLabel.setTextSize(13);
        localAddressLabel.setPadding(dp(4), dp(12), dp(4), dp(8));
        root.addView(localAddressLabel);

        createButton = button("Create my QR code", () -> createInitialTicket());
        root.addView(createButton);
        scanButton = button("Scan the other device's QR", () -> startActivityForResult(
                new Intent(this, QrScanActivity.class), SCAN_QR));
        root.addView(scanButton);

        qrImage = new ImageView(this);
        qrImage.setAdjustViewBounds(true);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(-1, dp(280));
        qrParams.topMargin = dp(12);
        root.addView(qrImage, qrParams);

        waitButton = button("Waiting for partner…", () -> waitForPartner());
        root.addView(waitButton);
        waitButton.setVisibility(android.view.View.GONE);
        connectButton = button("Retry connection", () -> connectToPartner());
        root.addView(connectButton);
        connectButton.setVisibility(android.view.View.GONE);

        trustButton = button("Add trusted device", () -> confirmAddTrustedDevice());
        root.addView(trustButton);
        rejectButton = button("Reject pairing", () -> rejectPairing());
        root.addView(rejectButton);
        trustButton.setEnabled(false);
        rejectButton.setEnabled(false);
        waitButton.setEnabled(false);
        connectButton.setEnabled(false);
        setContentView(scroll);
    }

    private Button button(String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setMinHeight(dp(54));
        b.setPadding(dp(18), dp(12), dp(18), dp(12));
        b.setStateListAnimator(null);
        b.setElevation(dp(2));
        GradientDrawable shape = new GradientDrawable();
        boolean primary = title.toLowerCase(java.util.Locale.ROOT).contains("create")
                || title.toLowerCase(java.util.Locale.ROOT).contains("approve");
        shape.setColor(primary ? Color.rgb(116, 224, 189) : Color.rgb(39, 54, 74));
        shape.setCornerRadius(dp(15));
        android.graphics.drawable.RippleDrawable ripple = new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(Color.argb(55, 255, 255, 255)), shape, null);
        b.setBackground(ripple);
        if (primary) b.setTextColor(Color.rgb(8, 35, 27));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(9);
        lp.bottomMargin = dp(5);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void createInitialTicket() {
        try {
            byte[] pin = new LocalTlsIdentity(this).certificatePin();
            try {
                localTicket = PairingTicket.create(localId, new DeviceProfileStore(this).getDisplayName(),
                        System.currentTimeMillis(), pin);
            } finally {
                java.util.Arrays.fill(pin, (byte) 0);
            }
            showTicket(localTicket, "Let the other device scan this QR. It will display a reciprocal QR for you to scan.");
            serverRole = false;
            createButton.setEnabled(false);
        } catch (Exception e) {
            showError("Could not create pairing QR: " + e.getMessage());
        }
    }

    private void showTicket(PairingTicket ticket, String message) throws Exception {
        qrImage.setImageBitmap(QrCodeGenerator.create(ticket.encode(), 760));
        status.setText(message);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != SCAN_QR || resultCode != RESULT_OK || data == null) return;
        String value = data.getStringExtra(QrScanActivity.EXTRA_QR_VALUE);
        PairingTicket scanned = null;
        try {
            scanned = PairingTicket.decode(value, System.currentTimeMillis());
            byte[] nonce = scanned.copyNonce();
            boolean fresh;
            try {
                fresh = new PairingTicketReplayStore(this).consume(
                        nonce, System.currentTimeMillis());
            } finally {
                java.util.Arrays.fill(nonce, (byte) 0);
            }
            if (!fresh) throw new SecurityException("This pairing QR has already been used on this device.");
            if (localId.equals(scanned.deviceId)) throw new SecurityException("This is your own device QR.");
            if (localTicket == null) {
                byte[] localPin = new LocalTlsIdentity(this).certificatePin();
                try {
                    localTicket = PairingTicket.createReciprocal(localId,
                            new DeviceProfileStore(this).getDisplayName(),
                            System.currentTimeMillis(), scanned, localPin);
                } finally {
                    java.util.Arrays.fill(localPin, (byte) 0);
                }
                peerTicket = scanned;
                serverRole = true;
                showTicket(localTicket, "Pairing with " + scanned.displayName + " (" + scanned.deviceId
                        + "). Ask that device to scan this reciprocal QR, then wait for its connection.");
                waitButton.setEnabled(true);
                createButton.setEnabled(false);
                // The reciprocal QR is ready; start listening automatically so no extra tap is needed.
                waitForPartner();
            } else {
                peerTicket = scanned;
                serverRole = false;
                coordinator = new PairingApprovalCoordinator(peerTicket, System.currentTimeMillis());
                qrImage.setImageBitmap(null);
                status.setText("Pairing with @" + peerTicket.displayName
                        + ". Finding this username nearby…");
                connectButton.setEnabled(true);
                findPartnerByUsername();
                createButton.setEnabled(false);
            }
        } catch (Exception e) {
            if (scanned != null && scanned != peerTicket) scanned.destroy();
            showError("Pairing QR rejected: " + e.getMessage());
        }
    }

    private void waitForPartner() {
        if (!serverRole || peerTicket == null) return;
        waitButton.setEnabled(false);
        status.setText("Your pairing username is visible nearby. Waiting for the other device…");
        worker.execute(() -> {
            try {
                InetAddress address = firstLocalAddress();
                AuthenticatedTlsSession established = PairingTls.acceptOne(
                        this, localId, address, PAIRING_PORT, peerTicket, new HandshakeReplayGuard(),
                        () -> runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            pairingAdvertiser = new PairingAdvertiser(this);
                            pairingAdvertiser.start(this, PAIRING_PORT,
                                    message -> runOnUiThread(() -> status.setText(message)));
                            status.setText("Ready. Keep this screen open while the other device connects.");
                        }));
                runOnUiThread(() -> onAuthenticated(established));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    waitButton.setEnabled(true);
                    waitButton.setVisibility(android.view.View.VISIBLE);
                    showError("Pairing connection failed: " + e.getMessage());
                });
            }
        });
    }

    private void connectToPartner() {
        if (serverRole || peerTicket == null) return;
        findPartnerByUsername();
    }

    private void findPartnerByUsername() {
        if (serverRole || peerTicket == null) return;
        connectButton.setEnabled(false);
        connectButton.setVisibility(android.view.View.GONE);
        status.setText("Finding @" + peerTicket.displayName + " nearby…");
        if (pairingDiscovery != null) pairingDiscovery.stop();
        pairingDiscovery = new PairingDeviceDiscovery(this);
        pairingDiscovery.find(peerTicket.deviceId, new PairingDeviceDiscovery.Callback() {
            @Override public void onFound(String displayName, String host, int port) {
                if (isFinishing() || peerTicket == null) return;
                status.setText("Found @" + displayName + ". Connecting securely…");
                worker.execute(() -> {
                    try {
                        AuthenticatedTlsSession established = PairingTls.connect(
                                PairingActivity.this, localId, host, port, peerTicket,
                                new HandshakeReplayGuard());
                        runOnUiThread(() -> onAuthenticated(established));
                    } catch (Exception e) {
                        runOnUiThread(() -> {
                            connectButton.setEnabled(true);
                            connectButton.setVisibility(android.view.View.VISIBLE);
                            showError("Could not connect to @" + displayName
                                    + ". Keep both devices awake on the same Wi-Fi/hotspot and tap Find again.");
                        });
                    }
                });
            }
            @Override public void onFailure(String message) {
                if (isFinishing()) return;
                connectButton.setEnabled(true);
                connectButton.setVisibility(android.view.View.VISIBLE);
                status.setText(message);
            }
        });
    }

    private void onAuthenticated(AuthenticatedTlsSession established) {
        session = established;
        try {
            coordinator = new PairingApprovalCoordinator(peerTicket, System.currentTimeMillis());
            coordinator.peerConfirmed(System.currentTimeMillis());
            authenticated = true;
            trustButton.setEnabled(true);
            rejectButton.setEnabled(true);
            waitButton.setEnabled(false);
            connectButton.setEnabled(false);
            status.setText("Secure connection established. Tap Add trusted device to save this device.");
        } catch (Exception e) {
            established.close();
            showError("Could not complete pairing authentication: " + e.getMessage());
        }
    }

    private void confirmAddTrustedDevice() {
        if (!authenticated || session == null || coordinator == null) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Are you sure?")
                .setMessage("Add @" + (peerTicket == null ? "Predrop device" : peerTicket.displayName)
                        + " to your trusted devices? You can reconnect later without scanning again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Yes, add device", (dialog, which) -> approveAndTrust())
                .show();
    }

    private void approveAndTrust() {
        if (!authenticated || session == null || coordinator == null || peerTicket == null) return;
        final String supplied;
        try { supplied = peerTicket.confirmationCode(); }
        catch (Exception e) { showError("Could not verify secure pairing: " + e.getMessage()); return; }
        try {
            coordinator.approveLocally(supplied, System.currentTimeMillis());
        } catch (Exception e) {
            showError(e.getMessage());
            return;
        }
        trustButton.setEnabled(false);
        rejectButton.setEnabled(false);
        status.setText("Waiting for the other device's explicit approval…");
        worker.execute(() -> {
            try {
                boolean bothApproved = PairingApprovalExchange.exchange(session, supplied, true);
                if (!bothApproved) throw new SecurityException("The other device rejected pairing.");
                coordinator.peerApprovalReceived(System.currentTimeMillis());
                coordinator.commitTrust(new TrustedDeviceStore(this), System.currentTimeMillis());
                runOnUiThread(() -> {
                    status.setText("Device trusted. Future reconnects can use secure credentials.");
                    if (localTicket != null) localTicket.destroy();
                    if (peerTicket != null) peerTicket.destroy();
                    session.close();
                    session = null;
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> showError("Pairing was not saved: " + e.getMessage()));
                if (session != null) session.close();
            }
        });
    }

    private void rejectPairing() {
        if (session != null && authenticated) {
            String resolvedCode;
            try { resolvedCode = peerTicket == null ? "" : peerTicket.confirmationCode(); }
            catch (Exception ignored) { resolvedCode = ""; }
            final String code = resolvedCode;
            worker.execute(() -> {
                try { PairingApprovalExchange.exchange(session, code, false); }
                catch (Exception ignored) { }
                session.close();
                if (localTicket != null) localTicket.destroy();
                if (peerTicket != null) peerTicket.destroy();
                runOnUiThread(this::finish);
            });
        } else {
            if (coordinator != null) coordinator.reject();
            if (localTicket != null) localTicket.destroy();
            if (peerTicket != null) peerTicket.destroy();
            finish();
        }
    }

    private void showLocalAddresses() {
        localAddressLabel.setText("PAIRING AS  @" + new DeviceProfileStore(this).getDisplayName()
                + "\nBoth devices must stay awake and connected to the same Wi-Fi or hotspot during pairing.");
    }

    private InetAddress firstLocalAddress() throws Exception {
        java.util.List<InetAddress> addresses =
                app.predrop.network.LocalNetworkAddresses.getLocalAddresses();
        for (InetAddress address : addresses) {
            if (address.getAddress().length == 4) return address;
        }
        if (!addresses.isEmpty()) return addresses.get(0);
        throw new IllegalStateException("Connect both devices to the same reachable Wi-Fi, hotspot or USB network.");
    }

    private void showError(String message) {
        status.setText(message == null ? "Pairing failed." : message);
    }

    @Override protected void onDestroy() {
        if (pairingAdvertiser != null) pairingAdvertiser.stop();
        if (pairingDiscovery != null) pairingDiscovery.stop();
        if (session != null) session.close();
        if (localTicket != null) localTicket.destroy();
        if (peerTicket != null) peerTicket.destroy();
        worker.shutdownNow();
        super.onDestroy();
    }
}
