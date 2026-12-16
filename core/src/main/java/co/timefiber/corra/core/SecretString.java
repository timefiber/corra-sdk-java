package co.timefiber.corra.core;

import java.util.Objects;

/**
 * A secret (for example a database password delivered by Corra DBaaS). {@link #toString()} never shows it,
 * so it does not reach a log by accident; call {@link #value()} where you need it, for example to store it in
 * your own secret store.
 */
public final class SecretString {
    private final String value;

    private SecretString(String value) {
        this.value = Objects.requireNonNull(value, "value");
    }

    /**
     * @param value the secret
     * @return the secret, masked in {@link #toString()}
     */
    public static SecretString of(String value) {
        return new SecretString(value);
    }

    /** @return the secret itself: handle it with care */
    public String value() {
        return value;
    }

    /** @return the number of characters */
    public int length() {
        return value.length();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SecretString && java.security.MessageDigest.isEqual(
                value.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                ((SecretString) o).value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    /** @return {@code "*** secret ***"}, never the secret */
    @Override
    public String toString() {
        return "*** secret ***";
    }
}
