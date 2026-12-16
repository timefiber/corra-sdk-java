package co.timefiber.corra.core;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rate limit Corra reported with an answer: {@code RateLimit-Policy: "access-key";q=100;w=60} and
 * {@code RateLimit: "access-key";r=42;t=17} (the IETF draft's structured fields, as every Corra product sends
 * them). Slow down before {@link #remaining()} reaches 0.
 */
public final class RateLimit {
    private static final Pattern PARAM = Pattern.compile(";\\s*([A-Za-z][A-Za-z0-9_-]*)\\s*=\\s*(-?\\d+)");
    private static final Pattern NAME = Pattern.compile("^\\s*(\"[^\"]*\"|[A-Za-z][A-Za-z0-9_.-]*)");

    private final String policy;
    private final Integer limit;
    private final Integer windowSeconds;
    private final Integer remaining;
    private final Integer resetSeconds;

    private RateLimit(String policy, Integer limit, Integer windowSeconds, Integer remaining, Integer resetSeconds) {
        this.policy = policy;
        this.limit = limit;
        this.windowSeconds = windowSeconds;
        this.remaining = remaining;
        this.resetSeconds = resetSeconds;
    }

    /**
     * Reads the headers; absent or malformed headers give an empty result, never an error.
     *
     * @param headers the response headers
     * @return the rate limit, or empty when Corra sent none
     */
    public static Optional<RateLimit> parse(Map<String, List<String>> headers) {
        String policyHeader = first(headers, "RateLimit-Policy");
        String stateHeader = first(headers, "RateLimit");
        if (policyHeader == null && stateHeader == null) {
            return Optional.empty();
        }
        String name = null;
        Integer q = null;
        Integer w = null;
        Integer r = null;
        Integer t = null;
        if (policyHeader != null) {
            name = name(policyHeader);
            q = param(policyHeader, "q");
            w = param(policyHeader, "w");
        }
        if (stateHeader != null) {
            if (name == null) {
                name = name(stateHeader);
            }
            r = param(stateHeader, "r");
            t = param(stateHeader, "t");
        }
        if (name == null && q == null && w == null && r == null && t == null) {
            return Optional.empty();
        }
        return Optional.of(new RateLimit(name, q, w, r, t));
    }

    private static String first(Map<String, List<String>> headers, String n) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(n) && e.getValue() != null && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }

    private static String name(String v) {
        // The first item of a structured-field list: "access-key";q=100;w=60
        String item = v.split(",", 2)[0];
        Matcher m = NAME.matcher(item);
        if (!m.find()) {
            return null;
        }
        String n = m.group(1);
        return n.startsWith("\"") ? n.substring(1, n.length() - 1) : n;
    }

    private static Integer param(String v, String key) {
        String item = v.split(",", 2)[0];
        Matcher m = PARAM.matcher(item);
        while (m.find()) {
            if (m.group(1).toLowerCase(Locale.ROOT).equals(key)) {
                try {
                    return Integer.valueOf(m.group(2));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** @return the policy's name, for example {@code access-key}, or null */
    public String policy() {
        return policy;
    }

    /** @return the calls allowed per window ({@code q}), if sent */
    public OptionalInt limit() {
        return limit == null ? OptionalInt.empty() : OptionalInt.of(limit);
    }

    /** @return the window in seconds ({@code w}), if sent */
    public OptionalInt windowSeconds() {
        return windowSeconds == null ? OptionalInt.empty() : OptionalInt.of(windowSeconds);
    }

    /** @return the calls left in this window ({@code r}), if sent */
    public OptionalInt remaining() {
        return remaining == null ? OptionalInt.empty() : OptionalInt.of(remaining);
    }

    /** @return the seconds until the window ends ({@code t}), if sent */
    public OptionalInt resetSeconds() {
        return resetSeconds == null ? OptionalInt.empty() : OptionalInt.of(resetSeconds);
    }

    @Override
    public String toString() {
        return "RateLimit(policy=" + policy + ", limit=" + limit + ", windowSeconds=" + windowSeconds + ", remaining=" + remaining
                + ", resetSeconds=" + resetSeconds + ")";
    }
}
