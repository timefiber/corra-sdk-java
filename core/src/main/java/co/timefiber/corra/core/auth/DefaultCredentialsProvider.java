package co.timefiber.corra.core.auth;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.SystemSettings;
import java.util.ArrayList;
import java.util.List;

/**
 * The default credentials chain, tried in order:
 *
 * <ol>
 *   <li>system properties {@code corra.accessKeyId} and {@code corra.secretAccessKey};</li>
 *   <li>environment variables {@code CORRA_ACCESS_KEY_ID} and {@code CORRA_SECRET_ACCESS_KEY};</li>
 *   <li>the profile of {@code ~/.corra/credentials} named by {@code corra.profile} /
 *       {@code CORRA_PROFILE} (else {@code default}).</li>
 * </ol>
 *
 * <p>The first source that has credentials wins; it is remembered, so later calls do not search
 * again (the credentials themselves are read again each time a token is needed, so a rotated key
 * in a file is picked up).
 */
public final class DefaultCredentialsProvider implements CorraCredentialsProvider {
    private final List<CorraCredentialsProvider> chain;
    private volatile CorraCredentialsProvider found;

    private DefaultCredentialsProvider(SystemSettings settings) {
        List<CorraCredentialsProvider> c = new ArrayList<>();
        c.add(SystemPropertyCredentialsProvider.create());
        c.add(EnvironmentVariableCredentialsProvider.create(settings));
        c.add(ProfileCredentialsProvider.create(null, settings));
        this.chain = c;
    }

    /** @return the default chain */
    public static DefaultCredentialsProvider create() {
        return new DefaultCredentialsProvider(SystemSettings.system());
    }

    /**
     * For tests: environment and home directory from these settings.
     *
     * @param settings the settings
     * @return the chain
     */
    public static DefaultCredentialsProvider create(SystemSettings settings) {
        return new DefaultCredentialsProvider(settings);
    }

    @Override
    public CorraCredentials resolveCredentials() {
        CorraCredentialsProvider f = found;
        if (f != null) {
            return f.resolveCredentials();
        }
        StringBuilder why = new StringBuilder();
        for (CorraCredentialsProvider p : chain) {
            try {
                CorraCredentials c = p.resolveCredentials();
                found = p;
                return c;
            } catch (CorraClientException e) {
                why.append("\n  ").append(p).append(": ").append(e.getMessage());
            }
        }
        throw new CorraClientException("No Corra credentials found. Set CORRA_ACCESS_KEY_ID and CORRA_SECRET_ACCESS_KEY, "
                + "or add a profile to ~/.corra/credentials, or pass credentialsProvider(...) to the client builder. Tried:" + why);
    }

    @Override
    public String toString() {
        return "DefaultCredentialsProvider";
    }
}
