package app.predrop.transfer;

import org.junit.Test;

import static org.junit.Assert.*;

public class IncomingTransferRequestsTest {
    @Test public void requestRequiresExplicitAcceptance() {
        IncomingTransferRequests store = new IncomingTransferRequests();
        IncomingTransferRequests.Request request = store.create(
                "device-a", "Phone", "photo.jpg", 1024, 1000L);
        assertEquals(IncomingTransferRequests.Status.WAITING, request.status);
        assertEquals(IncomingTransferRequests.Status.ACCEPTED,
                store.accept(request.requestId, 2000L).status);
    }

    @Test public void requestExpiresAfterTimeout() {
        IncomingTransferRequests store = new IncomingTransferRequests();
        IncomingTransferRequests.Request request = store.create(
                "device-a", "Phone", "photo.jpg", 1024, 1000L);
        assertEquals(IncomingTransferRequests.Status.EXPIRED,
                store.snapshot(62_000L).get(request.requestId).status);
    }

    @Test(expected = IllegalArgumentException.class)
    public void pathTraversalNameIsRejected() {
        new IncomingTransferRequests().create(
                "device-a", "Phone", "../secret.txt", 12, 1000L);
    }

    @Test(expected = IllegalStateException.class)
    public void requestCannotBeAcceptedTwice() {
        IncomingTransferRequests store = new IncomingTransferRequests();
        IncomingTransferRequests.Request request = store.create(
                "device-a", "Phone", "photo.jpg", 1024, 1000L);
        store.accept(request.requestId, 2000L);
        store.accept(request.requestId, 3000L);
    }
}
