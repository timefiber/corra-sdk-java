package co.timefiber.corra.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.core.internal.SystemSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CredentialsChainTest {
    @TempDir
    Path home;

    private final Map<String, String> env = new HashMap<>();

    @AfterEach
    void clearProps() {
        System.clearProperty(SystemPropertyCredentialsProvider.ACCESS_KEY_ID);
        System.clearProperty(SystemPropertyCredentialsProvider.SECRET_ACCESS_KEY);
    }

    private SystemSettings settings() {
        return SystemSettings.of(env, new HashMap<>(), home);
    }

    private void writeCredentials(String content) throws IOException {
        Files.createDirectories(home.resolve(".corra"));
        Files.write(home.resolve(".corra/credentials"), content.getBytes());
    }

    @Test
    void systemPropertiesComeFirst() throws IOException {
        System.setProperty(SystemPropertyCredentialsProvider.ACCESS_KEY_ID, "CAKSYSPROP0000000001");
        System.setProperty(SystemPropertyCredentialsProvider.SECRET_ACCESS_KEY, "secret-from-props");
        env.put("CORRA_ACCESS_KEY_ID", "CAKENVIRONMENT000001");
        env.put("CORRA_SECRET_ACCESS_KEY", "secret-from-env");
        writeCredentials("[default]\ncorra_access_key_id=CAKPROFILE0000000001\ncorra_secret_access_key=s\n");
        assertEquals("CAKSYSPROP0000000001", DefaultCredentialsProvider.create(settings()).resolveCredentials().accessKeyId());
    }

    @Test
    void environmentBeforeProfile() throws IOException {
        env.put("CORRA_ACCESS_KEY_ID", "CAKENVIRONMENT000001");
        env.put("CORRA_SECRET_ACCESS_KEY", "secret-from-env");
        writeCredentials("[default]\ncorra_access_key_id=CAKPROFILE0000000001\ncorra_secret_access_key=s\n");
        assertEquals("CAKENVIRONMENT000001", DefaultCredentialsProvider.create(settings()).resolveCredentials().accessKeyId());
    }

    @Test
    void namedProfileFromCorraProfile() throws IOException {
        env.put("CORRA_PROFILE", "uploads");
        writeCredentials("# comment\n[default]\ncorra_access_key_id=CAKDEFAULT0000000001\ncorra_secret_access_key=a\n\n"
                + "[uploads]\ncorra_access_key_id = CAKUPLOADS0000000001\ncorra_secret_access_key = b\n");
        CorraCredentials c = DefaultCredentialsProvider.create(settings()).resolveCredentials();
        assertEquals("CAKUPLOADS0000000001", c.accessKeyId());
        assertEquals("b", c.secretAccessKey());
    }

    @Test
    void nothingFoundExplainsEverySource() {
        CorraClientException e = assertThrows(CorraClientException.class,
                () -> DefaultCredentialsProvider.create(settings()).resolveCredentials());
        assertTrue(e.getMessage().contains("CORRA_ACCESS_KEY_ID"));
        assertTrue(e.getMessage().contains("ProfileCredentialsProvider"));
    }

    @Test
    void toStringNeverShowsTheSecret() {
        CorraCredentials c = CorraCredentials.create("CAKQ2D7N4V6X2Z3B5C7H", "very-secret-value-0123456789abcdefghijkl");
        assertFalse(c.toString().contains("very-secret"));
        assertTrue(c.toString().contains("CAKQ2D7N4V6X2Z3B5C7H"));
    }

    @Test
    void missingProfileIsAnError() throws IOException {
        writeCredentials("[default]\ncorra_access_key_id=CAKDEFAULT0000000001\ncorra_secret_access_key=a\n");
        assertThrows(CorraClientException.class, () -> ProfileCredentialsProvider.create("other", settings()).resolveCredentials());
    }
}
