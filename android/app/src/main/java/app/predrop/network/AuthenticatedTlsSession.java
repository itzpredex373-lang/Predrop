package app.predrop.network;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.net.ssl.SSLSocket;

import app.predrop.security.HandshakeReplayGuard;
import app.predrop.security.SessionCrypto;

/**
 * Mutual HMAC challenge-response over an already certificate-pinned mutual-TLS socket.
 * The TLS socket must have completed startHandshake() before this class is used.
 */
public final class AuthenticatedTlsSession implements AutoCloseable {
    private static final int MAGIC = 0x50524431; // PRD1
    private static final int MAX_ID_BYTES = 128;
    private static final int MAX_CHUNK_BYTES = 64 * 1024;
    private static final int DEFAULT_READ_TIMEOUT_MS = 120_000;
    private final SSLSocket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final byte[] sessionKey;
    private final String localDeviceId;
    private final String peerDeviceId;
    private volatile Runnable closeListener;
    private volatile boolean closed;

    private AuthenticatedTlsSession(SSLSocket socket, byte[] key,
                                    String localDeviceId, String peerDeviceId) throws IOException {
        this.socket = socket;
        this.localDeviceId = localDeviceId;
        this.peerDeviceId = peerDeviceId;
        this.input = new DataInputStream(socket.getInputStream());
        this.output = new DataOutputStream(socket.getOutputStream());
        // Bound idle authenticated sessions so a trusted peer cannot occupy a worker forever.
        socket.setSoTimeout(DEFAULT_READ_TIMEOUT_MS);
        this.sessionKey = key.clone();
    }

    public static AuthenticatedTlsSession asClient(
            SSLSocket socket, String localId, String expectedPeerId, byte[] peerSecret,
            HandshakeReplayGuard replayGuard) throws IOException, GeneralSecurityException {
        validate(socket, localId, expectedPeerId, peerSecret, replayGuard);
        socket.setSoTimeout(10_000);
        DataInputStream in = new DataInputStream(socket.getInputStream());
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        byte[] clientNonce = nonce();
        byte[] serverNonce = null;
        byte[] serverProof = null;
        byte[] clientProof = null;
        byte[] key = null;
        boolean success = false;
        try {
            out.writeInt(MAGIC);
            writeString(out, localId);
            out.write(clientNonce);
            out.flush();

            if (in.readInt() != MAGIC) throw new IOException("Invalid Predrop handshake.");
            String serverId = readString(in);
            if (!expectedPeerId.equals(serverId)) {
                throw new SecurityException("Peer installation identity mismatch.");
            }
            serverNonce = new byte[32];
            in.readFully(serverNonce);
            serverProof = new byte[32];
            in.readFully(serverProof);
            if (!replayGuard.accept(serverId, serverNonce,
                    android.os.SystemClock.elapsedRealtime())) {
                throw new SecurityException("Replayed server handshake nonce.");
            }
            if (!SessionCrypto.verifyProof(peerSecret, localId, serverId,
                    clientNonce, serverNonce, "server", serverProof)) {
                throw new SecurityException("Server authentication failed.");
            }
            clientProof = SessionCrypto.createProof(peerSecret, localId, serverId,
                    clientNonce, serverNonce, "client");
            out.write(clientProof);
            out.flush();
            key = SessionCrypto.deriveSessionKey(peerSecret, localId, serverId,
                    clientNonce, serverNonce);
            AuthenticatedTlsSession session =
                    new AuthenticatedTlsSession(socket, key, localId, expectedPeerId);
            success = true;
            return session;
        } finally {
            Arrays.fill(clientNonce, (byte) 0);
            if (serverNonce != null) Arrays.fill(serverNonce, (byte) 0);
            if (serverProof != null) Arrays.fill(serverProof, (byte) 0);
            if (clientProof != null) Arrays.fill(clientProof, (byte) 0);
            if (key != null) Arrays.fill(key, (byte) 0);
            if (!success) try { socket.close(); } catch (IOException ignored) { }
        }
    }

