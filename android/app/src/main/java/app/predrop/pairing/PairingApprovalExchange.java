package app.predrop.pairing;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import app.predrop.network.AuthenticatedTlsSession;

/** Exchanges explicit user approval over the mutually authenticated pairing session. */
public final class PairingApprovalExchange {
    private PairingApprovalExchange() { }

    public static boolean exchange(AuthenticatedTlsSession session, String confirmationCode,
                                   boolean localAccepted) throws Exception {
        if (session == null || confirmationCode == null
                || !confirmationCode.matches("[0-9A-Fa-f]{8}")) {
            throw new IllegalArgumentException("Invalid pairing approval.");
        }
        JSONObject message = new JSONObject();
        message.put("type", "pairing-approval-v1");
        message.put("accepted", localAccepted);
        message.put("code", confirmationCode.toUpperCase(java.util.Locale.ROOT));
        byte[] payload = message.toString().getBytes(StandardCharsets.UTF_8);

        session.setReadTimeout(30_000);
        byte[] response = null;
        try {
            session.sendChunk(payload, 0, payload.length);
            response = session.receiveChunk();
            if (response == null || response.length == 0 || response.length > 1024) {
                throw new IOException("The other device did not confirm pairing.");
            }
            JSONObject remote = new JSONObject(new String(response, StandardCharsets.UTF_8));
            if (!"pairing-approval-v1".equals(remote.optString("type"))) {
                throw new IOException("Invalid pairing approval response.");
            }
            if (!confirmationCode.equalsIgnoreCase(remote.optString("code"))) {
                throw new SecurityException("Pairing confirmation codes do not match.");
            }
            return localAccepted && remote.optBoolean("accepted", false);
        } finally {
            java.util.Arrays.fill(payload, (byte) 0);
            if (response != null) java.util.Arrays.fill(response, (byte) 0);
            if (!session.isClosed()) {
                try { session.setReadTimeout(120_000); }
                catch (IOException ignored) { }
            }
        }
    }
}
