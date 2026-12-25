package app.predrop.transfer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** In-memory incoming request gate. A request must be accepted before a destination is opened. */
public final class IncomingTransferRequests {
    public enum Status { WAITING, ACCEPTED, REJECTED, EXPIRED, CANCELLED }
    public static final class Request {
        public final String requestId;
        public final String authenticatedDeviceId;
        public final String displayName;
        public final String fileName;
        public final long fileSize;
        public final long expiresAt;
        public final Status status;

        private Request(String requestId, String deviceId, String displayName,
                        String fileName, long fileSize, long expiresAt, Status status) {
            this.requestId = requestId;
            this.authenticatedDeviceId = deviceId;
            this.displayName = displayName;
            this.fileName = fileName;
            this.fileSize = fileSize;
            this.expiresAt = expiresAt;
            this.status = status;
        }
    }

    private static final long REQUEST_TTL_MS = 60_000L;
    private static final int MAX_PENDING = 32;
    private final Map<String, Request> requests = new LinkedHashMap<>();

    public synchronized Request create(String authenticatedDeviceId, String displayName,
                                        String fileName, long fileSize, long now) {
        if (authenticatedDeviceId == null || authenticatedDeviceId.trim().isEmpty())
            throw new SecurityException("An authenticated sender is required.");
        if (fileName == null || fileName.trim().isEmpty() || fileName.length() > 255
                || fileName.contains("/") || fileName.contains("\\")
                || fileName.matches(".*[\\p{Cntrl}].*"))
            throw new IllegalArgumentException("Unsafe file name.");
        if (fileSize < 0) throw new IllegalArgumentException("Invalid file size.");
        expire(now);
        int pending = 0;
        for (Request existing : requests.values()) {
            if (existing.status == Status.WAITING) pending++;
        }
        if (pending >= MAX_PENDING) throw new IllegalStateException("Too many pending receive requests.");
        String id = UUID.randomUUID().toString();
        Request request = new Request(id, authenticatedDeviceId, safeName(displayName),
                fileName, fileSize, now + REQUEST_TTL_MS, Status.WAITING);
        requests.put(id, request);
        return request;
    }

    public synchronized Request accept(String requestId, long now) {
        return transition(requestId, Status.ACCEPTED, now);
    }

    public synchronized Request reject(String requestId, long now) {
        return transition(requestId, Status.REJECTED, now);
    }

    public synchronized Request cancel(String requestId, long now) {
        return transition(requestId, Status.CANCELLED, now);
    }

    public synchronized Map<String, Request> snapshot(long now) {
        expire(now);
        return Collections.unmodifiableMap(new LinkedHashMap<>(requests));
    }

    private Request transition(String id, Status target, long now) {
        expire(now);
        Request current = requests.get(id);
        if (current == null || current.status != Status.WAITING)
            throw new IllegalStateException("Receive request is no longer pending.");
        Request updated = new Request(current.requestId, current.authenticatedDeviceId,
                current.displayName, current.fileName, current.fileSize, current.expiresAt, target);
        requests.put(id, updated);
        return updated;
    }

    private void expire(long now) {
        for (Map.Entry<String, Request> entry : new LinkedHashMap<>(requests).entrySet()) {
            Request r = entry.getValue();
            if (r.status == Status.WAITING && now >= r.expiresAt) {
                requests.put(entry.getKey(), new Request(r.requestId, r.authenticatedDeviceId,
                        r.displayName, r.fileName, r.fileSize, r.expiresAt, Status.EXPIRED));
            }
        }
        while (requests.size() > 128) requests.remove(requests.keySet().iterator().next());
    }

    private static String safeName(String name) {
        if (name == null || name.trim().isEmpty()) return "Predrop device";
        String clean = name.replaceAll("[\\p{Cntrl}]", "").trim();
        return clean.length() > 64 ? clean.substring(0, 64) : clean;
    }
}