    public static AuthenticatedTlsSession asServer(
            SSLSocket socket, String localId, String expectedPeerId, byte[] peerSecret,
            HandshakeReplayGuard replayGuard) throws IOException, GeneralSecurityException {
        validate(socket, localId, expectedPeerId, peerSecret, replayGuard);
        socket.setSoTimeout(10_000);
        DataInputStream in = new DataInputStream(socket.getInputStream());
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        byte[] clientNonce = null;
        byte[] serverNonce = null;
        byte[] serverProof = null;
        byte[] clientProof = null;
        byte[] key = null;
        boolean success = false;
        try {
            if (in.readInt() != MAGIC) throw new IOException("Invalid Predrop handshake.");
            String clientId = readString(in);
            if (!expectedPeerId.equals(clientId)) {
                throw new SecurityException("Peer installation identity mismatch.");
            }
            clientNonce = new byte[32];
            in.readFully(clientNonce);
            if (!replayGuard.accept(clientId, clientNonce,
                    android.os.SystemClock.elapsedRealtime())) {
                throw new SecurityException("Replayed client handshake nonce.");
            }

            serverNonce = nonce();
            serverProof = SessionCrypto.createProof(peerSecret, clientId, localId,
                    clientNonce, serverNonce, "server");
            out.writeInt(MAGIC);
            writeString(out, localId);
            out.write(serverNonce);
            out.write(serverProof);
            out.flush();

            clientProof = new byte[32];
            in.readFully(clientProof);
            if (!SessionCrypto.verifyProof(peerSecret, clientId, localId,
                    clientNonce, serverNonce, "client", clientProof)) {
                throw new SecurityException("Client authentication failed.");
            }
            key = SessionCrypto.deriveSessionKey(peerSecret, clientId, localId,
                    clientNonce, serverNonce);
            AuthenticatedTlsSession session =
                    new AuthenticatedTlsSession(socket, key, localId, expectedPeerId);
            success = true;
            return session;
        } finally {
            if (clientNonce != null) Arrays.fill(clientNonce, (byte) 0);
            if (serverNonce != null) Arrays.fill(serverNonce, (byte) 0);
            if (serverProof != null) Arrays.fill(serverProof, (byte) 0);
            if (clientProof != null) Arrays.fill(clientProof, (byte) 0);
            if (key != null) Arrays.fill(key, (byte) 0);
            if (!success) try { socket.close(); } catch (IOException ignored) { }
        }
    }

    /** Send one bounded data chunk. Higher-level protocol must define file metadata and ordering. */
    public synchronized void sendChunk(byte[] data, int offset, int length) throws IOException {
        ensureOpen();
        if (data == null || offset < 0 || length < 0 || length > data.length - offset
                || length > MAX_CHUNK_BYTES) throw new IllegalArgumentException("Invalid transfer chunk.");
        output.writeInt(length);
        output.write(data, offset, length);
        output.flush();
    }

    /** Returns null only for a clean end-of-stream before a new chunk header. */
    public synchronized byte[] receiveChunk() throws IOException {
        ensureOpen();
        // Distinguish a clean EOF before a frame from a truncated 1-3 byte header.
        int first = input.read();
        if (first == -1) return null;
        int second = input.read();
        int third = input.read();
        int fourth = input.read();
        if ((second | third | fourth) < 0) {
            throw new EOFException("Truncated Predrop transfer frame header.");
        }
        int length = ((first & 0xff) << 24) | ((second & 0xff) << 16)
                | ((third & 0xff) << 8) | (fourth & 0xff);
        if (length < 0 || length > MAX_CHUNK_BYTES) {
            throw new IOException("Invalid transfer chunk length.");
        }
        byte[] chunk = new byte[length];
        input.readFully(chunk);
        return chunk;
    }

    public String getLocalDeviceId() { return localDeviceId; }
    public String getPeerDeviceId() { return peerDeviceId; }

    public synchronized void setCloseListener(Runnable listener) {
        this.closeListener = listener;
        if (closed && listener != null) listener.run();
    }

    public boolean isClosed() { return closed || socket.isClosed(); }

    public void setReadTimeout(int timeoutMillis) throws IOException {
        if (timeoutMillis < 0) throw new IllegalArgumentException("Invalid socket timeout.");
        ensureOpen();
        socket.setSoTimeout(timeoutMillis);
    }

    public byte[] copySessionKey() {
        if (closed) throw new IllegalStateException("Session is closed.");
        return sessionKey.clone();
    }

    private void ensureOpen() throws IOException {
        if (closed || socket.isClosed()) throw new IOException("Predrop session is closed.");
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        Arrays.fill(sessionKey, (byte) 0);
        try { socket.close(); } catch (IOException ignored) { }
        Runnable callback = closeListener;
        closeListener = null;
        if (callback != null) callback.run();
    }

    private static void validate(SSLSocket socket, String localId, String peerId,
                                 byte[] secret, HandshakeReplayGuard guard) {
        if (socket == null || !socket.isConnected() || socket.isClosed()
                || localId == null || peerId == null || localId.equals(peerId)
                || secret == null || secret.length < 32 || guard == null) {
            throw new IllegalArgumentException("Invalid Predrop session parameters.");
        }
    }

    private static byte[] nonce() {
        byte[] value = new byte[32];
        new SecureRandom().nextBytes(value);
        return value;
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length < 1 || bytes.length > MAX_ID_BYTES) throw new IOException("Invalid device ID.");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 1 || length > MAX_ID_BYTES) throw new IOException("Invalid device ID length.");
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }
}
