package co.timefiber.corra.core.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The SDK's logger: SLF4J, with every message and argument passed through {@link Redactor} so no
 * token, secret or password reaches a log. Logger names start with {@code co.timefiber.corra};
 * {@code co.timefiber.corra.request} logs one DEBUG line per HTTP attempt.
 */
public final class CorraLog {
    private final Logger log;

    private CorraLog(Logger log) {
        this.log = log;
    }

    /**
     * @param name the logger name
     * @return the logger
     */
    public static CorraLog get(String name) {
        return new CorraLog(LoggerFactory.getLogger(name));
    }

    /** @return whether DEBUG is on */
    public boolean isDebugEnabled() {
        return log.isDebugEnabled();
    }

    /**
     * @param format an SLF4J format
     * @param args arguments
     */
    public void debug(String format, Object... args) {
        if (log.isDebugEnabled()) {
            log.debug(Redactor.redact(format), clean(args));
        }
    }

    /**
     * @param format an SLF4J format
     * @param args arguments
     */
    public void info(String format, Object... args) {
        if (log.isInfoEnabled()) {
            log.info(Redactor.redact(format), clean(args));
        }
    }

    /**
     * @param format an SLF4J format
     * @param args arguments
     */
    public void warn(String format, Object... args) {
        if (log.isWarnEnabled()) {
            log.warn(Redactor.redact(format), clean(args));
        }
    }

    private static Object[] clean(Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            out[i] = a == null || a instanceof Number || a instanceof Boolean ? a : Redactor.redact(String.valueOf(a));
        }
        return out;
    }
}
