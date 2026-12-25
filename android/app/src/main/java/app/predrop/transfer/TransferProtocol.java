package app.predrop.transfer;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.UUID;

import app.predrop.network.AuthenticatedTlsSession;
import app.predrop.security.IncomingRequestPolicy;
import app.predrop.security.TrustedDeviceStore;

/** One-file offer/consent/stream/verify/finalize protocol over an authenticated TLS session. */
public final class TransferProtocol {
    public interface ApprovalHandler {
        /** Called on the transfer worker thread. Implementations should marshal UI and wait for a decision. */
        boolean approve(IncomingTransferRequests.Request request) throws Exception;
    }
    public interface ProgressListener {
        void onProgress(long transferred, long total);
    }

    public static final class RemoteRevocationException extends IOException {
        public RemoteRevocationException() { super("The remote device revoked this trust relationship."); }
    }

    public static final class Result {
        public final String fileName;
        public final long bytes;
        public final String sha256;
        public final File savedFile;
        public final Uri savedUri;
        public final Uri sourceUri;
        public final boolean duplicate;
        private Result(String name, long bytes, String sha256, File file) {
            this(name, bytes, sha256, file, null, null, false);
        }
        private Result(String name, long bytes, String sha256, File file, Uri uri) {
            this(name, bytes, sha256, file, uri, null, false);
        }
        private Result(String name, long bytes, String sha256, File file, Uri uri, Uri source) {
            this(name, bytes, sha256, file, uri, source, false);
        }
        private Result(String name, long bytes, String sha256, File file, Uri uri, Uri source, boolean duplicate) {
            this.fileName = name; this.bytes = bytes; this.sha256 = sha256;
            this.savedFile = file; this.savedUri = uri; this.sourceUri = source;
            this.duplicate = duplicate;
        }
    }

    private TransferProtocol() { }

    public static Result sendOne(Context context, AuthenticatedTlsSession session,
                                 Uri source, String requestedName) throws Exception {
        return sendOne(context, session, source, requestedName, new TransferControl(), null);
    }

    public static Result sendOne(Context context, AuthenticatedTlsSession session,
                                 Uri source, String requestedName, TransferControl control) throws Exception {
        return sendOne(context, session, source, requestedName, control, null);
    }

    public static Result sendOne(Context context, AuthenticatedTlsSession session,
                                 Uri source, String requestedName, TransferControl control,
                                 ProgressListener progress) throws Exception {
        return sendOne(context, session, source, requestedName, control, progress, UUID.randomUUID().toString());
    }

    public static Result sendOne(Context context, AuthenticatedTlsSession session,
                                 Uri source, String requestedName, TransferControl control,
                                 ProgressListener progress, String transferId) throws Exception {
        if (control == null) throw new IllegalArgumentException("Transfer control is required.");
        if (transferId == null || !transferId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new IOException("Invalid transfer recovery ID.");
        }
        if (context == null || session == null || source == null) throw new IllegalArgumentException("Missing transfer input.");
        String name = validateName(requestedName);
        long expectedSize = querySize(context.getContentResolver(), source);
        if (expectedSize < 0) throw new IOException("File size is unavailable; this file cannot be sent safely.");

        JSONObject offer = new JSONObject();
        offer.put("type", "offer");
        offer.put("name", name);
        offer.put("size", expectedSize);
        offer.put("transferId", transferId);
        sendControl(session, offer);

        JSONObject decision = receiveControl(session);
        if (!"accept".equals(decision.optString("type"))) {
            throw new IOException("Receiver rejected the transfer.");
        }
        long resumeOffset = decision.optLong("offset", 0L);
        if (resumeOffset < 0 || resumeOffset > expectedSize) {
            throw new IOException("Receiver requested an invalid resume offset.");
        }

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long sent = 0;
        byte[] buffer = new byte[new TransferPreferences(context).getBufferSizeBytes()];
        ContentResolver resolver = context.getContentResolver();
        try (InputStream input = resolver.openInputStream(source)) {
            if (input == null) throw new IOException("Could not open selected file.");
            while (sent < resumeOffset) {
                control.checkpoint();
                int wanted = (int) Math.min(buffer.length, resumeOffset - sent);
                int count = input.read(buffer, 0, wanted);
                if (count < 0) throw new IOException("Source became shorter than the saved resume offset.");
                if (count == 0) continue;
                digest.update(buffer, 0, count);
                sent += count;
            }
            if (progress != null && resumeOffset > 0) progress.onProgress(resumeOffset, expectedSize);
            int count;
            while ((count = input.read(buffer)) != -1) {
                control.checkpoint();
                if (count == 0) continue;
                if (sent > expectedSize - count) throw new IOException("Source file changed during transfer.");
                session.sendChunk(buffer, 0, count);
                digest.update(buffer, 0, count);
                sent += count;
                if (progress != null) progress.onProgress(sent, expectedSize);
            }
        }
        if (sent != expectedSize) throw new IOException("Source file size changed during transfer.");
        session.sendChunk(new byte[0], 0, 0); // End-of-file marker.
        JSONObject finish = new JSONObject();
        finish.put("type", "finish");
        finish.put("size", sent);
        finish.put("sha256", TransferStreams.toHex(digest.digest()));
        sendControl(session, finish);

        JSONObject acknowledgement = receiveControl(session);
        String acknowledgementType = acknowledgement.optString("type");
        if ((! "complete".equals(acknowledgementType) && !"duplicate".equals(acknowledgementType))
                || acknowledgement.optLong("size", -1) != sent
                || !finish.optString("sha256").equals(acknowledgement.optString("sha256"))) {
            throw new IOException("Receiver did not confirm file integrity.");
        }
        return new Result(name, sent, finish.getString("sha256"), null, null, source,
                "duplicate".equals(acknowledgementType));
    }

