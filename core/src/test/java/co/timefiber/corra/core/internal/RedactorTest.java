package co.timefiber.corra.core.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RedactorTest {
    @Test
    void bearerAndBasic() {
        String r = Redactor.redact("Authorization: Bearer abcdefghijklmnop.qrs and Basic Q0FLOnNlY3JldA==");
        assertFalse(r.contains("abcdefghijklmnop"));
        assertFalse(r.contains("Q0FLOnNlY3JldA"));
    }

    @Test
    void jsonSecrets() {
        String r = Redactor.redact("{\"access_token\":\"tok123456\",\"password\": \"p@ss\",\"name\":\"x\"}");
        assertEquals("{\"access_token\":\"***\",\"password\": \"***\",\"name\":\"x\"}", r);
    }

    @Test
    void formSecrets() {
        String r = Redactor.redact("grant_type=client_credentials&client_secret=abc123&resource=urn");
        assertTrue(r.contains("client_secret=***"));
        assertTrue(r.contains("resource=urn"));
    }

    @Test
    void jwt() {
        String r = Redactor.redact("token eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJDQUsifQ.c2lnbmF0dXJlLXZhbHVl end");
        assertEquals("token *** end", r);
    }

    @Test
    void knownSecret() {
        assertEquals("x *** y", Redactor.redact("x s3cr3t-v@lue y", "s3cr3t-v@lue"));
    }
}
