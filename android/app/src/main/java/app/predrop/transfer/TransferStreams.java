package app.predrop.transfer;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Bounded-memory file streaming and SHA-256 helper shared by the future TLS transport. */
public final class TransferStreams {
    public static final int DEFAULT_BUFFER_SIZE = 64 * 1024;
    private TransferStreams() { }

    public interface Progress {
        void onProgress(long bytesTransferred, long totalBytes);
        boolean isCancelled();
    }

    public static byte[] copyAndHash(Context context, Uri source, java.io.OutputStream destination,
                                     long totalBytes, Progress progress) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 is required on Android.", e); }
        ContentResolver resolver = context.getContentResolver();
        long copied = 0;
        byte[] buffer = new byte[DEFAULT_BUFFER_SIZE];
        try (InputStream input = resolver.openInputStream(source)) {
            if (input == null) throw new IOException("Android could not open the selected file.");
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (progress != null && progress.isCancelled()) throw new IOException("Transfer cancelled.");
                destination.write(buffer, 0, count);
                digest.update(buffer, 0, count);
                copied += count;
                if (progress != null) progress.onProgress(copied, totalBytes);
            }
            destination.flush();
            return digest.digest();
        }
    }

    public static String toHex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }
}
