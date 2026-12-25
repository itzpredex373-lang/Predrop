package app.predrop.network;

import android.content.Context;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import app.predrop.security.HandshakeReplayGuard;
import app.predrop.security.InstallationIdentityStore;
import app.predrop.security.TrustedDeviceStore;

/** Outbound authenticated connection to one previously trusted Predrop peer. */
public final class TrustedPeerClient {
    private final Context context;
    private final TrustedDeviceStore trustedStore;
    private final LocalTlsIdentity localIdentity;
    private final HandshakeReplayGuard replayGuard = new HandshakeReplayGuard();

    public TrustedPeerClient(Context context, TrustedDeviceStore store) {
        this.context = context.getApplicationContext();
        this.trustedStore = store;
        this.localIdentity = new LocalTlsIdentity(this.context);
    }

    public AuthenticatedTlsSession connect(String host, int port, String peerDeviceId)
            throws Exception {
        if (!trustedStore.isTrusted(peerDeviceId)) {
            throw new SecurityException("Pair this device before connecting.");
        }
        byte[] peerSecret = trustedStore.getPeerSecret(peerDeviceId);
        byte[] peerPin = null;
        SSLSocket socket = null;
        try {
            peerPin = trustedStore.getCertificatePin(peerDeviceId);
            if (peerSecret == null || peerPin == null) {
                throw new SecurityException("Trusted device is missing secure TLS credentials. Pair again.");
            }
            localIdentity.ensureCreated();
            SSLContext tls = PinnedTls.createContext(localIdentity.keyManagers(), peerPin);
            socket = PinnedTls.connect(tls, host, port);
            String localId = new InstallationIdentityStore(context).getOrCreateId();
            return AuthenticatedTlsSession.asClient(
                    socket, localId, peerDeviceId, peerSecret, replayGuard);
        } catch (Exception e) {
            if (socket != null) try { socket.close(); } catch (Exception ignored) { }
            throw e;
        } finally {
            if (peerSecret != null) java.util.Arrays.fill(peerSecret, (byte) 0);
            if (peerPin != null) java.util.Arrays.fill(peerPin, (byte) 0);
        }
    }
}
