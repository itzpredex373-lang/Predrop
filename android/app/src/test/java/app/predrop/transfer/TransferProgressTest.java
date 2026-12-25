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

    @Test public void clampsProgressAboveOfferedSize() {
        TransferProgress tracker = new TransferProgress();
        assertEquals(100, tracker.update(120, 100).percent);
    }

    @Test public void ignoresRegressingTransferredByteCount() {
        TransferProgress tracker = new TransferProgress();
        tracker.update(40, 100);
        TransferProgress.Snapshot snapshot = tracker.update(20, 100);
        assertEquals(40, snapshot.bytesTransferred);
        assertEquals(100, snapshot.totalBytes);
    }

    @Test public void zeroLengthTransferHasNoEta() {
        TransferProgress tracker = new TransferProgress();
        TransferProgress.Snapshot snapshot = tracker.update(0, 0);
        assertEquals(0, snapshot.percent);
        assertEquals(0, snapshot.etaSeconds);
    }
}
