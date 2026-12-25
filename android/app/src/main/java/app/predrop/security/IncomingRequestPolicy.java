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
        boolean trusted = store != null && store.isTrusted(authenticatedDeviceId);
        boolean autoAccept = trusted && store.isAutoAcceptEnabled(authenticatedDeviceId);
        return evaluate(authenticatedDeviceId, authenticatedSession, trusted, autoAccept,
                fileSize, remainingQuota, destinationAvailable, pathValidated,
                integrityCheckRequired);
    }

    /** Pure policy decision used by tests and by the trusted-store adapter above. */
    public static Decision evaluate(
            String authenticatedDeviceId,
            boolean authenticatedSession,
            boolean trustedDevice,
            boolean autoAcceptEnabled,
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
        if (!trustedDevice) return Decision.REQUIRE_USER_APPROVAL;
        return autoAcceptEnabled
                ? Decision.AUTO_ACCEPT_ELIGIBLE
                : Decision.REQUIRE_USER_APPROVAL;
    }
}
