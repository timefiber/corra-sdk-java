package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.exception.CorraClientException;
import java.time.Duration;

/** How the SDK waits between attempts; tests substitute one that does not sleep. */
@FunctionalInterface
public interface Sleeper {
    /** Thread.sleep. */
    Sleeper SYSTEM = d -> {
        if (d.isZero() || d.isNegative()) {
            return;
        }
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CorraClientException("Interrupted while waiting to retry", e);
        }
    };

    /** @param d how long */
    void sleep(Duration d);
}
