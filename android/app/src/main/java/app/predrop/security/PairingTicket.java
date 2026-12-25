package app.predrop.security;

import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Short-lived QR pairing ticket payload.
 *
 * The ticket is a bootstrap secret, not a trusted session. Both devices establish
 * pinned TLS, compare the confirmation code, and explicitly approve before saving trust.
 */
public final class PairingTicket {
    private static final String VERSION = "1";
    private static final long MAX_LIFETIME_MS = 120_000L;
    private static final int SECRET_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    public final String deviceId;
    public final String displayName;
    public final long expiresAt;
    private final byte[] secret;
    private final byte[] ticketNonce;
    private final byte[] certificatePin;

    private PairingTicket(String deviceId, String displayName, long expiresAt,
                          byte[] secret, byte[] ticketNonce, byte[] certificatePin) {
        this.deviceId = deviceId;
        this.displayName = displayName;
        this.expiresAt = expiresAt;
        this.secret = secret.clone();
        this.ticketNonce = ticketNonce.clone();
        this.certificatePin = certificatePin.clone();
    }

    public static PairingTicket create(String deviceId, String displayName, long now,
                                        byte[] certificatePin) throws JSONException {
        validateIdentity(deviceId, displayName);
        if (certificatePin == null || certificatePin.length != 32) {
            throw new IllegalArgumentException("A TLS certificate pin is required for secure pairing.");
        }
        byte[] secret = new byte[SECRET_BYTES];
        byte[] nonce = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        RANDOM.nextBytes(nonce);
        PairingTicket ticket = new PairingTicket(deviceId, cleanName(displayName),
                now + MAX_LIFETIME_MS, secret, nonce, certificatePin);
        java.util.Arrays.fill(secret, (byte) 0);
        java.util.Arrays.fill(nonce, (byte) 0);
        return ticket;
    }

    public String encode() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("v", VERSION);
        json.put("id", deviceId);
        json.put("name", displayName);
        json.put("exp", expiresAt);
        json.put("secret", Base64.encodeToString(secret, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
        json.put("nonce", Base64.encodeToString(ticketNonce, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
        json.put("certPin", Base64.encodeToString(certificatePin, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
        return "PREDROP1:" + Base64.encodeToString(
                json.toString().getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    public static PairingTicket decode(String encoded, long now) throws Exception {
        if (encoded == null || !encoded.startsWith("PREDROP1:") || encoded.length() > 2048) {
            throw new IllegalArgumentException("This is not a valid Predrop pairing code.");
        }
        byte[] jsonBytes = Base64.decode(encoded.substring(9),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        byte[] secret = null;
        byte[] nonce = null;
        byte[] certPin = null;
        try {
            JSONObject json = new JSONObject(new String(jsonBytes, StandardCharsets.UTF_8));
            if (!VERSION.equals(json.optString("v"))) {
                throw new IllegalArgumentException("Unsupported pairing version.");
            }
            String id = json.getString("id");
            String name = json.getString("name");
            long expiry = json.getLong("exp");
            validateIdentity(id, name);
            if (expiry <= now || expiry > now + MAX_LIFETIME_MS + 5_000L) {
                throw new IllegalArgumentException("This pairing code has expired. Create a new one.");
            }
            secret = Base64.decode(json.getString("secret"),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            nonce = Base64.decode(json.getString("nonce"),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            certPin = Base64.decode(json.getString("certPin"),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            if (secret.length != SECRET_BYTES || nonce.length != SECRET_BYTES || certPin.length != 32) {
                throw new IllegalArgumentException("Pairing code data is invalid.");
            }
            return new PairingTicket(id, cleanName(name), expiry, secret, nonce, certPin);
        } finally {
            java.util.Arrays.fill(jsonBytes, (byte) 0);
            if (secret != null) java.util.Arrays.fill(secret, (byte) 0);
            if (nonce != null) java.util.Arrays.fill(nonce, (byte) 0);
            if (certPin != null) java.util.Arrays.fill(certPin, (byte) 0);
        }
    }

    /** Create the reciprocal QR ticket after scanning the other device's ticket. */
    public static PairingTicket createReciprocal(String localDeviceId, String localDisplayName,
                                                  long now, PairingTicket scannedPeerTicket,
                                                  byte[] localCertificatePin) {
        if (scannedPeerTicket == null || scannedPeerTicket.isExpired(now)) {
            throw new IllegalArgumentException("Scanned pairing ticket has expired.");
        }
        validateIdentity(localDeviceId, localDisplayName);
        if (localDeviceId.equals(scannedPeerTicket.deviceId)) {
            throw new IllegalArgumentException("Cannot pair a device with itself.");
        }
        if (localCertificatePin == null || localCertificatePin.length != 32) {
            throw new IllegalArgumentException("A TLS certificate pin is required.");
        }
        return new PairingTicket(localDeviceId, cleanName(localDisplayName),
                Math.min(now + MAX_LIFETIME_MS, scannedPeerTicket.expiresAt),
                scannedPeerTicket.secret, scannedPeerTicket.ticketNonce, localCertificatePin);
    }

    public boolean isExpired(long now) { return now >= expiresAt; }
    public byte[] copySecretForPairingProtocol() { return secret.clone(); }
    public byte[] copyNonce() { return ticketNonce.clone(); }
    public byte[] copyCertificatePin() { return certificatePin.clone(); }

    /** Clear in-memory bootstrap material after pairing completes or is rejected. */
    public void destroy() {
        java.util.Arrays.fill(secret, (byte) 0);
        java.util.Arrays.fill(ticketNonce, (byte) 0);
        java.util.Arrays.fill(certificatePin, (byte) 0);
    }

    /** Short human-comparable code; never use it as the authentication secret. */
    public String confirmationCode() throws Exception {
        byte[] material = concat(secret, ticketNonce);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(material);
        try {
            long value = (((long) digest[0] & 0xff) << 24)
                    | (((long) digest[1] & 0xff) << 16)
                    | (((long) digest[2] & 0xff) << 8)
                    | ((long) digest[3] & 0xff);
            return String.format(java.util.Locale.ROOT, "%08X", value);
        } finally {
            java.util.Arrays.fill(material, (byte) 0);
            java.util.Arrays.fill(digest, (byte) 0);
        }
    }

    private static void validateIdentity(String id, String name) {
        if (id == null || !id.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw new IllegalArgumentException("Invalid Predrop device identity.");
        }
        if (name == null || name.trim().isEmpty() || name.length() > 64
                || name.matches(".*[\\p{Cntrl}].*")) {
            throw new IllegalArgumentException("Invalid device name.");
        }
    }

    private static String cleanName(String name) { return name.trim(); }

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
}
