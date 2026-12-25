package app.predrop.security;

import org.junit.Test;

import java.security.SecureRandom;

import static org.junit.Assert.*;

public class SessionCryptoTest {
    private byte[] random(int size) {
        byte[] value = new byte[size];
        new SecureRandom().nextBytes(value);
        return value;
    }

    @Test public void proofVerifiesForExactTranscript() throws Exception {
        byte[] secret = random(32);
        byte[] clientNonce = random(32);
        byte[] serverNonce = random(32);
        byte[] proof = SessionCrypto.createProof(secret, "device-a", "device-b",
                clientNonce, serverNonce, "server");
        assertTrue(SessionCrypto.verifyProof(secret, "device-a", "device-b",
                clientNonce, serverNonce, "server", proof));
    }

    @Test public void proofRejectsWrongRoleAndChangedNonce() throws Exception {
        byte[] secret = random(32);
        byte[] clientNonce = random(32);
        byte[] serverNonce = random(32);
        byte[] proof = SessionCrypto.createProof(secret, "device-a", "device-b",
                clientNonce, serverNonce, "server");
        assertFalse(SessionCrypto.verifyProof(secret, "device-a", "device-b",
                clientNonce, serverNonce, "client", proof));
        assertFalse(SessionCrypto.verifyProof(secret, "device-a", "device-b",
                random(32), serverNonce, "server", proof));
    }

    @Test public void sessionKeyDerivationIsDeterministicForTranscript() throws Exception {
        byte[] secret = random(32);
        byte[] clientNonce = random(32);
        byte[] serverNonce = random(32);
        byte[] first = SessionCrypto.deriveSessionKey(secret, "device-a", "device-b",
                clientNonce, serverNonce);
        byte[] second = SessionCrypto.deriveSessionKey(secret, "device-a", "device-b",
                clientNonce, serverNonce);
        assertArrayEquals(first, second);
        assertEquals(32, first.length);
    }

    @Test public void replayGuardRejectsSamePeerNonce() {
        HandshakeReplayGuard guard = new HandshakeReplayGuard();
        byte[] nonce = random(32);
        assertTrue(guard.accept("device-a", nonce, 1_000_000L));
        assertFalse(guard.accept("device-a", nonce, 1_000_001L));
        assertTrue(guard.accept("device-b", nonce, 1_000_001L));
    }
}
