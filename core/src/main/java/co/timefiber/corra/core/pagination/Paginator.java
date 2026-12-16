package co.timefiber.corra.core.pagination;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Iterates over the pages of a list operation: each page is a response; {@link #items()} flattens
 * them. Pages are fetched lazily, one call per page; iteration stops when Corra returns no next
 * token (or the same token twice).
 *
 * @param <Q> the request type
 * @param <R> the response (page) type
 * @param <I> the item type
 */
public class Paginator<Q, R, I> implements CorraIterable<R> {
    private final Q firstRequest;
    private final Function<Q, R> call;
    private final BiFunction<Q, R, String> nextToken;
    private final BiFunction<Q, String, Q> withToken;
    private final Function<R, List<I>> items;

    /**
     * @param firstRequest the first page's request
     * @param call fetches one page
     * @param nextToken the next page's token from a page and its request, or null at the end
     * @param withToken the request for the page with this token
     * @param items a page's items
     */
    protected Paginator(Q firstRequest, Function<Q, R> call, BiFunction<Q, R, String> nextToken, BiFunction<Q, String, Q> withToken,
            Function<R, List<I>> items) {
        this.firstRequest = Objects.requireNonNull(firstRequest, "request");
        this.call = call;
        this.nextToken = nextToken;
        this.withToken = withToken;
        this.items = items;
    }

    @Override
    public Iterator<R> iterator() {
        return new Iterator<R>() {
            private Q next = firstRequest;
            private String lastToken;

            @Override
            public boolean hasNext() {
                return next != null;
            }

            @Override
            public R next() {
                if (next == null) {
                    throw new NoSuchElementException();
                }
                R page = call.apply(next);
                String t = nextToken.apply(next, page);
                if (t == null || t.isEmpty() || t.equals(lastToken)) {
                    next = null;
                } else {
                    lastToken = t;
                    next = withToken.apply(next, t);
                }
                return page;
            }
        };
    }

    /** @return every item of every page, fetched lazily */
    public CorraIterable<I> items() {
        return () -> new Iterator<I>() {
            private final Iterator<R> pages = Paginator.this.iterator();
            private Iterator<I> current = Collections.emptyIterator();

            @Override
            public boolean hasNext() {
                while (!current.hasNext() && pages.hasNext()) {
                    List<I> l = items.apply(pages.next());
                    current = l == null ? Collections.<I>emptyIterator() : l.iterator();
                }
                return current.hasNext();
            }

            @Override
            public I next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return current.next();
            }
        };
    }
}
