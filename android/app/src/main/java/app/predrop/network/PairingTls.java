package app.predrop.network;

import android.content.Context;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

import app.predrop.security.HandshakeReplayGuard;
import app.predrop.security.PairingTicket;

/** Temporary mutual-TLS handshake used before a peer is added to the trusted-device store. */
public final class PairingTls {
    private PairingTls() { }

    public static AuthenticatedTlsSession connect(
            Context context, String localDeviceId, String host, int port,
            PairingTicket scannedPeerTicket, HandshakeReplayGuard replayGuard) throws Exception {
        validate(localDeviceId, port, scannedPeerTicket, replayGuard);
        byte[] pin = scannedPeerTicket.copyCertificatePin();
        byte[] secret = scannedPeerTicket.copySecretForPairingProtocol();
        SSLSocket socket = null;
        try {
            LocalTlsIdentity identity = new LocalTlsIdentity(context);
            identity.ensureCreated();
            SSLContext tls = PinnedTls.createContext(identity.keyManagers(), pin);
            socket = PinnedTls.connect(tls, host, port);
            if (scannedPeerTicket.isExpired(System.currentTimeMillis())) {
                throw new GeneralSecurityException("Pairing ticket expired during connection.");
            }
            return AuthenticatedTlsSession.asClient(socket, localDeviceId,
                    scannedPeerTicket.deviceId, secret, replayGuard);
        } catch (Exception e) {
            if (socket != null) try { socket.close(); } catch (Exception ignored) { }
            throw e;
        } finally {
            Arrays.fill(secret, (byte) 0);
            Arrays.fill(pin, (byte) 0);
        }
    }

    /** Accepts on every reachable private interface so NSD can resolve any active Wi-Fi/hotspot address. */
    public static AuthenticatedTlsSession acceptOne(
            Context context, String localDeviceId, InetAddress ignoredAddress, int port,
            PairingTicket scannedPeerTicket, HandshakeReplayGuard replayGuard,
            Runnable onListenerReady) throws Exception {
        validate(localDeviceId, port, scannedPeerTicket, replayGuard);
        java.util.List<InetAddress> addresses = LocalNetworkAddresses.getLocalAddresses();
        if (addresses.isEmpty()) throw new IllegalStateException(
                "Connect both devices to the same Wi-Fi or hotspot, then retry.");
        byte[] pin = scannedPeerTicket.copyCertificatePin();
        byte[] secret = scannedPeerTicket.copySecretForPairingProtocol();
        java.util.List<SSLServerSocket> servers = new java.util.ArrayList<>();
        SSLSocket accepted = null;
        long deadline = android.os.SystemClock.elapsedRealtime() + 30_000L;
        try {
            LocalTlsIdentity identity = new LocalTlsIdentity(context);
            identity.ensureCreated();
            SSLContext tls = PinnedTls.createContext(identity.keyManagers(), pin);
            for (InetAddress address : addresses) {
                SSLServerSocket server = null;
                try {
                    server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
                    server.setReuseAddress(true);
                    server.bind(new InetSocketAddress(address, port), 1);
                    server.setSoTimeout(350);
                    PinnedTls.configureServerSocket(server);
                    servers.add(server);
                } catch (Exception bindFailure) {
                    if (server != null) try { server.close(); } catch (Exception ignored) { }
                }
            }
            if (servers.isEmpty()) throw new java.io.IOException(
                    "Predrop could not open a pairing listener on this Wi-Fi/hotspot.");
            // Publish the NSD endpoint only after every reachable socket is bound.
            if (onListenerReady != null) onListenerReady.run();
            while (accepted == null && android.os.SystemClock.elapsedRealtime() < deadline) {
                for (SSLServerSocket server : servers) {
                    try {
                        accepted = (SSLSocket) server.accept();
                        break;
                    } catch (java.net.SocketTimeoutException waiting) {
                        // Check the next interface; the service may have resolved to another address.
                    }
                }
            }
            if (accepted == null) throw new java.net.SocketTimeoutException(
                    "No device connected. Keep both devices on the same Wi-Fi/hotspot and retry.");
            for (SSLServerSocket server : servers) try { server.close(); } catch (Exception ignored) { }
            accepted.setSoTimeout(10_000);
            PinnedTls.configureServerSocket(accepted);
            accepted.startHandshake();
            if (scannedPeerTicket.isExpired(System.currentTimeMillis())) {
                throw new GeneralSecurityException("Pairing ticket expired during connection.");
            }
            return AuthenticatedTlsSession.asServer(accepted, localDeviceId,
                    scannedPeerTicket.deviceId, secret, replayGuard);
        } catch (Exception e) {
            if (accepted != null) try { accepted.close(); } catch (Exception ignored) { }
            throw e;
        } finally {
            for (SSLServerSocket server : servers) try { server.close(); } catch (Exception ignored) { }
            Arrays.fill(secret, (byte) 0);
            Arrays.fill(pin, (byte) 0);
        }
    }

    private static void validate(String localId, int port, PairingTicket peer,
                                 HandshakeReplayGuard replayGuard) throws GeneralSecurityException {
        if (localId == null || !localId.matches("[A-Za-z0-9._:-]{1,128}")
                || peer == null || peer.isExpired(System.currentTimeMillis())
                || localId.equals(peer.deviceId) || port < 1024 || port > 65535
                || replayGuard == null) {
            throw new GeneralSecurityException("Invalid or expired pairing session.");
        }
    }
}
