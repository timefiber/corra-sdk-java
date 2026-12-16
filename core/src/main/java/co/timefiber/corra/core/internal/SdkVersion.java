package co.timefiber.corra.core.internal;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Properties;

/** The SDK version and the user agent it sends. */
public final class SdkVersion {
    /** This SDK's version, for example "1.0.0". */
    public static final String VERSION = load();

    private SdkVersion() {
    }

    private static String load() {
        try (InputStream in = SdkVersion.class.getResourceAsStream("version.properties")) {
            if (in == null) {
                return "unknown";
            }
            Properties p = new Properties();
            p.load(in);
            return p.getProperty("version", "unknown");
        } catch (IOException e) {
            return "unknown";
        }
    }

    /**
     * {@code corra-sdk-java/1.0.0 java/17.0.9 os/Linux#6.1 service/datawarehouse [app/<id>]}.
     *
     * @param service the product key
     * @param appId the application id the caller set, or null
     * @return the user agent
     */
    public static String userAgent(String service, String appId) {
        StringBuilder s = new StringBuilder("corra-sdk-java/").append(VERSION)
                .append(" java/").append(token(System.getProperty("java.version")))
                .append(" os/").append(token(System.getProperty("os.name"))).append('#').append(token(System.getProperty("os.version")))
                .append(" service/").append(service);
        if (appId != null && !appId.trim().isEmpty()) {
            s.append(" app/").append(token(appId.trim()));
        }
        return s.toString();
    }

    private static String token(String v) {
        if (v == null) {
            return "unknown";
        }
        return v.replaceAll("[^A-Za-z0-9.!#$%&'*+^_`|~-]", "_").toLowerCase(Locale.ROOT).isEmpty() ? "unknown"
                : v.replaceAll("[^A-Za-z0-9.!#$%&'*+^_`|~-]", "_");
    }
}
