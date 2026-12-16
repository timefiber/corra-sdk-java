package co.timefiber.corra.mcp;

import co.timefiber.corra.core.exception.CorraClientException;
import co.timefiber.corra.mcp.WarehouseMcpTools.QueryMetricArgs;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The arguments of the Warehouse MCP tool {@code query_metric}. The argument names come from
 * {@link WarehouseMcpTools.QueryMetricArgs} (generated from the server's catalogue).
 */
public final class QueryMetricRequest {
    private final String metricId;
    private final LocalDate start;
    private final LocalDate end;
    private final List<String> dimensions;
    private final List<MetricFilter> filters;
    private final String grain;
    private final Integer limit;
    private final String comparablePeriod;

    private QueryMetricRequest(Builder b) {
        if (b.metricId == null || b.start == null || b.end == null) {
            throw new CorraClientException("query_metric needs metricId and timeRange(start, end).");
        }
        this.metricId = b.metricId;
        this.start = b.start;
        this.end = b.end;
        this.dimensions = Collections.unmodifiableList(new ArrayList<>(b.dimensions));
        this.filters = Collections.unmodifiableList(new ArrayList<>(b.filters));
        this.grain = b.grain;
        this.limit = b.limit;
        this.comparablePeriod = b.comparablePeriod;
    }

    /** @return a builder */
    public static Builder builder() {
        return new Builder();
    }

    /** @return the tool's arguments, by the catalogue's names */
    public Map<String, Object> toArguments() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put(QueryMetricArgs.METRIC_ID, metricId);
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("start", start.toString());
        range.put("end", end.toString());
        a.put(QueryMetricArgs.TIME_RANGE, range);
        if (!dimensions.isEmpty()) {
            a.put(QueryMetricArgs.DIMENSIONS, dimensions);
        }
        if (!filters.isEmpty()) {
            List<Map<String, Object>> f = new ArrayList<>();
            filters.forEach(x -> f.add(x.toArgument()));
            a.put(QueryMetricArgs.FILTERS, f);
        }
        if (grain != null) {
            a.put(QueryMetricArgs.GRAIN, grain);
        }
        if (limit != null) {
            a.put(QueryMetricArgs.LIMIT, limit);
        }
        if (comparablePeriod != null) {
            a.put(QueryMetricArgs.COMPARABLE_PERIOD, comparablePeriod);
        }
        return a;
    }

    /** Builds a {@link QueryMetricRequest}. */
    public static final class Builder {
        private String metricId;
        private LocalDate start;
        private LocalDate end;
        private final List<String> dimensions = new ArrayList<>();
        private final List<MetricFilter> filters = new ArrayList<>();
        private String grain;
        private Integer limit;
        private String comparablePeriod;

        private Builder() {
        }

        /**
         * @param v the metric's ID (from {@code find_metrics} or {@code warehouse://metrics})
         * @return this
         */
        public Builder metricId(String v) { this.metricId = v; return this; }

        /**
         * @param from the first day included
         * @param to the last day included (calendar days in the metric's time zone)
         * @return this
         */
        public Builder timeRange(LocalDate from, LocalDate to) { this.start = from; this.end = to; return this; }

        /**
         * @param v up to 3 dimension names to group by
         * @return this
         */
        public Builder dimensions(String... v) { this.dimensions.clear(); this.dimensions.addAll(Arrays.asList(v)); return this; }

        /**
         * @param v up to 10 filters
         * @return this
         */
        public Builder filters(MetricFilter... v) { this.filters.clear(); this.filters.addAll(Arrays.asList(v)); return this; }

        /**
         * @param v {@code day}, {@code week} or {@code month} (default: the metric's default grain)
         * @return this
         */
        public Builder grain(String v) { this.grain = v; return this; }

        /**
         * @param v 1-5000 rows (default and ceiling: the workload's row cap)
         * @return this
         */
        public Builder limit(Integer v) { this.limit = v; return this; }

        /**
         * @param v {@code previous_period} or {@code same_period_last_year}
         * @return this
         */
        public Builder comparablePeriod(String v) { this.comparablePeriod = v; return this; }

        /** @return the request */
        public QueryMetricRequest build() {
            return new QueryMetricRequest(this);
        }
    }
}
