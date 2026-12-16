package co.timefiber.corra.core.auth;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.ProfileFile;
import co.timefiber.corra.core.internal.SystemSettings;
import java.nio.file.Path;
import java.util.Map;

/**
 * Reads a profile of the shared credentials file, {@code ~/.corra/credentials} (or the file named by
 * {@code CORRA_SHARED_CREDENTIALS_FILE}):
 *
 * <pre>
 * [default]
 * corra_access_key_id = CAKQ2D7N4V6X2Z3B5C7H
 * corra_secret_access_key = ...
 *
 * [uploads]
 * corra_access_key_id = ...
 * corra_secret_access_key = ...
 * </pre>
 *
 * <p>The profile is the one named here, else the {@code corra.profile} system property, else
 * {@code CORRA_PROFILE}, else {@code default}. Keep the file readable only by you
 * ({@code chmod 600}).
 */
public final class ProfileCredentialsProvider implements CorraCredentialsProvider {
    private final String profileName;
    private final SystemSettings settings;

    private ProfileCredentialsProvider(String profileName, SystemSettings settings) {
        this.profileName = profileName;
        this.settings = settings;
    }

    /** @return a provider for the profile chosen by system property, environment or "default" */
    public static ProfileCredentialsProvider create() {
        return new ProfileCredentialsProvider(null, SystemSettings.system());
    }

    /**
     * @param profileName the profile to read
     * @return the provider
     */
    public static ProfileCredentialsProvider create(String profileName) {
        return new ProfileCredentialsProvider(profileName, SystemSettings.system());
    }

    /**
     * For tests: resolve paths and variables from these settings.
     *
     * @param profileName the profile, or null for the default choice
     * @param settings the settings
     * @return the provider
     */
    public static ProfileCredentialsProvider create(String profileName, SystemSettings settings) {
        return new ProfileCredentialsProvider(profileName, settings);
    }

    @Override
    public CorraCredentials resolveCredentials() {
        String name = profileName != null ? profileName : ProfileFile.profileName(settings);
        Path file = ProfileFile.credentialsFile(settings);
        Map<String, String> profile = ProfileFile.read(file).profile(name);
        if (profile == null) {
            throw new CorraClientException("Profile [" + name + "] is not in " + file + ".");
        }
        String id = profile.get("corra_access_key_id");
        String secret = profile.get("corra_secret_access_key");
        if (id == null || secret == null) {
            throw new CorraClientException("Profile [" + name + "] in " + file
                    + " needs corra_access_key_id and corra_secret_access_key.");
        }
        return CorraCredentials.create(id, secret);
    }

    @Override
    public String toString() {
        return "ProfileCredentialsProvider(" + (profileName == null ? "default choice" : profileName) + ")";
    }
}
