package co.timefiber.corra.core;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Corra marked the call deprecated: the {@code Deprecation} header (RFC 9745), the {@code Sunset} date
 * (RFC 8594) and a {@code Link} with {@code rel="deprecation"} or {@code rel="sunset"} explaining it. Corra
 * DBaaS sends them, for example, when a {@code cdb_} service-account key is used. The SDK also logs one WARN
 * per client and operation on the logger {@code co.timefiber.corra.deprecation}.
 */
public final class Deprecation {
    private static final Pattern LINK = Pattern.compile("<([^>]*)>\\s*((?:;[^,<]*)*)");
    private static final Pattern REL = Pattern.compile(";\\s*rel\\s*=\\s*\"?([^\";,]*)\"?", Pattern.CASE_INSENSITIVE);

    private final String deprecation;
    private final String sunset;
    private final String link;

    private Deprecation(String deprecation, String sunset, String link) {
        this.deprecation = deprecation;
        this.sunset = sunset;
        this.link = link;
    }

    /**
     * Reads the headers; malformed values are kept as sent, never an error.
     *
     * @param headers the response headers
     * @return the deprecation, or empty when the answer carries neither {@code Deprecation} nor {@code Sunset}
     *     nor a deprecation link
     */
    public static Optional<Deprecation> parse(Map<String, List<String>> headers) {
        String d = first(headers, "Deprecation");
        String s = first(headers, "Sunset");
        String l = null;
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Link") || e.getValue() == null) {
                continue;
            }
            for (String v : e.getValue()) {
                Matcher m = LINK.matcher(v);
                while (m.find() && l == null) {
                    Matcher r = REL.matcher(m.group(2));
                    while (r.find()) {
                        for (String rel : r.group(1).trim().split("\\s+")) {
                            if (rel.equalsIgnoreCase("deprecation") || (rel.equalsIgnoreCase("sunset") && l == null)) {
                                l = m.group(1).trim();
                            }
                        }
                    }
                }
            }
        }
        if (d == null && s == null && l == null) {
            return Optional.empty();
        }
        return Optional.of(new Deprecation(d == null ? null : d.trim(), s == null ? null : s.trim(), l));
    }

    private static String first(Map<String, List<String>> headers, String n) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(n) && e.getValue() != null && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }

    /** @return the {@code Deprecation} header as sent (for example {@code @1767225600} or {@code true}), or null */
    public String deprecation() {
        return deprecation;
    }

    /** @return the {@code Sunset} header as sent (an HTTP date), or null */
    public String sunset() {
        return sunset;
    }

    /** @return the deprecation (or sunset) link's URL, or null */
    public String link() {
        return link;
    }

    @Override
    public String toString() {
        return "Deprecation(deprecation=" + deprecation + ", sunset=" + sunset + ", link=" + link + ")";
    }
}
