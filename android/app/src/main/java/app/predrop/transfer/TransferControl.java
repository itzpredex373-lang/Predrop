package app.predrop.transfer;

import java.io.InterruptedIOException;

/** Thread-safe pause/resume/cancel signal checked between bounded transfer chunks. */
public final class TransferControl {
    private boolean paused;
    private boolean cancelled;
    private Runnable cancelAction;

    public synchronized void pause() {
        if (!cancelled) paused = true;
    }

    public synchronized void resume() {
        paused = false;
        notifyAll();
    }

    public void cancel() {
        Runnable action;
        synchronized (this) {
            cancelled = true;
            paused = false;
            action = cancelAction;
            notifyAll();
        }
        if (action != null) action.run();
    }

    public void setCancelAction(Runnable action) {
        boolean runNow;
        synchronized (this) {
            cancelAction = action;
            runNow = cancelled;
        }
        if (runNow && action != null) action.run();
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
