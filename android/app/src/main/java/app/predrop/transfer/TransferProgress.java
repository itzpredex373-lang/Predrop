package app.predrop.transfer;

/** Snapshot of transfer progress using elapsed monotonic time for speed and ETA. */
public final class TransferProgress {
    public static final class Snapshot {
        public final long bytesTransferred;
        public final long totalBytes;
        public final long bytesPerSecond;
        public final long etaSeconds;
        public final int percent;

        private Snapshot(long bytes, long total, long rate, long eta, int percent) {
            this.bytesTransferred = bytes; this.totalBytes = total;
            this.bytesPerSecond = rate; this.etaSeconds = eta; this.percent = percent;
        }
    }

    private long bytes;
    private long total;
    private long lastBytes;
    private long lastNanos;
    private long rate;
    private long lastNotifyMillis;

    public synchronized Snapshot update(long transferred, long totalBytes) {
        long now = System.nanoTime();
        if (transferred < bytes) return snapshot();
        bytes = transferred;
        total = Math.max(0, totalBytes);
        if (lastNanos != 0 && now > lastNanos) {
            long deltaBytes = bytes - lastBytes;
            long deltaNanos = now - lastNanos;
            if (deltaNanos >= 250_000_000L) {
                rate = (long) (deltaBytes * 1_000_000_000.0 / deltaNanos);
                lastBytes = bytes;
                lastNanos = now;
            }
        } else {
            lastBytes = bytes;
            lastNanos = now;
        }
        return snapshot();
    }

    public synchronized boolean shouldNotify() {
        long now = System.currentTimeMillis();
        if (now - lastNotifyMillis >= 350) {
            lastNotifyMillis = now;
            return true;
        }
        return false;
    }

    public synchronized Snapshot snapshot() {
        int percent = total <= 0 ? 0 : (int) Math.min(100, (bytes * 100L) / total);
        long eta = rate <= 0 || total <= bytes ? 0 : (total - bytes) / rate;
        return new Snapshot(bytes, total, rate, eta, percent);
    }
}
