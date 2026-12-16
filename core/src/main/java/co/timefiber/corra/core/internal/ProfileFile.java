package co.timefiber.corra.core.internal;

import co.timefiber.corra.core.exception.CorraClientException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The INI files {@code ~/.corra/credentials} and {@code ~/.corra/config}. Sections are
 * {@code [name]}; in the config file {@code [profile name]} is accepted as well (the AWS CLI
 * convention). Lines starting with {@code #} or {@code ;} are comments.
 */
public final class ProfileFile {
    private final Map<String, Map<String, String>> profiles;

    private ProfileFile(Map<String, Map<String, String>> profiles) {
        this.profiles = profiles;
    }

    /**
     * @param settings where to look
     * @return the profile name to use
     */
    public static String profileName(SystemSettings settings) {
        String p = settings.setting("corra.profile", "CORRA_PROFILE");
        return p == null ? "default" : p;
    }

    /**
     * @param settings where to look
     * @return the credentials file path
     */
    public static Path credentialsFile(SystemSettings settings) {
        String f = settings.setting("corra.sharedCredentialsFile", "CORRA_SHARED_CREDENTIALS_FILE");
        return f != null ? Paths.get(f) : settings.home().resolve(".corra").resolve("credentials");
    }

    /**
     * @param settings where to look
     * @return the config file path
     */
    public static Path configFile(SystemSettings settings) {
        String f = settings.setting("corra.configFile", "CORRA_CONFIG_FILE");
        return f != null ? Paths.get(f) : settings.home().resolve(".corra").resolve("config");
    }

    /**
     * @param file the file; a missing file reads as empty
     * @return the parsed file
     */
    public static ProfileFile read(Path file) {
        if (!Files.isRegularFile(file)) {
            return new ProfileFile(Collections.emptyMap());
        }
        try {
            return parse(Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new CorraClientException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param lines the file's lines
     * @return the parsed file
     */
    public static ProfileFile parse(List<String> lines) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        Map<String, String> current = null;
        String subsection = null;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                String name = line.substring(1, line.length() - 1).trim();
                if (name.startsWith("profile ")) {
                    name = name.substring("profile ".length()).trim();
                }
                current = out.computeIfAbsent(name, k -> new LinkedHashMap<>());
                subsection = null;
                continue;
            }
            int eq = line.indexOf('=');
            if (current == null || eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT);
            String value = line.substring(eq + 1).trim();
            boolean indented = Character.isWhitespace(raw.charAt(0));
            if (indented && subsection != null) {
                // A per-product setting: "datawarehouse =" then indented "max_attempts = 8" lines.
                current.put(subsection + "." + key, value);
                continue;
            }
            if (value.isEmpty()) {
                subsection = key;
                continue;
            }
            subsection = null;
            current.put(key, value);
        }
        return new ProfileFile(out);
    }

    /**
     * @param name a profile
     * @return its properties, or null if absent
     */
    public Map<String, String> profile(String name) {
        return profiles.get(name);
    }
}
