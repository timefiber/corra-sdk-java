package co.timefiber.corra.core.internal;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes secrets from text before the SDK logs it or puts it in an exception: bearer tokens,
 * HTTP Basic credentials, OAuth tokens and client secrets in JSON or forms, secret access keys
 * and passwords.
 */
public final class Redactor {
    private static final String MASK = "***";
    private static final Pattern[] PATTERNS = {
        // Authorization: Bearer <token> / Basic <b64>
        Pattern.compile("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}"),
        // "access_token": "...", "secret_access_key": "...", "password": "...", "client_secret": "..."
        Pattern.compile("(?i)(\"(?:access_token|refresh_token|id_token|client_secret|secret_access_key|corra_secret_access_key|secretAccessKey|password|secret)\"\\s*:\\s*\")([^\"]*)(\")"),
        // form or query: client_secret=...&, access_token=..., password=...
        Pattern.compile("(?i)\\b(access_token|refresh_token|client_secret|secret_access_key|corra_secret_access_key|password)=([^&\\s]+)"),
        // a bare JWT
        Pattern.compile("\\beyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\b"),
    };

    private Redactor() {
    }

    /**
     * @param text any text, may be null
     * @return the text with secrets replaced by {@code ***}
     */
    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String s = PATTERNS[0].matcher(text).replaceAll("$1 " + MASK);
        Matcher m = PATTERNS[1].matcher(s);
        s = m.replaceAll("$1" + MASK + "$3");
        s = PATTERNS[2].matcher(s).replaceAll("$1=" + MASK);
        s = PATTERNS[3].matcher(s).replaceAll(MASK);
        return s;
    }

    /**
     * Masks one known secret value wherever it appears.
     *
     * @param text the text
     * @param secret the secret, may be null
     * @return the text without the secret
     */
    public static String redact(String text, String secret) {
        String s = redact(text);
        if (s != null && secret != null && secret.length() >= 4) {
            s = s.replace(secret, MASK);
        }
        return s;
    }
}
