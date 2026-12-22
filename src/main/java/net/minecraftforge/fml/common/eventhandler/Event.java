package net.minecraftforge.fml.common.eventhandler;

/** Base event. Stub surface for the forge-free (Lunar) runtime. */
public class Event {
    private boolean canceled = false;
    private Result result = Result.DEFAULT;

    public enum Result {
        DENY, DEFAULT, ALLOW
    }

    public boolean isCancelable() {
        // The real classes are ASM-injected with @Cancelable checks; every
        // event this client cancels is cancelable on the real forge side too.
        return true;
    }

    public boolean isCanceled() {
        return canceled;
    }

    public void setCanceled(boolean cancel) {
        if (!isCancelable()) {
            throw new IllegalArgumentException("Attempted to cancel a uncancelable event");
        }
        canceled = cancel;
    }

    public boolean hasResult() {
        return false;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result value) {
        result = value;
    }
}