    public static Result receiveOne(Context context, AuthenticatedTlsSession session,
                                    File destinationDirectory, TrustedDeviceStore trustedStore,
                                    IncomingTransferRequests requestStore, ApprovalHandler approval,
                                    long remainingQuota) throws Exception {
        return receiveOne(context, session, destinationDirectory, trustedStore, requestStore,
                approval, remainingQuota, new TransferControl(), null);
    }

    public static Result receiveOne(Context context, AuthenticatedTlsSession session,
                                    File destinationDirectory, TrustedDeviceStore trustedStore,
                                    IncomingTransferRequests requestStore, ApprovalHandler approval,
                                    long remainingQuota, TransferControl control) throws Exception {
        return receiveOne(context, session, destinationDirectory, trustedStore, requestStore,
                approval, remainingQuota, control, null);
    }

    public static Result receiveOne(Context context, AuthenticatedTlsSession session,
                                    File destinationDirectory, TrustedDeviceStore trustedStore,
                                    IncomingTransferRequests requestStore, ApprovalHandler approval,
                                    long remainingQuota, TransferControl control,
                                    ProgressListener progress) throws Exception {
        return receiveOne(context, session, destinationDirectory, trustedStore, requestStore,
                approval, remainingQuota, control, progress, null);
    }

    public static Result receiveOne(Context context, AuthenticatedTlsSession session,
                                    File destinationDirectory, TrustedDeviceStore trustedStore,
                                    IncomingTransferRequests requestStore, ApprovalHandler approval,
                                    long remainingQuota, TransferControl control,
                                    ProgressListener progress, PeerRateLimiter rateLimiter) throws Exception {
        if (control == null) throw new IllegalArgumentException("Transfer control is required.");
        if (context == null || session == null || destinationDirectory == null
                || requestStore == null || approval == null) {
            throw new IllegalArgumentException("Missing receive parameters.");
        }
        JSONObject offer = receiveControl(session);
        if ("revoke-trust".equals(offer.optString("type"))) {
            if (!session.getLocalDeviceId().equals(offer.optString("targetDeviceId"))) {
                throw new SecurityException("Trust revocation target does not match this installation.");
            }
            if (trustedStore != null && trustedStore.isTrusted(session.getPeerDeviceId())) {
                trustedStore.removeTrustedDevice(session.getPeerDeviceId());
            }
            JSONObject acknowledgement = new JSONObject();
            acknowledgement.put("type", "trust-revoked");
            acknowledgement.put("targetDeviceId", session.getLocalDeviceId());
            sendControl(session, acknowledgement);
            throw new RemoteRevocationException();
        }
        if (!"offer".equals(offer.optString("type"))) throw new IOException("Invalid transfer offer.");
        if (rateLimiter != null && !rateLimiter.allow(
                session.getPeerDeviceId(), android.os.SystemClock.elapsedRealtime())) {
            sendDecision(session, false);
            throw new IOException("This device has sent too many transfer requests. Try again later.");
        }
        String name = validateName(offer.optString("name"));
        long size = offer.optLong("size", -1);
        String transferId = offer.optString("transferId");
        if (size < 0 || size > remainingQuota || !transferId.matches("[A-Za-z0-9-]{1,64}")) {
            sendDecision(session, false);
            throw new IOException("File exceeds the available receive quota or has invalid metadata.");
        }
        if (!destinationDirectory.exists() && !destinationDirectory.mkdirs()) {
            sendDecision(session, false);
            throw new IOException("Could not prepare the destination folder.");
        }
        if (!destinationDirectory.isDirectory() || !destinationDirectory.canWrite()) {
            sendDecision(session, false);
            throw new IOException("Destination folder is not writable.");
        }
        File finalFile = SafeDestination.resolve(destinationDirectory, name);
        String peerDisplayName = session.getPeerDeviceId();
        if (trustedStore != null) {
            for (TrustedDeviceStore.TrustedDevice device : trustedStore.listTrustedDevices()) {
                if (device.deviceId.equals(session.getPeerDeviceId())) {
                    peerDisplayName = device.displayName;
                    break;
                }
            }
        }
        IncomingTransferRequests.Request request = requestStore.create(
                session.getPeerDeviceId(), peerDisplayName, name, size,
                android.os.SystemClock.elapsedRealtime());

        IncomingRequestPolicy.Decision policy = IncomingRequestPolicy.evaluate(
                trustedStore, session.getPeerDeviceId(), true, size, remainingQuota,
                destinationDirectory.canWrite(), finalFile.getParentFile().equals(destinationDirectory.getCanonicalFile()),
                true);
        boolean accepted;
        if (policy == IncomingRequestPolicy.Decision.REJECT) {
            accepted = false;
        } else if (policy == IncomingRequestPolicy.Decision.AUTO_ACCEPT_ELIGIBLE) {
            accepted = true;
        } else {
            accepted = approval.approve(request);
        }

        if (!accepted) {
            safeReject(requestStore, request.requestId);
            sendDecision(session, false);
            throw new IOException("Receiver rejected or timed out the transfer request.");
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        File temporary = SafeDestination.temporarySibling(finalFile, transferId);
        if (!temporary.exists() && !temporary.createNewFile()) {
            safeReject(requestStore, request.requestId);
            sendDecision(session, false);
            throw new IOException("Could not create a temporary transfer file.");
        }
        long received = temporary.length();
        if (received > size) {
            temporary.delete();
            if (!temporary.createNewFile()) throw new IOException("Could not reset an invalid partial file.");
            received = 0;
        }
        long resumeOffset = received;
        if (received > 0) {
            try (FileInputStream prefix = new FileInputStream(temporary)) {
                byte[] prefixBuffer = new byte[64 * 1024];
                int prefixCount;
                while ((prefixCount = prefix.read(prefixBuffer)) != -1) {
                    if (prefixCount > 0) digest.update(prefixBuffer, 0, prefixCount);
                }
            }
        }
        boolean finalized = false;
        boolean keepPartial = false;
        try {
            try {
                requestStore.accept(request.requestId, android.os.SystemClock.elapsedRealtime());
            } catch (IllegalStateException expired) {
                sendDecision(session, false);
                throw new IOException("The receiver approval expired.", expired);
            }
            sendDecision(session, true, resumeOffset);
            keepPartial = true;
            if (progress != null && resumeOffset > 0) progress.onProgress(resumeOffset, size);
            try (FileOutputStream output = new FileOutputStream(temporary, resumeOffset > 0)) {
                while (true) {
                    control.checkpoint();
                    byte[] chunk = session.receiveChunk();
                    if (chunk == null) throw new IOException("Connection ended before file completed.");
                    if (chunk.length == 0) break;
                    if (received > size - chunk.length) throw new IOException("Received more bytes than offered.");
                    output.write(chunk);
                    digest.update(chunk);
                    received += chunk.length;
                    if (progress != null) progress.onProgress(received, size);
                }
                output.flush();
                output.getFD().sync();
            }

            JSONObject finish = receiveControl(session);
            String actualHash = TransferStreams.toHex(digest.digest());
            if (!"finish".equals(finish.optString("type"))
                    || finish.optLong("size", -1) != size
                    || received != size
                    || !actualHash.equalsIgnoreCase(finish.optString("sha256"))) {
                keepPartial = false;
                temporary.delete();
                throw new IOException("File size or SHA-256 verification failed.");
            }
            if (new TransferHistoryStore(context).hasReceivedHash(actualHash)) {
                keepPartial = false;
                temporary.delete();
                JSONObject duplicate = new JSONObject();
                duplicate.put("type", "duplicate");
                duplicate.put("size", received);
                duplicate.put("sha256", actualHash);
                sendControl(session, duplicate);
                return new Result(name, received, actualHash, null, null, null, true);
            }
            if (finalFile.exists()) throw new IOException("Destination file already exists.");
            if (!finalFile.createNewFile()) throw new IOException("Could not reserve destination file.");
            if (!temporary.renameTo(finalFile)) {
                finalFile.delete();
                throw new IOException("Could not atomically finalize received file.");
            }
            finalized = true;

            JSONObject complete = new JSONObject();
            complete.put("type", "complete");
            complete.put("size", received);
            complete.put("sha256", actualHash);
            sendControl(session, complete);
            return new Result(name, received, actualHash, finalFile);
        } finally {
            if (!finalized && !keepPartial && temporary.exists()) temporary.delete();
        }
    }

    public static void sendTrustRevocation(AuthenticatedTlsSession session) throws Exception {
        if (session == null) throw new IllegalArgumentException("Authenticated session is required.");
        JSONObject revoke = new JSONObject();
        revoke.put("type", "revoke-trust");
        revoke.put("targetDeviceId", session.getPeerDeviceId());
        sendControl(session, revoke);
        JSONObject acknowledgement = receiveControl(session);
        if (!"trust-revoked".equals(acknowledgement.optString("type"))
                || !session.getPeerDeviceId().equals(acknowledgement.optString("targetDeviceId"))) {
            throw new SecurityException("Remote device did not confirm trust revocation.");
        }
    }

    /** Receive into a user-selected SAF folder and finalize only after SHA-256 verification. */
    public static Result receiveOneToTree(Context context, AuthenticatedTlsSession session,
                                          Uri treeUri, TrustedDeviceStore trustedStore,
                                          IncomingTransferRequests requestStore, ApprovalHandler approval,
                                          long remainingQuota, TransferControl control) throws Exception {
        return receiveOneToTree(context, session, treeUri, trustedStore, requestStore,
                approval, remainingQuota, control, null);
    }

    public static Result receiveOneToTree(Context context, AuthenticatedTlsSession session,
                                          Uri treeUri, TrustedDeviceStore trustedStore,
                                          IncomingTransferRequests requestStore, ApprovalHandler approval,
                                          long remainingQuota, TransferControl control,
                                          ProgressListener progress) throws Exception {
        return receiveOneToTree(context, session, treeUri, trustedStore, requestStore,
                approval, remainingQuota, control, progress, null);
    }

    public static Result receiveOneToTree(Context context, AuthenticatedTlsSession session,
                                          Uri treeUri, TrustedDeviceStore trustedStore,
                                          IncomingTransferRequests requestStore, ApprovalHandler approval,
                                          long remainingQuota, TransferControl control,
                                          ProgressListener progress, PeerRateLimiter rateLimiter) throws Exception {
        if (context == null || session == null || treeUri == null || requestStore == null
                || approval == null || control == null) {
            throw new IllegalArgumentException("Missing SAF receive parameters.");
        }
        JSONObject offer = receiveControl(session);
        if ("revoke-trust".equals(offer.optString("type"))) {
            if (!session.getLocalDeviceId().equals(offer.optString("targetDeviceId"))) {
                throw new SecurityException("Trust revocation target does not match this installation.");
            }
            if (trustedStore != null && trustedStore.isTrusted(session.getPeerDeviceId())) {
                trustedStore.removeTrustedDevice(session.getPeerDeviceId());
            }
            JSONObject acknowledgement = new JSONObject();
            acknowledgement.put("type", "trust-revoked");
            acknowledgement.put("targetDeviceId", session.getLocalDeviceId());
            sendControl(session, acknowledgement);
            throw new RemoteRevocationException();
        }
        if (!"offer".equals(offer.optString("type"))) throw new IOException("Invalid transfer offer.");
        androidx.documentfile.provider.DocumentFile root =
                androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri);
        if (root == null || !root.isDirectory() || !root.canWrite()) {
            sendDecision(session, false);
            throw new IOException("The selected receive folder is unavailable or read-only.");
        }
        if (rateLimiter != null && !rateLimiter.allow(
                session.getPeerDeviceId(), android.os.SystemClock.elapsedRealtime())) {
            sendDecision(session, false);
            throw new IOException("This device has sent too many transfer requests. Try again later.");
        }
        String name = validateName(offer.optString("name"));
        long size = offer.optLong("size", -1);
        String transferId = offer.optString("transferId");
        if (size < 0 || size > remainingQuota
                || !transferId.matches("[A-Za-z0-9-]{1,64}")) {
            sendDecision(session, false);
            throw new IOException("File exceeds the available receive quota or has invalid metadata.");
        }
        if (root.findFile(name) != null) {
            sendDecision(session, false);
            throw new IOException("A file with this name already exists in the selected folder.");
        }

        String peerDisplayName = session.getPeerDeviceId();
        if (trustedStore != null) {
            for (TrustedDeviceStore.TrustedDevice device : trustedStore.listTrustedDevices()) {
                if (device.deviceId.equals(session.getPeerDeviceId())) {
                    peerDisplayName = device.displayName;
                    break;
                }
            }
        }
        IncomingTransferRequests.Request request = requestStore.create(
                session.getPeerDeviceId(), peerDisplayName, name, size, android.os.SystemClock.elapsedRealtime());
        IncomingRequestPolicy.Decision policy = IncomingRequestPolicy.evaluate(
                trustedStore, session.getPeerDeviceId(), true, size, remainingQuota,
                root.canWrite(), true, true);
        boolean accepted = policy == IncomingRequestPolicy.Decision.AUTO_ACCEPT_ELIGIBLE
                || (policy == IncomingRequestPolicy.Decision.REQUIRE_USER_APPROVAL && approval.approve(request));
        if (!accepted) {
            requestStore.reject(request.requestId, android.os.SystemClock.elapsedRealtime());
            sendDecision(session, false);
            throw new IOException("Receiver rejected the transfer.");
        }
        String tempName = "predrop-" + transferId + ".part";
        androidx.documentfile.provider.DocumentFile temp = root.findFile(tempName);
        if (temp != null && (!temp.isFile() || temp.length() < 0 || temp.length() > size)) {
            temp.delete();
            temp = null;
        }
        if (temp == null) temp = root.createFile("application/octet-stream", tempName);
        if (temp == null || !tempName.equals(temp.getName())) {
            if (temp != null) temp.delete();
            safeReject(requestStore, request.requestId);
            sendDecision(session, false);
            throw new IOException("Could not create a temporary file in the selected folder.");
        }
        long resumeOffset = temp.length();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        if (resumeOffset > 0) {
            try (InputStream prefix = context.getContentResolver().openInputStream(temp.getUri())) {
                if (prefix == null) throw new IOException("Could not verify the saved partial file.");
                byte[] prefixBuffer = new byte[64 * 1024];
                int prefixCount;
                while ((prefixCount = prefix.read(prefixBuffer)) != -1) {
                    if (prefixCount > 0) digest.update(prefixBuffer, 0, prefixCount);
                }
            }
        }
        boolean finalized = false;
        boolean keepPartial = false;
        try {
            try {
                requestStore.accept(request.requestId, android.os.SystemClock.elapsedRealtime());
            } catch (IllegalStateException expired) {
                sendDecision(session, false);
                throw new IOException("The receiver approval expired.", expired);
            }
            sendDecision(session, true, resumeOffset);
            keepPartial = true;
            if (progress != null && resumeOffset > 0) progress.onProgress(resumeOffset, size);
            long received = resumeOffset;
            try (java.io.OutputStream output = context.getContentResolver()
                    .openOutputStream(temp.getUri(), resumeOffset > 0 ? "wa" : "w")) {
                if (output == null) throw new IOException("Could not open the temporary receive file.");
                while (true) {
                    control.checkpoint();
                    byte[] chunk = session.receiveChunk();
                    if (chunk == null) throw new IOException("Connection ended before file completed.");
                    if (chunk.length == 0) break;
                    if (received > size - chunk.length) throw new IOException("Received more bytes than offered.");
                    output.write(chunk);
                    digest.update(chunk);
                    received += chunk.length;
                    if (progress != null) progress.onProgress(received, size);
                }
                output.flush();
            }
            String actualHash = TransferStreams.toHex(digest.digest());
            JSONObject finish = receiveControl(session);
            if (!"finish".equals(finish.optString("type"))
                    || finish.optLong("size", -1) != size || received != size
                    || !actualHash.equalsIgnoreCase(finish.optString("sha256"))) {
                keepPartial = false;
                temp.delete();
                throw new IOException("File size or SHA-256 verification failed.");
            }
            if (new TransferHistoryStore(context).hasReceivedHash(actualHash)) {
                keepPartial = false;
                temp.delete();
                JSONObject duplicate = new JSONObject();
                duplicate.put("type", "duplicate");
                duplicate.put("size", received);
                duplicate.put("sha256", actualHash);
                sendControl(session, duplicate);
                return new Result(name, received, actualHash, null, null, null, true);
            }
            if (root.findFile(name) != null) {
                keepPartial = false;
                temp.delete();
                throw new IOException("Destination file already exists.");
            }
            if (!temp.renameTo(name)) throw new IOException("The selected provider could not finalize the received file.");
            androidx.documentfile.provider.DocumentFile saved = root.findFile(name);
            if (saved == null || !saved.isFile()) throw new IOException("Finalized file could not be verified.");
            finalized = true;
            JSONObject complete = new JSONObject();
            complete.put("type", "complete");
            complete.put("size", received);
            complete.put("sha256", actualHash);
            sendControl(session, complete);
            return new Result(name, received, actualHash, null, saved.getUri());
        } finally {
            if (!finalized && !keepPartial && temp.exists()) temp.delete();
        }
    }

