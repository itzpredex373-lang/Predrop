package app.predrop.network;

import android.content.Context;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

import app.predrop.security.HandshakeReplayGuard;
import app.predrop.security.TrustedDeviceStore;

/**
 * Local-interface-only mutual TLS server. It accepts connections only from certificates
 * already pinned to trusted devices, then verifies a fresh HMAC session proof.
 */
public final class TrustedPeerServer implements AutoCloseable {
    public static final int DEFAULT_PORT = 45821;

    public interface Listener {
        void onAuthenticatedSession(TrustedDeviceStore.TrustedDevice peer,
                                    AuthenticatedTlsSession session);
        void onRejectedConnection(String reason);
        void onServerError(String reason);
    }

    private final Context context;
    private final TrustedDeviceStore trustedStore;
    private final LocalTlsIdentity localIdentity;
    private final HandshakeReplayGuard replayGuard = new HandshakeReplayGuard();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicInteger activeSessionCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private final List<SSLServerSocket> servers = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Set<AuthenticatedTlsSession>> activeSessions = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private Listener listener;

    public TrustedPeerServer(Context context, TrustedDeviceStore store) {
        this.context = context.getApplicationContext();
        this.trustedStore = store;
        this.localIdentity = new LocalTlsIdentity(this.context);
    }

    public synchronized void start(int port, Listener callback) throws Exception {
        if (running.get()) return;
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("Invalid Predrop port.");
        if (callback == null) throw new IllegalArgumentException("Listener is required.");
        listener = callback;
        localIdentity.ensureCreated();
        SSLContext tls = PinnedTls.createTrustedPeersServerContext(
                localIdentity.keyManagers(), trustedStore);

        List<InetAddress> addresses = localAddresses();
        if (addresses.isEmpty()) throw new IllegalStateException("No active local network interface is available.");

        running.set(true);
        int bound = 0;
        for (InetAddress address : addresses) {
            SSLServerSocket server = null;
            try {
                server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
                server.setReuseAddress(true);
                server.bind(new java.net.InetSocketAddress(address, port), 16);
                PinnedTls.configureServerSocket(server);
                servers.add(server);
                final SSLServerSocket boundServer = server;
                workers.execute(() -> acceptLoop(boundServer));
                bound++;
            } catch (Exception e) {
                if (server != null) try { server.close(); } catch (Exception ignored) { }
            }
        }
        if (bound == 0) {
            running.set(false);
            throw new IllegalStateException("Predrop could not bind to any local network interface.");
        }
    }

    public boolean isRunning() { return running.get(); }

    private void acceptLoop(SSLServerSocket server) {
        while (running.get() && !server.isClosed()) {
            SSLSocket socket = null;
            try {
                socket = (SSLSocket) server.accept();
                socket.setSoTimeout(10_000);
                PinnedTls.configureServerSocket(socket);
                socket.startHandshake();
                String peerId = identifyPeer(socket);
                if (peerId == null) throw new SecurityException("Peer certificate is not trusted.");
                byte[] secret = trustedStore.getPeerSecret(peerId);
                if (secret == null) throw new SecurityException("Trusted peer credential is unavailable.");
                AuthenticatedTlsSession session;
                try {
                    session = AuthenticatedTlsSession.asServer(
                            socket, localInstallationId(), peerId, secret, replayGuard);
                } finally {
                    java.util.Arrays.fill(secret, (byte) 0);
                }
                TrustedDeviceStore.TrustedDevice peer = findPeer(peerId);
                if (peer == null) {
                    session.close();
                    throw new SecurityException("Trusted peer record was removed.");
                }
                if (!registerSession(peer.deviceId, session)) {
                    session.close();
                    throw new SecurityException("Predrop concurrent session limit reached.");
                }
                socket = null; // Ownership moves to AuthenticatedTlsSession.
                try {
                    listener.onAuthenticatedSession(peer, session);
                } catch (RuntimeException callbackError) {
                    session.close();
                    throw callbackError;
                }
            } catch (java.net.SocketException e) {
                if (running.get()) listener.onRejectedConnection("Connection closed: " + e.getMessage());
            } catch (Exception e) {
                if (socket != null) try { socket.close(); } catch (Exception ignored) { }
                listener.onRejectedConnection(e.getMessage() == null ? "Connection rejected." : e.getMessage());
            }
        }
    }

