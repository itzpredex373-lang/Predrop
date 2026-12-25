package app.predrop.network;

import android.content.Context;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;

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
        LocalTlsIdentity identity = new LocalTlsIdentity(context);
        identity.ensureCreated();
        SSLContext tls = PinnedTls.createContext(
                identity.keyManagers(), scannedPeerTicket.copyCertificatePin());
        SSLSocket socket = PinnedTls.connect(tls, host, port);
        try {
            if (scannedPeerTicket.isExpired(System.currentTimeMillis())) {
                throw new java.security.GeneralSecurityException("Pairing ticket expired during connection.");
            }
            return AuthenticatedTlsSession.asClient(socket, localDeviceId,
                    scannedPeerTicket.deviceId,
                    scannedPeerTicket.copySecretForPairingProtocol(), replayGuard);
        } catch (Exception e) {
            try { socket.close(); } catch (Exception ignored) { }
            throw e;
        }
    }

    /** Blocks for one pairing connection. Bind to a selected local interface, never wildcard. */
    public static AuthenticatedTlsSession acceptOne(
            Context context, String localDeviceId, InetAddress localAddress, int port,
            PairingTicket scannedPeerTicket, HandshakeReplayGuard replayGuard) throws Exception {
        validate(localDeviceId, port, scannedPeerTicket, replayGuard);
        if (!LocalNetworkAddresses.isPrivateLocalAddress(localAddress)) {
            throw new IllegalArgumentException("A reachable local interface address is required.");
        }
        LocalTlsIdentity identity = new LocalTlsIdentity(context);
        identity.ensureCreated();
        SSLContext tls = PinnedTls.createContext(
                identity.keyManagers(), scannedPeerTicket.copyCertificatePin());
        try (SSLServerSocket server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket()) {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(localAddress, port), 1);
            server.setSoTimeout(30_000);
            PinnedTls.configureServerSocket(server);
            SSLSocket socket = (SSLSocket) server.accept();
            try {
                socket.setSoTimeout(10_000);
                PinnedTls.configureServerSocket(socket);
                socket.startHandshake();
                if (scannedPeerTicket.isExpired(System.currentTimeMillis())) {
                    throw new java.security.GeneralSecurityException("Pairing ticket expired during connection.");
                }
                return AuthenticatedTlsSession.asServer(socket, localDeviceId,
                        scannedPeerTicket.deviceId,
                        scannedPeerTicket.copySecretForPairingProtocol(), replayGuard);
            } catch (Exception e) {
                try { socket.close(); } catch (Exception ignored) { }
                throw e;
            }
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
