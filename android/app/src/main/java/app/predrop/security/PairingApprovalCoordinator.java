package app.predrop.security;

import java.security.MessageDigest;
import java.util.Arrays;

/**
 * In-memory pairing approval gate.
 *
 * The networking layer must call peerConfirmed only after verifying the remote HMAC
 * challenge on the authenticated channel. This coordinator never trusts a QR ticket
 * merely because it was scanned.
 */
public final class PairingApprovalCoordinator {
    public enum State { WAITING_FOR_LOCAL_APPROVAL, WAITING_FOR_PEER_APPROVAL, READY_TO_TRUST, TRUSTED, EXPIRED, REJECTED }

    private final PairingTicket ticket;
    private final long createdAt;
    private boolean localApproved;
    private boolean peerApproved;
    private boolean peerAuthenticated;
    private State state = State.WAITING_FOR_LOCAL_APPROVAL;
    private boolean consumed;

    public PairingApprovalCoordinator(PairingTicket ticket, long now) {
        if (ticket == null || ticket.isExpired(now)) throw new IllegalArgumentException("Pairing ticket expired.");
        this.ticket = ticket;
        this.createdAt = now;
    }

    public synchronized State getState(long now) {
        expireIfNeeded(now);
        return state;
    }

    public synchronized void approveLocally(String displayedCode, long now) {
        requirePending(now);
        if (displayedCode == null) throw new SecurityException("Confirmation code is required.");
        try {
            byte[] expected = ticket.confirmationCode().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            byte[] supplied = displayedCode.trim().toUpperCase(java.util.Locale.ROOT)
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            if (!MessageDigest.isEqual(expected, supplied)) {
                state = State.REJECTED;
                throw new SecurityException("Pairing confirmation code does not match.");
            }
        } catch (SecurityException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not verify pairing code.", e);
        }
        localApproved = true;
        updateState();
    }

    /** Call only after a fresh, authenticated peer challenge-response succeeds. */
    public synchronized void peerConfirmed(long now) {
        requirePending(now);
        peerAuthenticated = true;
        updateState();
    }

    /** Call only after the remote user explicitly approves this pairing over the session. */
    public synchronized void peerApprovalReceived(long now) {
        requirePending(now);
        if (!peerAuthenticated) throw new SecurityException("Peer must authenticate before approving.");
        peerApproved = true;
        updateState();
    }

    public synchronized void reject() {
        if (state == State.TRUSTED) throw new IllegalStateException("Already trusted.");
        state = State.REJECTED;
        consumed = true;
    }

    /**
     * Commit trust only after BOTH user approvals. The caller must separately send a
     * remote acknowledgement and retain a revocation record for remote trust removal.
     */
    public synchronized void commitTrust(TrustedDeviceStore store, long now)
            throws Exception {
        requirePending(now);
        if (!localApproved || !peerApproved || !peerAuthenticated
                || state != State.READY_TO_TRUST || consumed) {
            throw new SecurityException("Both devices must approve pairing before trust is saved.");
        }
        byte[] peerSecret = ticket.copySecretForPairingProtocol();
        byte[] certificatePin = ticket.copyCertificatePin();
        try {
            store.saveTrustedDevice(ticket.deviceId, ticket.displayName, peerSecret, certificatePin);
        } finally {
            Arrays.fill(peerSecret, (byte) 0);
            Arrays.fill(certificatePin, (byte) 0);
        }
        consumed = true;
        state = State.TRUSTED;
    }

    private void requirePending(long now) {
        expireIfNeeded(now);
        if (consumed || state == State.REJECTED || state == State.EXPIRED || state == State.TRUSTED) {
            throw new IllegalStateException("Pairing session is no longer active.");
        }
    }

    private void expireIfNeeded(long now) {
        if (now < createdAt || ticket.isExpired(now)) {
            state = State.EXPIRED;
            consumed = true;
        }
    }

    private void updateState() {
        if (localApproved && peerApproved && peerAuthenticated) state = State.READY_TO_TRUST;
        else if (localApproved) state = State.WAITING_FOR_PEER_APPROVAL;
        else state = State.WAITING_FOR_LOCAL_APPROVAL;
    }
}
