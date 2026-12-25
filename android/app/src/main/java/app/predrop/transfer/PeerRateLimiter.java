package app.predrop.transfer;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** In-memory per-peer request rate limiter with bounded peer tracking. */
public final class PeerRateLimiter {
    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_REQUESTS_PER_WINDOW = 10;
    private static final int MAX_TRACKED_PEERS = 128;
    private final LinkedHashMap<String, ArrayDeque<Long>> requests = new LinkedHashMap<>();

    public synchronized boolean allow(String peerId, long now) {
        if (peerId == null || peerId.trim().isEmpty() || now < 0) return false;
        ArrayDeque<Long> times = requests.get(peerId);
        if (times == null) {
            if (requests.size() >= MAX_TRACKED_PEERS) {
                Iterator<String> iterator = requests.keySet().iterator();
                if (iterator.hasNext()) { iterator.next(); iterator.remove(); }
            }
            times = new ArrayDeque<>();
            requests.put(peerId, times);
        }
        while (!times.isEmpty() && (now < times.peekFirst() || now - times.peekFirst() >= WINDOW_MS)) {
            times.removeFirst();
        }
        if (times.size() >= MAX_REQUESTS_PER_WINDOW) return false;
        times.addLast(now);
        return true;
    }
}
