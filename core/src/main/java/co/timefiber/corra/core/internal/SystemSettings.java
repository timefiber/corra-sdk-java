package co.timefiber.corra.core.internal;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.function.Function;

/**
 * Where the SDK reads environment variables, system properties and the home directory. Tests
 * substitute their own; applications never need this.
 */
public final class SystemSettings {
    private static final SystemSettings SYSTEM = new SystemSettings(System::getenv, System::getProperty, null);

    private final Function<String, String> env;
    private final Function<String, String> props;
    private final Path home;

    private SystemSettings(Function<String, String> env, Function<String, String> props, Path home) {
        this.env = env;
        this.props = props;
        this.home = home;
    }

    /** @return the real process environment and system properties */
    public static SystemSettings system() {
        return SYSTEM;
    }

    /**
     * @param env environment variables
     * @param props system properties
     * @param home the home directory
     * @return settings for tests
     */
    public static SystemSettings of(Map<String, String> env, Map<String, String> props, Path home) {
        return new SystemSettings(env::get, props::get, home);
    }

    /**
     * @param name a variable
     * @return its value or null
     */
    public String env(String name) {
        return env.apply(name);
    }

    /**
     * @param name a property
     * @return its value or null
     */
    public String property(String name) {
        return props.apply(name);
    }

    /** @return the home directory */
    public Path home() {
        if (home != null) {
            return home;
        }
        String h = env("HOME");
        if (h == null || h.isEmpty()) {
            h = property("user.home");
        }
        return Paths.get(h == null ? "." : h);
    }

    /**
     * @param property a system property name
     * @param variable an environment variable name
     * @return the property if set, else the variable, else null (blank counts as unset)
     */
    public String setting(String property, String variable) {
        String v = property == null ? null : property(property);
        if (v == null || v.trim().isEmpty()) {
            v = variable == null ? null : env(variable);
        }
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }
}
