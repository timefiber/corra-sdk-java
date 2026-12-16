package co.timefiber.corra.core.pagination;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PaginatorTest {
    static final class Page {
        final List<String> items;
        final String next;

        Page(List<String> items, String next) {
            this.items = items;
            this.next = next;
        }
    }

    static final class Pages extends Paginator<String, Page, String> {
        Pages(AtomicInteger calls) {
            super("", t -> {
                calls.incrementAndGet();
                switch (t) {
                    case "": return new Page(Arrays.asList("a", "b"), "p2");
                    case "p2": return new Page(Collections.singletonList("c"), "p3");
                    default: return new Page(Collections.<String>emptyList(), null);
                }
            }, (q, r) -> r.next, (q, t) -> t, r -> r.items);
        }
    }

    @Test
    void iteratesEveryItemLazily() {
        AtomicInteger calls = new AtomicInteger();
        Pages p = new Pages(calls);
        assertEquals(0, calls.get());
        assertEquals(Arrays.asList("a", "b", "c"), p.items().stream().collect(Collectors.toList()));
        assertEquals(3, calls.get());
        assertEquals("a", p.items().iterator().next());
        assertEquals(4, calls.get());
    }
}
