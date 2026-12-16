package co.timefiber.corra.core.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RetryPolicyTest {
    @Test
    void fullJitterStaysUnderTheCap() {
        RetryPolicy p = RetryPolicy.builder().baseDelay(Duration.ofMillis(100)).maxBackoff(Duration.ofSeconds(1)).build();
        for (int i = 0; i < 200; i++) {
            Duration d = p.delayBeforeRetry(i % 10, null);
            assertTrue(!d.isNegative() && d.toMillis() <= 1000, d.toString());
            assertTrue(p.delayBeforeRetry(0, null).toMillis() <= 100);
        }
    }

    @Test
    void retryAfterIsHonouredButCapped() {
        RetryPolicy p = RetryPolicy.builder().maxRetryAfter(Duration.ofSeconds(30)).build();
        assertTrue(p.delayBeforeRetry(0, Duration.ofSeconds(5)).toMillis() >= 5000);
        assertTrue(p.delayBeforeRetry(0, Duration.ofMinutes(10)).toMillis() <= 30_000);
        assertTrue(p.retryAfterTooLong(Duration.ofSeconds(31)));
        assertFalse(p.retryAfterTooLong(Duration.ofSeconds(30)));
        assertFalse(p.retryAfterTooLong(null));
    }

    @Test
    void sharedDefaults() {
        RetryPolicy p = RetryPolicy.defaultPolicy();
        assertEquals(5, p.maxAttempts());
        assertEquals(Duration.ofMillis(500), p.baseDelay());
        assertEquals(Duration.ofSeconds(20), p.maxBackoff());
        assertEquals(Duration.ofSeconds(120), p.maxRetryAfter());
        for (int i = 0; i < 200; i++) {
            assertTrue(p.delayBeforeRetry(0, null).toMillis() <= 500);
            assertTrue(p.delayBeforeRetry(10, null).toMillis() <= 20_000);
        }
    }
}
