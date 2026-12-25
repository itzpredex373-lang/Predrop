package app.predrop.security;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cryptographic primitives for Predrop's authenticated reconnect handshake.
 *
 * Callers must generate fresh 32-byte nonces with SecureRandom for every handshake,
 * enforce a short handshake timeout, and persist/reject replayed handshake IDs.
 */
public final class SessionCrypto {
    private static final String HMAC = "HmacSHA256";
    private static final byte[] PROOF_DOMAIN =
            "Predrop/session-proof/v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] HKDF_DOMAIN =
            "Predrop/session-key/v1".getBytes(StandardCharsets.UTF_8);

    private SessionCrypto() { }

    public static byte[] createProof(
            byte[] peerSecret,
            String initiatorId,
            String responderId,
            byte[] initiatorNonce,
            byte[] responderNonce,
            String role) throws GeneralSecurityException {
        validateInputs(peerSecret, initiatorId, responderId,
                initiatorNonce, responderNonce, role);
        byte[] transcript = transcript(initiatorId, responderId,
                initiatorNonce, responderNonce, role);
        byte[] payload = concat(PROOF_DOMAIN, transcript);
        try {
            return hmac(peerSecret, payload);
        } finally {
            Arrays.fill(transcript, (byte) 0);
            Arrays.fill(payload, (byte) 0);
        }
    }

    public static boolean verifyProof(
            byte[] peerSecret,
            String initiatorId,
            String responderId,
            byte[] initiatorNonce,
            byte[] responderNonce,
            String role,
            byte[] receivedProof) throws GeneralSecurityException {
        if (receivedProof == null || receivedProof.length != 32) return false;
        byte[] expected = createProof(peerSecret, initiatorId, responderId,
                initiatorNonce, responderNonce, role);
        try {
            return MessageDigest.isEqual(expected, receivedProof);
        } finally {
            Arrays.fill(expected, (byte) 0);
        }
    }

    /** Derive a fresh 256-bit session key from the authenticated handshake transcript. */
    public static byte[] deriveSessionKey(
            byte[] peerSecret,
            String initiatorId,
            String responderId,
            byte[] initiatorNonce,
            byte[] responderNonce) throws GeneralSecurityException {
        validateInputs(peerSecret, initiatorId, responderId,
                initiatorNonce, responderNonce, "session");
        byte[] transcript = transcript(initiatorId, responderId,
                initiatorNonce, responderNonce, "session");
        byte[] salt = MessageDigest.getInstance("SHA-256").digest(transcript);
        byte[] prk = hmac(salt, peerSecret);
        try {
            return hkdfExpand(prk, HKDF_DOMAIN, 32);
        } finally {
            Arrays.fill(prk, (byte) 0);
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(transcript, (byte) 0);
        }
    }

    private static byte[] hkdfExpand(byte[] prk, byte[] info, int length)
            throws GeneralSecurityException {
        if (length < 1 || length > 255 * 32) {
            throw new GeneralSecurityException("Invalid HKDF output length.");
        }
        byte[] result = new byte[length];
        byte[] previous = new byte[0];
        int offset = 0;
        int counter = 1;
        while (offset < length) {
            byte[] blockInput = concat(previous, info, new byte[]{(byte) counter});
            byte[] block = hmac(prk, blockInput);
            Arrays.fill(previous, (byte) 0);
            Arrays.fill(blockInput, (byte) 0);
            int count = Math.min(block.length, length - offset);
            System.arraycopy(block, 0, result, offset, count);
            offset += count;
            previous = block;
            counter++;
        }
        Arrays.fill(previous, (byte) 0);
        return result;
    }

    private static byte[] transcript(
            String initiatorId, String responderId,
            byte[] initiatorNonce, byte[] responderNonce, String role)
            throws GeneralSecurityException {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(1); // protocol version
            writeString(out, initiatorId);
            writeString(out, responderId);
            writeString(out, role);
            out.writeInt(initiatorNonce.length);
            out.write(initiatorNonce);
            out.writeInt(responderNonce.length);
            out.write(responderNonce);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new GeneralSecurityException("Could not encode handshake transcript.", e);
        }
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(encoded.length);
        out.write(encoded);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(HMAC);
        mac.init(new SecretKeySpec(key, HMAC));
        return mac.doFinal(data);
    }

    public static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }

    private static byte[] concat(byte[]... values) {
        int size = 0;
        for (byte[] value : values) size += value.length;
        byte[] result = new byte[size];
        int offset = 0;
        for (byte[] value : values) {
            System.arraycopy(value, 0, result, offset, value.length);
            offset += value.length;
        }
        return result;
    }

    private static void validateInputs(
            byte[] secret, String initiatorId, String responderId,
            byte[] initiatorNonce, byte[] responderNonce, String role)
            throws GeneralSecurityException {
        if (secret == null || secret.length < 32) {
            throw new GeneralSecurityException("Peer secret must be at least 256 bits.");
        }
        if (!validId(initiatorId) || !validId(responderId) || initiatorId.equals(responderId)) {
            throw new GeneralSecurityException("Invalid installation identity.");
        }
        if (initiatorNonce == null || initiatorNonce.length != 32
                || responderNonce == null || responderNonce.length != 32) {
            throw new GeneralSecurityException("Handshake nonces must be 32 bytes.");
        }
        if (role == null || role.length() > 32
                || !role.matches("[a-zA-Z0-9_-]{1,32}")) {
            throw new GeneralSecurityException("Invalid handshake role.");
        }
    }

    private static boolean validId(String value) {
        return value != null && value.matches("[A-Za-z0-9._:-]{1,128}");
    }
}
