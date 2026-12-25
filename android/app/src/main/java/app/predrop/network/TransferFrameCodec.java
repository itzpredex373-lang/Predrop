package app.predrop.network;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;

/** Length-prefixed, bounded transfer frame codec. A null read means clean EOF before a header. */
final class TransferFrameCodec {
    static final int MAX_FRAME_BYTES = 64 * 1024;

    private TransferFrameCodec() { }

    static void write(DataOutputStream output, byte[] data, int offset, int length)
            throws IOException {
        if (output == null || data == null || offset < 0 || length < 0
                || offset > data.length || length > data.length - offset
                || length > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("Invalid transfer chunk.");
        }
        output.writeInt(length);
        output.write(data, offset, length);
        output.flush();
    }

    static byte[] read(DataInputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("Input stream is required.");
        int first = input.read();
        if (first == -1) return null;
        int second = input.read();
        int third = input.read();
        int fourth = input.read();
        if ((second | third | fourth) < 0) {
            throw new EOFException("Truncated Predrop transfer frame header.");
        }
        int length = ((first & 0xff) << 24) | ((second & 0xff) << 16)
                | ((third & 0xff) << 8) | (fourth & 0xff);
        if (length < 0 || length > MAX_FRAME_BYTES) {
            throw new IOException("Invalid transfer chunk length.");
        }
        byte[] chunk = new byte[length];
        input.readFully(chunk);
        return chunk;
    }
}
