package app.predrop.security;

/** Central receiver policy. Auto Accept is never an identity or authentication mechanism. */
public final class IncomingRequestPolicy {
    public enum Decision { REQUIRE_USER_APPROVAL, AUTO_ACCEPT_ELIGIBLE, REJECT }

    private IncomingRequestPolicy() { }

    public static Decision evaluate(
            TrustedDeviceStore store,
            String authenticatedDeviceId,
            boolean authenticatedSession,
            long fileSize,
            long remainingQuota,
            boolean destinationAvailable,
            boolean pathValidated,
            boolean integrityCheckRequired) {

        if (!authenticatedSession || authenticatedDeviceId == null
                || authenticatedDeviceId.trim().isEmpty()) {
            return Decision.REJECT;
        }
        if (fileSize < 0 || fileSize > remainingQuota
                || !destinationAvailable || !pathValidated || !integrityCheckRequired) {
            return Decision.REJECT;
        }
        if (store == null || !store.isTrusted(authenticatedDeviceId)) {
            return Decision.REQUIRE_USER_APPROVAL;
        }
        if (store.isAutoAcceptEnabled(authenticatedDeviceId)) {
            return Decision.AUTO_ACCEPT_ELIGIBLE;
        }
        return Decision.REQUIRE_USER_APPROVAL;
    }
}
