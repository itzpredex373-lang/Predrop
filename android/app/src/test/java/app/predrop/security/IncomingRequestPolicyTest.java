package app.predrop.security;

import org.junit.Test;
import static org.junit.Assert.*;

public class IncomingRequestPolicyTest {
    private IncomingRequestPolicy.Decision evaluate(
            boolean authenticated, boolean trusted, boolean autoAccept,
            long size, long quota, boolean destination, boolean path, boolean integrity) {
        return IncomingRequestPolicy.evaluate("device-a", authenticated, trusted, autoAccept,
                size, quota, destination, path, integrity);
    }

    @Test public void unknownDeviceAlwaysRequiresManualApproval() {
        assertEquals(IncomingRequestPolicy.Decision.REQUIRE_USER_APPROVAL,
                evaluate(true, false, true, 10, 100, true, true, true));
    }

    @Test public void trustedDeviceNeedsApprovalUnlessAutoAcceptIsEnabled() {
        assertEquals(IncomingRequestPolicy.Decision.REQUIRE_USER_APPROVAL,
                evaluate(true, true, false, 10, 100, true, true, true));
        assertEquals(IncomingRequestPolicy.Decision.AUTO_ACCEPT_ELIGIBLE,
                evaluate(true, true, true, 10, 100, true, true, true));
    }

    @Test public void unauthenticatedOrMissingIdentityIsRejected() {
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                IncomingRequestPolicy.evaluate("device-a", false, true, true,
                        10, 100, true, true, true));
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                IncomingRequestPolicy.evaluate(" ", true, true, true,
                        10, 100, true, true, true));
    }

    @Test public void autoAcceptNeverBypassesQuotaOrDestinationChecks() {
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                evaluate(true, true, true, 101, 100, true, true, true));
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                evaluate(true, true, true, 10, 100, false, true, true));
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                evaluate(true, true, true, 10, 100, true, false, true));
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                evaluate(true, true, true, 10, 100, true, true, false));
    }

    @Test public void negativeSizesAndQuotasAreRejected() {
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                evaluate(true, true, true, -1, 100, true, true, true));
        assertEquals(IncomingRequestPolicy.Decision.REJECT,
                evaluate(true, true, true, 1, -1, true, true, true));
    }
}
