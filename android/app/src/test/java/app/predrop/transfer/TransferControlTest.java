package app.predrop.transfer;

import org.junit.Test;
import java.io.InterruptedIOException;
import static org.junit.Assert.*;

public class TransferControlTest {
    @Test public void cancelStopsAtNextCheckpoint() {
        TransferControl control = new TransferControl();
        control.cancel();
        try {
            control.checkpoint();
            fail("Expected cancellation.");
        } catch (InterruptedIOException expected) {
            assertTrue(expected.getMessage().contains("cancelled"));
        }
    }

    @Test public void resumeClearsPause() throws Exception {
        TransferControl control = new TransferControl();
        control.pause();
        assertTrue(control.isPaused());
        control.resume();
        assertFalse(control.isPaused());
        control.checkpoint();
    }
}