    private synchronized boolean registerSession(String peerId, AuthenticatedTlsSession session) {
        if (activeSessionCount.get() >= 8) return false;
        Set<AuthenticatedTlsSession> sessions = activeSessions.get(peerId);
        if (sessions == null) {
            Set<AuthenticatedTlsSession> created = Collections.newSetFromMap(
                    new ConcurrentHashMap<AuthenticatedTlsSession, Boolean>());
            Set<AuthenticatedTlsSession> existing = activeSessions.get(peerId);
            if (existing == null) {
                activeSessions.put(peerId, created);
                sessions = created;
            } else {
                sessions = existing;
            }
        }
        if (sessions.size() >= 2) return false;
        sessions.add(session);
        activeSessionCount.incrementAndGet();
        final Set<AuthenticatedTlsSession> registeredSessions = sessions;
        session.setCloseListener(() -> {
            synchronized (TrustedPeerServer.this) {
                registeredSessions.remove(session);
                activeSessionCount.decrementAndGet();
                if (registeredSessions.isEmpty()
                        && activeSessions.get(peerId) == registeredSessions) {
                    activeSessions.remove(peerId);
                }
            }
        });
        return true;
    }

    public void closeSessionsForPeer(String peerId) {
        closeSessionsForPeer(peerId, null);
    }

    public void closeSessionsForPeer(String peerId, AuthenticatedTlsSession except) {
        Set<AuthenticatedTlsSession> sessions = activeSessions.get(peerId);
        if (sessions == null) return;
        for (AuthenticatedTlsSession active : new ArrayList<>(sessions)) {
            if (active != except) active.close();
        }
    }

    private String identifyPeer(SSLSocket socket) throws Exception {
        java.security.cert.Certificate[] chain = socket.getSession().getPeerCertificates();
        if (chain.length == 0 || !(chain[0] instanceof X509Certificate)) return null;
        byte[] actual = PinnedTls.certificatePin((X509Certificate) chain[0]);
        try {
            for (TrustedDeviceStore.TrustedDevice peer : trustedStore.listTrustedDevices()) {
                byte[] expected = trustedStore.getCertificatePin(peer.deviceId);
                if (expected != null) {
                    boolean match = java.security.MessageDigest.isEqual(actual, expected);
                    java.util.Arrays.fill(expected, (byte) 0);
                    if (match) return peer.deviceId;
                }
            }
            return null;
        } finally {
            java.util.Arrays.fill(actual, (byte) 0);
        }
    }

    private TrustedDeviceStore.TrustedDevice findPeer(String id) {
        for (TrustedDeviceStore.TrustedDevice peer : trustedStore.listTrustedDevices()) {
            if (peer.deviceId.equals(id)) return peer;
        }
        return null;
    }

    private String localInstallationId() {
        return new app.predrop.security.InstallationIdentityStore(context).getOrCreateId();
    }

    private static List<InetAddress> localAddresses() throws Exception {
        return LocalNetworkAddresses.getLocalAddresses();
    }

    @Override public synchronized void close() {
        running.set(false);
        synchronized (servers) {
            for (ServerSocket server : servers) try { server.close(); } catch (Exception ignored) { }
            servers.clear();
        }
        for (Set<AuthenticatedTlsSession> sessions : new ArrayList<>(activeSessions.values())) {
            for (AuthenticatedTlsSession session : new ArrayList<>(sessions)) session.close();
        }
        activeSessions.clear();
        workers.shutdownNow();
    }
}
