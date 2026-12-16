package co.timefiber.corra.core.internal;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** Reading response headers (names case-insensitive). */
public final class Headers {
    private Headers() {
    }

    /**
     * @param headers headers
     * @param name a name
     * @return the first value or null
     */
    public static String first(Map<String, List<String>> headers, String name) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }

    /**
     * @param headers headers
     * @return X-Request-Id, else Corra-Request-Id, else null
     */
    public static String requestId(Map<String, List<String>> headers) {
        String v = first(headers, "X-Request-Id");
        return v != null ? v : first(headers, "Corra-Request-Id");
    }

    /**
     * @param headers headers
     * @return Retry-After (seconds or an HTTP date), or null
     */
    public static Duration retryAfter(Map<String, List<String>> headers) {
        String v = first(headers, "Retry-After");
        if (v == null) {
            return null;
        }
        v = v.trim();
        try {
            return Duration.ofMillis((long) (Double.parseDouble(v) * 1000));
        } catch (NumberFormatException e) {
            try {
                ZonedDateTime t = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME);
                Duration d = Duration.between(ZonedDateTime.now(t.getZone()), t);
                return d.isNegative() ? Duration.ZERO : d;
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }
}
