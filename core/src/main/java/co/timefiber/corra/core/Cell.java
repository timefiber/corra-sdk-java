package co.timefiber.corra.core;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A Corra cell: the deployment a client talks to, like an AWS Region. Each cell has its own
 * endpoints for every Corra product and its own Corra account token endpoint.
 *
 * <p>{@link #NG} is Nigeria (production; Corra Data Warehouse and Corra DBaaS data is held in
 * AWS Lagos). The default credentials chain reads the cell from the {@code corra.region} system
 * property, the {@code CORRA_REGION} environment variable or the {@code region} of the profile
 * in {@code ~/.corra/config}.
 */
public final class Cell {
    private static final Pattern VALID = Pattern.compile("^[a-z][a-z0-9-]{0,30}$");

    /** Nigeria (production). */
    public static final Cell NG = new Cell("ng");
    /** Timefiber's staging cell. */
    public static final Cell STG = new Cell("stg");
    /** Timefiber's development cell. */
    public static final Cell DEV = new Cell("dev");

    private final String id;

    private Cell(String id) {
        this.id = id;
    }

    /**
     * The cell with this id, for example {@code "ng"}.
     *
     * @param id the cell id (lower case letters, digits and hyphens)
     * @return the cell
     * @throws IllegalArgumentException if the id is not a valid cell id
     */
    public static Cell of(String id) {
        Objects.requireNonNull(id, "id");
        String v = id.trim().toLowerCase(Locale.ROOT);
        if (!VALID.matcher(v).matches()) {
            throw new IllegalArgumentException("Not a Corra cell id: '" + id + "' (for example: ng)");
        }
        switch (v) {
            case "ng": return NG;
            case "stg": return STG;
            case "dev": return DEV;
            default: return new Cell(v);
        }
    }

    /** @return the cell id, for example {@code "ng"} */
    public String id() {
        return id;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Cell && ((Cell) o).id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return id;
    }
}
