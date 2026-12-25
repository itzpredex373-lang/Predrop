package app.predrop.transfer;

import java.io.InterruptedIOException;

/** Thread-safe pause/resume/cancel signal checked between bounded transfer chunks. */
public final class TransferControl {
    private boolean paused;
    private boolean cancelled;

    public synchronized void pause() {
        if (!cancelled) paused = true;
    }

    public synchronized void resume() {
        paused = false;
        notifyAll();
    }

    public synchronized void cancel() {
        cancelled = true;
        paused = false;
        notifyAll();
    }

    public synchronized boolean isPaused() { return paused; }
    public synchronized boolean isCancelled() { return cancelled; }

    public synchronized void checkpoint() throws InterruptedIOException {
        while (paused && !cancelled) {
            try { wait(); }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Transfer interrupted.");
            }
        }
        if (cancelled) throw new InterruptedIOException("Transfer cancelled.");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Transfer interrupted.");
    }
}
