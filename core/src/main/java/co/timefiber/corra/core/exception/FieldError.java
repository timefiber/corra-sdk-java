package co.timefiber.corra.core.exception;

import java.util.Objects;

/**
 * One field-level problem of a refused request (RFC 9457 {@code errors[]}): where it is, a stable code, and a
 * message for people.
 */
public final class FieldError {
    private final String pointer;
    private final String code;
    private final String message;

    /**
     * @param pointer a JSON Pointer into the request body, or {@code #/query/<name>} / {@code #/header/<name>}
     * @param code a validation keyword or domain code, for example {@code required}
     * @param message for people
     */
    public FieldError(String pointer, String code, String message) {
        this.pointer = pointer;
        this.code = code;
        this.message = message;
    }

    /** @return where the problem is (a JSON Pointer), or null */
    public String pointer() {
        return pointer;
    }

    /** @return the stable code, or null */
    public String code() {
        return code;
    }

    /** @return the message, for people, or null */
    public String message() {
        return message;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof FieldError)) {
            return false;
        }
        FieldError f = (FieldError) o;
        return Objects.equals(pointer, f.pointer) && Objects.equals(code, f.code) && Objects.equals(message, f.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(pointer, code, message);
    }

    @Override
    public String toString() {
        return "FieldError(pointer=" + pointer + ", code=" + code + ", message=" + message + ")";
    }
}
