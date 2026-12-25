package app.predrop.transfer;

import org.junit.Test;
import static org.junit.Assert.*;

public class PeerRateLimiterTest {
    @Test public void limitsPeerRequestsWithinOneMinute() {
        PeerRateLimiter limiter = new PeerRateLimiter();
        for (int i = 0; i < 10; i++) assertTrue(limiter.allow("peer-a", 1000L + i));
        assertFalse(limiter.allow("peer-a", 2000L));
        assertTrue(limiter.allow("peer-a", 61_001L));
    }

    @Test public void peersHaveIndependentLimits() {
        PeerRateLimiter limiter = new PeerRateLimiter();
        for (int i = 0; i < 10; i++) limiter.allow("peer-a", 1000L + i);
        assertTrue(limiter.allow("peer-b", 2000L));
    }

    @Test public void rejectsInvalidPeerAndClockValues() {
        PeerRateLimiter limiter = new PeerRateLimiter();
        assertFalse(limiter.allow(null, 1L));
        assertFalse(limiter.allow(" ", 1L));
        assertFalse(limiter.allow("peer-a", -1L));
    }

    @Test public void expiresRequestsAtExactWindowBoundary() {
        PeerRateLimiter limiter = new PeerRateLimiter();
        for (int i = 0; i < 10; i++) assertTrue(limiter.allow("peer-a", 1000L));
        assertFalse(limiter.allow("peer-a", 1001L));
        assertTrue(limiter.allow("peer-a", 61_000L));
    }
}
