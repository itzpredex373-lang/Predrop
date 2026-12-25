package app.predrop.network;

import java.net.Socket;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Locale;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;

/**
 * TLS 1.2+ context builder with exact SHA-256 certificate pins.
 *
 * The pairing layer must exchange and mutually confirm these pins before use.
 * This class intentionally has no trust-all mode and does not fall back to cleartext.
 * Pass KeyManagers backed by a per-installation Android Keystore certificate to enable
 * mutual TLS; the server must require client authentication.
 */
public final class PinnedTls {
    private PinnedTls() { }

    public static SSLContext createContext(
            javax.net.ssl.KeyManager[] localIdentity,
            final byte[] expectedPeerCertificateSha256)
            throws GeneralSecurityExceptionCompat {
        if (expectedPeerCertificateSha256 == null || expectedPeerCertificateSha256.length != 32) {
            throw new GeneralSecurityExceptionCompat("A 32-byte paired certificate pin is required.");
        }
        X509TrustManager pinningTrustManager = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                verifyPinnedChain(chain, expectedPeerCertificateSha256);
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                    throws CertificateException {
                verifyPinnedChain(chain, expectedPeerCertificateSha256);
            }
            @Override public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(localIdentity, new X509TrustManager[]{pinningTrustManager},
                    new java.security.SecureRandom());
            return context;
        } catch (NoSuchAlgorithmException | KeyManagementException e) {
            throw new GeneralSecurityExceptionCompat("Could not initialize pinned TLS.", e);
        }
    }

    /** Server trust manager accepts only certificates explicitly pinned in the local trust store. */
    public static SSLContext createTrustedPeersServerContext(
            javax.net.ssl.KeyManager[] localIdentity,
            final app.predrop.security.TrustedDeviceStore store)
            throws GeneralSecurityExceptionCompat {
        if (store == null) throw new GeneralSecurityExceptionCompat("Trusted-device store is required.");
        X509TrustManager trust = new X509TrustManager() {
            private void verify(X509Certificate[] chain) throws CertificateException {
                if (chain == null || chain.length == 0 || chain.length > 8) {
                    throw new CertificateException("Peer certificate chain is missing.");
                }
                X509Certificate leaf = chain[0];
                leaf.checkValidity();
                byte[] actual = null;
                try {
                    actual = MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
                    boolean matched = false;
                    for (app.predrop.security.TrustedDeviceStore.TrustedDevice device : store.listTrustedDevices()) {
                        byte[] expected = store.getCertificatePin(device.deviceId);
                        try {
                            if (expected != null && MessageDigest.isEqual(actual, expected)) matched = true;
                        } finally {
                            if (expected != null) Arrays.fill(expected, (byte) 0);
                        }
                    }
                    if (!matched) throw new CertificateException("Untrusted Predrop device certificate.");
                } catch (CertificateException e) {
                    throw e;
                } catch (Exception e) {
                    throw new CertificateException("Could not check trusted device pins.", e);
                } finally {
                    if (actual != null) Arrays.fill(actual, (byte) 0);
                }
            }
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { verify(chain); }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException { verify(chain); }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(localIdentity, new X509TrustManager[]{trust}, new java.security.SecureRandom());
            return context;
        } catch (NoSuchAlgorithmException | KeyManagementException e) {
            throw new GeneralSecurityExceptionCompat("Could not initialize trusted-peer TLS server.", e);
        }
    }

    public static SSLSocket connect(SSLContext context, String host, int port)
            throws java.io.IOException {
        if (context == null || host == null || host.trim().isEmpty() || port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid TLS endpoint.");
        }
        InetAddress localPeerAddress = null;
        try {
            for (InetAddress candidate : InetAddress.getAllByName(host)) {
                if (LocalNetworkAddresses.isPrivateLocalAddress(candidate)) {
                    localPeerAddress = candidate;
                    break;
                }
            }
        } catch (Exception e) {
            throw new java.io.IOException("Could not resolve a local Predrop peer.", e);
        }
        if (localPeerAddress == null) throw new java.io.IOException("Predrop connections are limited to private local network addresses.");
        String peerHost = localPeerAddress.getHostAddress();
        Socket raw = new Socket();
        try {
            raw.connect(new java.net.InetSocketAddress(localPeerAddress, port), 10_000);
            SSLSocket socket = (SSLSocket) context.getSocketFactory()
                    .createSocket(raw, peerHost, port, true);
            socket.setEnabledProtocols(supportedProtocols(socket.getSupportedProtocols()));
            socket.setUseClientMode(true);
            socket.setSoTimeout(10_000);
            socket.startHandshake();
            socket.setSoTimeout(0);
            return socket;
        } catch (Exception e) {
            try { raw.close(); } catch (Exception ignored) { }
            if (e instanceof java.io.IOException) throw (java.io.IOException) e;
            throw new java.io.IOException("Pinned TLS handshake failed.", e);
        }
    }

    public static void configureServerSocket(javax.net.ssl.SSLServerSocket socket) throws java.io.IOException {
        if (socket == null) throw new IllegalArgumentException("TLS server socket is required.");
        socket.setEnabledProtocols(supportedProtocols(socket.getSupportedProtocols()));
        socket.setNeedClientAuth(true);
    }

    public static void configureServerSocket(SSLSocket socket) throws java.io.IOException {
        if (socket == null) throw new IllegalArgumentException("TLS socket is required.");
        socket.setEnabledProtocols(supportedProtocols(socket.getSupportedProtocols()));
        socket.setUseClientMode(false);
        socket.setNeedClientAuth(true);
    }

    public static byte[] certificatePin(X509Certificate certificate) throws Exception {
        if (certificate == null) throw new IllegalArgumentException("Certificate is required.");
        return MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
    }

    public static String pinHex(byte[] pin) {
        if (pin == null || pin.length != 32) throw new IllegalArgumentException("Invalid pin.");
        StringBuilder out = new StringBuilder(64);
        for (byte b : pin) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private static void verifyPinnedChain(X509Certificate[] chain, byte[] expected)
            throws CertificateException {
        if (chain == null || chain.length == 0 || chain.length > 8) {
            throw new CertificateException("Peer certificate chain is missing or invalid.");
        }
        X509Certificate leaf = chain[0];
        leaf.checkValidity();
        byte[] actual = null;
        try {
            actual = MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
            if (!MessageDigest.isEqual(actual, expected)) {
                throw new CertificateException("Peer certificate pin mismatch.");
            }
        } catch (CertificateException e) {
            throw e;
        } catch (Exception e) {
            throw new CertificateException("Could not verify peer certificate pin.", e);
        } finally {
            if (actual != null) Arrays.fill(actual, (byte) 0);
        }
    }

    private static String[] supportedProtocols(String[] available) throws java.io.IOException {
        boolean tls13 = false;
        boolean tls12 = false;
        for (String protocol : available) {
            if ("TLSv1.3".equals(protocol)) tls13 = true;
            if ("TLSv1.2".equals(protocol)) tls12 = true;
        }
        if (tls13 && tls12) return new String[]{"TLSv1.3", "TLSv1.2"};
        if (tls13) return new String[]{"TLSv1.3"};
        if (tls12) return new String[]{"TLSv1.2"};
        throw new java.io.IOException("This device does not support TLS 1.2 or newer.");
    }

    /** Small checked exception wrapper to keep callers from swallowing pin failures. */
    public static final class GeneralSecurityExceptionCompat extends Exception {
        public GeneralSecurityExceptionCompat(String message) { super(message); }
        public GeneralSecurityExceptionCompat(String message, Throwable cause) { super(message, cause); }
    }
}
