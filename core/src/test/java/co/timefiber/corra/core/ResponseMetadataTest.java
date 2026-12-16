package co.timefiber.corra.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResponseMetadataTest {
    private static Map<String, List<String>> h(String... kv) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.computeIfAbsent(kv[i], k -> new java.util.ArrayList<>()).add(kv[i + 1]);
        }
        return m;
    }

    @Test
    void everythingParsed() {
        ResponseMetadata m = ResponseMetadata.of(201, "req-1", h(
                "idempotency-replayed", "true",
                "RateLimit-Policy", "\"access-key\";q=100;w=60",
                "ratelimit", "\"access-key\";r=42;t=17",
                "Deprecation", "@1767225600",
                "Sunset", "Wed, 01 Jul 2026 00:00:00 GMT",
                "Link", "<https://docs.corra.timefiber.co/keys>; rel=\"deprecation\"; type=\"text/html\""));
        assertEquals(201, m.statusCode());
        assertEquals("req-1", m.requestId());
        assertTrue(m.idempotencyReplayed());
        RateLimit r = m.rateLimit().get();
        assertEquals("access-key", r.policy());
        assertEquals(100, r.limit().getAsInt());
        assertEquals(60, r.windowSeconds().getAsInt());
        assertEquals(42, r.remaining().getAsInt());
        assertEquals(17, r.resetSeconds().getAsInt());
        Deprecation d = m.deprecation().get();
        assertEquals("@1767225600", d.deprecation());
        assertEquals("Wed, 01 Jul 2026 00:00:00 GMT", d.sunset());
        assertEquals("https://docs.corra.timefiber.co/keys", d.link());
    }

    @Test
    void dbaasReplayAlias() {
        assertTrue(ResponseMetadata.of(200, null, h("Idempotent-Replayed", "true")).idempotencyReplayed());
        assertFalse(ResponseMetadata.of(200, null, h("Idempotent-Replayed", "false")).idempotencyReplayed());
    }

    @Test
    void absentOrMalformedHeadersAreTolerated() {
        ResponseMetadata none = ResponseMetadata.of(200, null, Collections.emptyMap());
        assertFalse(none.idempotencyReplayed());
        assertFalse(none.rateLimit().isPresent());
        assertFalse(none.deprecation().isPresent());

        ResponseMetadata bad = ResponseMetadata.of(200, null, h("RateLimit", "garbage;;r=abc", "RateLimit-Policy", ";;;", "Link", "nonsense"));
        RateLimit r = bad.rateLimit().orElse(null);
        if (r != null) {
            assertFalse(r.remaining().isPresent());
            assertFalse(r.limit().isPresent());
        }
        assertFalse(bad.deprecation().isPresent());

        ResponseMetadata onlyState = ResponseMetadata.of(200, null, h("RateLimit", "\"access-key\";r=0;t=5"));
        assertEquals(0, onlyState.rateLimit().get().remaining().getAsInt());
        assertFalse(onlyState.rateLimit().get().limit().isPresent());

        Deprecation onlyFlag = ResponseMetadata.of(200, null, h("Deprecation", "true")).deprecation().get();
        assertNull(onlyFlag.sunset());
        assertNull(onlyFlag.link());
    }
}
