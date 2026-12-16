package co.timefiber.corra.core.pagination;

import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * An {@link Iterable} that can also be streamed. Each iteration calls Corra again from the first page.
 *
 * @param <T> the element type
 */
@FunctionalInterface
public interface CorraIterable<T> extends Iterable<T> {
    /** @return a sequential stream over the elements, fetched lazily */
    default Stream<T> stream() {
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(iterator(), Spliterator.ORDERED), false);
    }
}
