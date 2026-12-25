package app.predrop.security;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, time-limited replay cache for authenticated handshake nonces. */
public final class HandshakeReplayGuard {
    private static final long TTL_MS = 10 * 60 * 1000L;
    private static final int MAX_ENTRIES = 4096;
    private final LinkedHashMap<String, Long> seen = new LinkedHashMap<>();

    public synchronized boolean accept(String peerId, byte[] nonce, long now) {
        if (peerId == null || !peerId.matches("[A-Za-z0-9._:-]{1,128}")
                || nonce == null || nonce.length != 32 || now < 0) return false;
        prune(now);
        String key = peerId + ":" + SessionCrypto.hex(nonce);
        if (seen.containsKey(key)) return false;
        if (seen.size() >= MAX_ENTRIES) {
            Iterator<String> it = seen.keySet().iterator();
            if (it.hasNext()) { it.next(); it.remove(); }
        }
        seen.put(key, now);
        return true;
    }

    private void prune(long now) {
        Iterator<Map.Entry<String, Long>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> item = it.next();
            if (now < item.getValue() || now - item.getValue() > TTL_MS) it.remove();
        }
    }
}
