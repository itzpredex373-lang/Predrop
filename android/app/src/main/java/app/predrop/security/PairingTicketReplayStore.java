package app.predrop.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.MessageDigest;
import java.util.Iterator;
import java.util.Map;

/** Persistent short-lived single-use QR nonce registry. */
public final class PairingTicketReplayStore {
    private static final String PREFS = "predrop_pairing_replay_v1";
    private static final long TTL_MS = 10 * 60 * 1000L;
    private static final int MAX_TICKETS = 64;
    private final SharedPreferences preferences;

    public PairingTicketReplayStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized boolean consume(byte[] nonce, long now) throws Exception {
        if (nonce == null || nonce.length != 32 || now < 0) return false;
        Map<String, ?> entries = preferences.getAll();
        SharedPreferences.Editor editor = preferences.edit();
        int active = 0;
        for (Map.Entry<String, ?> entry : entries.entrySet()) {
            Object value = entry.getValue();
            long expiry = value instanceof Long ? (Long) value : 0L;
            if (expiry <= now) editor.remove(entry.getKey());
            else active++;
        }
        byte[] nonceDigest = MessageDigest.getInstance("SHA-256").digest(nonce);
        String key;
        try {
            key = "n_" + Base64.encodeToString(nonceDigest, Base64.NO_WRAP);
        } finally {
            java.util.Arrays.fill(nonceDigest, (byte) 0);
        }
        Object previous = entries.get(key);
        if (previous instanceof Long && (Long) previous > now) return false;
        editor.remove(key);
        if (active >= MAX_TICKETS) {
            for (Map.Entry<String, ?> entry : entries.entrySet()) {
                if (entry.getKey().startsWith("n_")) { editor.remove(entry.getKey()); break; }
            }
        }
        editor.putLong(key, now + TTL_MS);
        return editor.commit();
    }
}
