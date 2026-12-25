package app.predrop.transfer;

import org.junit.Test;
import static org.junit.Assert.*;

public class TransferProgressTest {
    @Test public void calculatesProgressPercentAndEtaSafely() {
        TransferProgress tracker = new TransferProgress();
        TransferProgress.Snapshot snapshot = tracker.update(50, 100);
        assertEquals(50, snapshot.percent);
        assertEquals(50, snapshot.bytesTransferred);
        assertEquals(100, snapshot.totalBytes);
    }

    @Test public void completedTransferReportsOneHundredPercent() {
        TransferProgress tracker = new TransferProgress();
        TransferProgress.Snapshot snapshot = tracker.update(4096, 4096);
        assertEquals(100, snapshot.percent);
        assertEquals(0, snapshot.etaSeconds);
    }
}
