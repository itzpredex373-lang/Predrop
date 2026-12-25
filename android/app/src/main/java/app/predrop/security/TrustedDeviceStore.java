package app.predrop.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypted local storage for explicitly trusted Predrop peers.
 *
 * The pairing protocol must provide a fresh, authenticated 32-byte peer secret.
 * This class stores that secret encrypted with a non-exportable Android Keystore key.
 * It does not itself perform pairing, network authentication, or remote revocation.
 */
public final class TrustedDeviceStore {
    private static final String PREFS = "predrop_trusted_devices_v1";
    private static final String RECORDS = "records";
    private static final String KEY_ALIAS = "predrop.trusted-device-store.v1";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int MIN_SECRET_BYTES = 32;

    private final SharedPreferences preferences;

    public static final class TrustedDevice {
        public final String deviceId;
        public final String displayName;
        public final boolean autoAccept;

        private TrustedDevice(String deviceId, String displayName, boolean autoAccept) {
            this.deviceId = deviceId;
            this.displayName = displayName;
            this.autoAccept = autoAccept;
        }
    }

    public TrustedDeviceStore(Context context) {
        Context appContext = context.getApplicationContext();
        preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Save a peer only after the user has approved the pairing and trust action. */
    public synchronized void saveTrustedDevice(
            String deviceId, String displayName, byte[] peerSecret) throws GeneralSecurityException {
        saveTrustedDevice(deviceId, displayName, peerSecret, null);
    }

    public synchronized void saveTrustedDevice(
            String deviceId, String displayName, byte[] peerSecret, byte[] certificatePin)
            throws GeneralSecurityException {
        validateDeviceId(deviceId);
        if (certificatePin != null && certificatePin.length != 32) {
            throw new GeneralSecurityException("TLS certificate pin must be 32 bytes.");
        }
        if (peerSecret == null || peerSecret.length < MIN_SECRET_BYTES) {
            throw new GeneralSecurityException("A 256-bit or stronger pairing secret is required.");
        }

        try {
            JSONObject records = readRecords();
            JSONObject record = new JSONObject();
            record.put("name", safeDisplayName(displayName));
            record.put("secret", Base64.encodeToString(peerSecret, Base64.NO_WRAP));
            record.put("autoAccept", false); // Never enable automatically on pairing.
            if (certificatePin != null) {
                record.put("certificatePin", Base64.encodeToString(certificatePin, Base64.NO_WRAP));
            }
            records.put(deviceId, record);
            writeRecords(records);
        } catch (JSONException e) {
            throw new GeneralSecurityException("Could not store trusted device.", e);
        }
    }

    public synchronized boolean isTrusted(String deviceId) {
        if (!isValidDeviceId(deviceId)) return false;
        try {
            return readRecords().has(deviceId);
        } catch (GeneralSecurityException | JSONException e) {
            return false;
        }
    }

    /** Auto Accept can only be changed for an existing trusted device. */
    public synchronized void setAutoAccept(String deviceId, boolean enabled)
            throws GeneralSecurityException {
        validateDeviceId(deviceId);
        try {
            JSONObject records = readRecords();
            JSONObject record = records.optJSONObject(deviceId);
            if (record == null) {
                throw new SecurityException("Auto Accept is available only for trusted devices.");
            }
            record.put("autoAccept", enabled);
            records.put(deviceId, record);
            writeRecords(records);
        } catch (JSONException e) {
            throw new GeneralSecurityException("Could not update Auto Accept.", e);
        }
    }

    public synchronized boolean isAutoAcceptEnabled(String deviceId) {
        if (!isValidDeviceId(deviceId)) return false;
        try {
            JSONObject record = readRecords().optJSONObject(deviceId);
            return record != null && record.optBoolean("autoAccept", false);
        } catch (GeneralSecurityException | JSONException e) {
            return false;
        }
    }

    /** Return a copy of the paired TLS certificate fingerprint, or null for legacy records. */
    public synchronized byte[] getCertificatePin(String deviceId) throws GeneralSecurityException {
        validateDeviceId(deviceId);
        try {
            JSONObject record = readRecords().optJSONObject(deviceId);
            if (record == null || !record.has("certificatePin")) return null;
            byte[] pin = Base64.decode(record.getString("certificatePin"), Base64.NO_WRAP);
            if (pin.length != 32) throw new GeneralSecurityException("Stored TLS certificate pin is invalid.");
            return pin;
        } catch (JSONException | IllegalArgumentException e) {
            throw new GeneralSecurityException("Could not read trusted TLS certificate pin.", e);
        }
    }

    /** Return a copy of the secret for the authenticated session handshake. */
    public synchronized byte[] getPeerSecret(String deviceId) throws GeneralSecurityException {
        validateDeviceId(deviceId);
        try {
            JSONObject record = readRecords().optJSONObject(deviceId);
            if (record == null) return null;
            String encoded = record.getString("secret");
            byte[] secret = Base64.decode(encoded, Base64.NO_WRAP);
            if (secret.length < MIN_SECRET_BYTES) {
                throw new GeneralSecurityException("Stored peer secret is invalid.");
            }
            return secret;
        } catch (JSONException | IllegalArgumentException e) {
            throw new GeneralSecurityException("Could not read trusted device secret.", e);
        }
    }

    /** Removing trust deletes the local credential and always disables Auto Accept. */
    public synchronized void removeTrustedDevice(String deviceId) throws GeneralSecurityException {
        validateDeviceId(deviceId);
        try {
            JSONObject records = readRecords();
            records.remove(deviceId);
            writeRecords(records);
        } catch (JSONException e) {
            throw new GeneralSecurityException("Could not remove trusted device.", e);
        }
    }

    public synchronized List<TrustedDevice> listTrustedDevices() {
        try {
            JSONObject records = readRecords();
            JSONArray names = records.names();
            if (names == null) return Collections.emptyList();
            List<TrustedDevice> result = new ArrayList<>();
            for (int i = 0; i < names.length(); i++) {
                String id = names.optString(i, "");
                JSONObject record = records.optJSONObject(id);
                if (record != null) {
                    result.add(new TrustedDevice(
                            id,
                            record.optString("name", "Predrop device"),
                            record.optBoolean("autoAccept", false)));
                }
            }
            return Collections.unmodifiableList(result);
        } catch (GeneralSecurityException | JSONException e) {
            return Collections.emptyList();
        }
    }

    private JSONObject readRecords() throws GeneralSecurityException, JSONException {
        String encrypted = preferences.getString(RECORDS, null);
        if (encrypted == null) return new JSONObject();
        byte[] packed = null;
        byte[] iv = null;
        byte[] ciphertext = null;
        byte[] plaintext = null;
        try {
            try {
                packed = Base64.decode(encrypted, Base64.NO_WRAP);
            } catch (IllegalArgumentException e) {
                throw new GeneralSecurityException("Trusted-device data is corrupted.", e);
            }
            if (packed.length <= GCM_IV_BYTES) {
                throw new GeneralSecurityException("Trusted-device data is incomplete.");
            }
            iv = new byte[GCM_IV_BYTES];
            ciphertext = new byte[packed.length - GCM_IV_BYTES];
            System.arraycopy(packed, 0, iv, 0, iv.length);
            System.arraycopy(packed, iv.length, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            plaintext = cipher.doFinal(ciphertext);
            return new JSONObject(new String(plaintext, StandardCharsets.UTF_8));
        } finally {
            if (packed != null) java.util.Arrays.fill(packed, (byte) 0);
            if (iv != null) java.util.Arrays.fill(iv, (byte) 0);
            if (ciphertext != null) java.util.Arrays.fill(ciphertext, (byte) 0);
            if (plaintext != null) java.util.Arrays.fill(plaintext, (byte) 0);
        }
    }

    private void writeRecords(JSONObject records) throws GeneralSecurityException {
        byte[] iv = null;
        byte[] plaintext = null;
        byte[] ciphertext = null;
        byte[] packed = null;
        try {
            plaintext = records.toString().getBytes(StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            // Let Android Keystore generate the IV when randomized encryption is required.
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            iv = cipher.getIV();
            if (iv == null || iv.length != GCM_IV_BYTES) {
                throw new GeneralSecurityException("Android Keystore returned an invalid AES-GCM IV.");
            }
            ciphertext = cipher.doFinal(plaintext);

            packed = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(ciphertext, 0, packed, iv.length, ciphertext.length);

            boolean saved = preferences.edit()
                    .putString(RECORDS, Base64.encodeToString(packed, Base64.NO_WRAP))
                    .commit();
            if (!saved) throw new GeneralSecurityException("Could not persist trusted-device data.");
        } finally {
            if (iv != null) java.util.Arrays.fill(iv, (byte) 0);
            if (plaintext != null) java.util.Arrays.fill(plaintext, (byte) 0);
            if (ciphertext != null) java.util.Arrays.fill(ciphertext, (byte) 0);
            if (packed != null) java.util.Arrays.fill(packed, (byte) 0);
        }
    }

    private SecretKey getOrCreateKey() throws GeneralSecurityException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
            if (existing instanceof SecretKey) return (SecretKey) existing;

            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return generator.generateKey();
        } catch (Exception e) {
            throw new GeneralSecurityException("Android Keystore is unavailable.", e);
        }
    }

    private static void validateDeviceId(String deviceId) {
        if (!isValidDeviceId(deviceId)) throw new IllegalArgumentException("Invalid device ID.");
    }

    private static boolean isValidDeviceId(String deviceId) {
        return deviceId != null && deviceId.matches("[A-Za-z0-9._:-]{1,128}");
    }

    private static String safeDisplayName(String name) {
        if (name == null) return "Predrop device";
        String clean = name.replaceAll("[\\p{Cntrl}]", "").trim();
        if (clean.isEmpty()) return "Predrop device";
        return clean.length() > 64 ? clean.substring(0, 64) : clean;
    }
}
