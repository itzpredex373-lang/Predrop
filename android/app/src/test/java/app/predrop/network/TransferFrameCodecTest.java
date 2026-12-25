package app.predrop.network;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import static org.junit.Assert.*;

public class TransferFrameCodecTest {
    @Test public void roundTripsPayloadAndEmptyEndMarker() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        TransferFrameCodec.write(output, new byte[] {9, 1, 2, 3, 8}, 1, 3);
        TransferFrameCodec.write(output, new byte[0], 0, 0);
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertArrayEquals(new byte[] {1, 2, 3}, TransferFrameCodec.read(input));
        assertArrayEquals(new byte[0], TransferFrameCodec.read(input));
        assertNull(TransferFrameCodec.read(input));
    }

    @Test public void cleanEofBeforeHeaderIsNotTruncation() throws Exception {
        assertNull(TransferFrameCodec.read(new DataInputStream(new ByteArrayInputStream(new byte[0]))));
    }

    @Test public void rejectsPartialHeader() throws Exception {
        for (byte[] header : new byte[][] {{0}, {0, 0}, {0, 0, 0}}) {
            try {
                TransferFrameCodec.read(new DataInputStream(new ByteArrayInputStream(header)));
                fail("Expected truncated header rejection.");
            } catch (EOFException expected) { }
        }
    }

    @Test public void rejectsPartialPayload() throws Exception {
        try {
            TransferFrameCodec.read(new DataInputStream(
                    new ByteArrayInputStream(new byte[] {0, 0, 0, 3, 1, 2})));
            fail("Expected truncated payload rejection.");
        } catch (EOFException expected) { }
    }

    @Test public void rejectsOversizedAndNegativeFrames() throws Exception {
        for (byte[] header : new byte[][] {
                {(byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff},
                {0, 1, 0, 1}
        }) {
            try {
                TransferFrameCodec.read(new DataInputStream(new ByteArrayInputStream(header)));
                fail("Expected invalid length rejection.");
            } catch (IOException expected) { }
        }
    }

    @Test public void rejectsOverflowingWriteBounds() throws Exception {
        try {
            TransferFrameCodec.write(new DataOutputStream(new ByteArrayOutputStream()),
                    new byte[4], 2, Integer.MAX_VALUE);
            fail("Expected bounds rejection.");
        } catch (IllegalArgumentException expected) { }
    }
}