    private static void safeReject(IncomingTransferRequests store, String requestId) {
        try { store.reject(requestId, android.os.SystemClock.elapsedRealtime()); }
        catch (IllegalStateException ignored) { }
    }

    private static void sendDecision(AuthenticatedTlsSession session, boolean accepted) throws Exception {
        sendDecision(session, accepted, 0L);
    }

    private static void sendDecision(AuthenticatedTlsSession session, boolean accepted, long offset) throws Exception {
        JSONObject reply = new JSONObject();
        reply.put("type", accepted ? "accept" : "reject");
        if (accepted) reply.put("offset", Math.max(0L, offset));
        sendControl(session, reply);
    }

    private static void sendControl(AuthenticatedTlsSession session, JSONObject value) throws Exception {
        value.put("version", 1);
        byte[] bytes = value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length == 0 || bytes.length > 16 * 1024) throw new IOException("Invalid transfer control message.");
        session.sendChunk(bytes, 0, bytes.length);
    }

    private static JSONObject receiveControl(AuthenticatedTlsSession session) throws Exception {
        byte[] bytes = session.receiveChunk();
        if (bytes == null || bytes.length == 0 || bytes.length > 16 * 1024)
            throw new IOException("Missing or invalid transfer control message.");
        try {
            JSONObject message = new JSONObject(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            if (message.optInt("version", -1) != 1) {
                throw new IOException("Unsupported Predrop transfer protocol version.");
            }
            return message;
        } catch (JSONException e) {
            throw new IOException("Malformed transfer control message.", e);
        }
    }

    private static long querySize(ContentResolver resolver, Uri uri) {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).length();
        }
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (Exception ignored) { }
        return -1;
    }

    private static String validateName(String value) throws IOException {
        return SafeFileName.validate(value == null ? null : value.trim());
    }
}
