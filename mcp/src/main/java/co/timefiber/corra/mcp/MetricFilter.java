package co.timefiber.corra.mcp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A {@code query_metric} filter: a dimension equal to one value ({@code eq}) or to one of up to 50 ({@code in}).
 *
 * @param dimension the dimension's name (as {@code get_metric_definition} lists it)
 * @param op {@code eq} or {@code in}
 * @param values the values
 */
public record MetricFilter(String dimension, String op, List<String> values) {
    /**
     * @param dimension a dimension name
     * @param value its value
     * @return the filter {@code dimension = value}
     */
    public static MetricFilter eq(String dimension, String value) {
        return new MetricFilter(dimension, "eq", Collections.singletonList(value));
    }

    /**
     * @param dimension a dimension name
     * @param values 1-50 values
     * @return the filter {@code dimension in (values)}
     */
    public static MetricFilter in(String dimension, String... values) {
        return new MetricFilter(dimension, "in", Collections.unmodifiableList(new ArrayList<>(Arrays.asList(values))));
    }

    Map<String, Object> toArgument() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dimension", dimension);
        m.put("op", op);
        m.put("values", values);
        return m;
    }
}
