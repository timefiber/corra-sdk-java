package co.timefiber.corra.core.waiters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.WaiterFailureException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Iterator;
import org.junit.jupiter.api.Test;

class WaiterTest {
    private static Waiter<String> waiter() {
        return Waiter.<String>builder("waitUntilDone")
                .delay(Duration.ZERO)
                .sleeper(d -> { })
                .addAcceptor(WaiterAcceptor.successOnResponse("done"::equals))
                .addAcceptor(WaiterAcceptor.failureOnResponse("failed"::equals, r -> "it failed"))
                .build();
    }

    @Test
    void pollsUntilSuccess() {
        Iterator<String> states = Arrays.asList("queued", "running", "done").iterator();
        WaiterResponse<String> r = waiter().run(states::next, null);
        assertEquals("done", r.matched().response().orElseThrow());
        assertEquals(3, r.attemptsExecuted());
    }

    @Test
    void failureStateThrows() {
        Iterator<String> states = Arrays.asList("running", "failed").iterator();
        WaiterFailureException e = assertThrows(WaiterFailureException.class, () -> waiter().run(states::next, null));
        assertTrue(e.getMessage().contains("it failed"));
        assertEquals("failed", e.lastResponse());
    }

    @Test
    void attemptsRunOut() {
        WaiterFailureException e = assertThrows(WaiterFailureException.class,
                () -> waiter().run(() -> "running", WaiterOverrideConfiguration.builder().maxAttempts(4).build()));
        assertTrue(e.getMessage().contains("4 poll"));
    }
}
