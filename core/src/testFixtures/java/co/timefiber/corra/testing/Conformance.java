package co.timefiber.corra.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import co.timefiber.corra.core.exception.CorraServiceException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Checks every Corra SDK makes the same way: exception names, waiter states, tenant neutrality. */
public final class Conformance {
    private Conformance() {
    }

    /**
     * The generated code -> class map must equal the canonical table exactly: same codes, same names, and each
     * class's direct base is its category (core.exception.&lt;Category&gt;Exception) or the product's base exception.
     *
     * @param service the table's service key
     * @param generated the generated map
     * @param productBase the product's base exception
     */
    public static void assertExceptionNames(String service, Map<String, Class<? extends CorraServiceException>> generated,
            Class<?> productBase) throws IOException {
        JsonNode table;
        try (InputStream in = Conformance.class.getClassLoader().getResourceAsStream("error-names.json")) {
            assertTrue(in != null, "error-names.json fixture missing");
            table = new ObjectMapper().readTree(in).path("services").path(service);
        }
        Map<String, String> want = new TreeMap<>();
        Map<String, String> wantBase = new TreeMap<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = table.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            want.put(e.getKey(), e.getValue().path("java").asText());
            JsonNode c = e.getValue().get("category");
            wantBase.put(e.getKey(), c == null || c.isNull() ? productBase.getName()
                    : "co.timefiber.corra.core.exception." + c.asText() + "Exception");
        }
        Map<String, String> got = new TreeMap<>();
        Map<String, String> gotBase = new TreeMap<>();
        for (Map.Entry<String, Class<? extends CorraServiceException>> e : generated.entrySet()) {
            got.put(e.getKey(), e.getValue().getSimpleName());
            gotBase.put(e.getKey(), e.getValue().getSuperclass().getName());
        }
        assertTrue(!want.isEmpty(), "no codes for " + service);
        assertEquals(want, got, "code -> class names");
        assertEquals(wantBase, gotBase, "code -> category base");
    }

    /**
     * @param contractFile the contract's file name in contracts/
     * @return the contract
     */
    public static JsonNode contract(String contractFile) throws IOException {
        Path p = Paths.get(System.getProperty("corra.contractsDir"), contractFile);
        return new ObjectMapper(new YAMLFactory()).readTree(p.toFile());
    }

    private static JsonNode deref(JsonNode root, JsonNode n) {
        int guard = 0;
        while (n != null && n.has("$ref") && guard++ < 20) {
            JsonNode t = root;
            for (String part : n.get("$ref").asText().substring(2).split("/")) {
                t = t.path(part);
            }
            n = t;
        }
        return n;
    }

    /**
     * The states a schema member allows: its enum, or (when the contract lists them only in prose) the backticked
     * words of its description.
     *
     * @param root the contract
     * @param schema a component schema name
     * @param pointer member path, e.g. "status" or "load/status"
     * @return the states
     */
    public static Set<String> states(JsonNode root, String schema, String pointer) {
        JsonNode s = deref(root, root.path("components").path("schemas").path(schema));
        for (String part : pointer.split("/")) {
            s = deref(root, properties(root, s).path(part));
        }
        Set<String> out = new LinkedHashSet<>();
        collectEnum(root, s, out);
        if (out.isEmpty()) {
            Matcher m = Pattern.compile("`([a-z_]+)`").matcher(s.path("description").asText(""));
            while (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static JsonNode properties(JsonNode root, JsonNode s) {
        if (s.has("properties")) {
            return s.get("properties");
        }
        com.fasterxml.jackson.databind.node.ObjectNode merged = new ObjectMapper().createObjectNode();
        for (String k : new String[] {"allOf", "anyOf", "oneOf"}) {
            for (JsonNode b : s.path(k)) {
                JsonNode d = deref(root, b);
                if (d.has("properties")) {
                    merged.setAll((com.fasterxml.jackson.databind.node.ObjectNode) d.get("properties"));
                } else {
                    merged.setAll((com.fasterxml.jackson.databind.node.ObjectNode) properties(root, d));
                }
            }
        }
        return merged;
    }

    private static void collectEnum(JsonNode root, JsonNode s, Set<String> out) {
        JsonNode d = deref(root, s);
        for (JsonNode v : d.path("enum")) {
            out.add(v.asText());
        }
        for (String k : new String[] {"anyOf", "oneOf", "allOf"}) {
            for (JsonNode b : d.path(k)) {
                collectEnum(root, b, out);
            }
        }
    }

    /**
     * @param allowed the contract's states
     * @param used the states a waiter uses
     */
    public static void assertStatesExist(Set<String> allowed, Collection<String> used) {
        assertTrue(!allowed.isEmpty(), "no states in the contract");
        for (String u : used) {
            assertTrue(allowed.contains(u), "state " + u + " is not in the contract: " + allowed);
        }
    }

    /** Names a tenant-specific Intelligence filter or a tenant once had; no generated name may contain them. */
    public static final List<String> TENANT_WORDS = List.of("portfolio_id", "event_ids", "channel_ids", "customer_type_codes");

    /** SHA-256 of former customer names, kept as hashes so this public code never spells them out. */
    private static final Map<Integer, String> TENANT_NAME_HASHES = Map.of(
            6, "83006a438f94daf3a7dd9c7b27f70c15e443c0ca55d58fcdfa76899ae466b455",
            8, "2e21a046e35efd3b3edc102753a19e5b99b6be67ed745dc564f6d286879041e1");

    /** True when any substring of {@code text} hashes to a former customer name. */
    public static boolean namesACustomer(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        try {
            java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
            for (Map.Entry<Integer, String> e : TENANT_NAME_HASHES.entrySet()) {
                int n = e.getKey();
                for (int i = 0; i + n <= t.length(); i++) {
                    byte[] d = sha.digest(t.substring(i, i + n).getBytes(StandardCharsets.UTF_8));
                    StringBuilder hex = new StringBuilder();
                    for (byte b : d) {
                        hex.append(String.format("%02x", b));
                    }
                    if (hex.toString().equals(e.getValue())) {
                        return true;
                    }
                }
            }
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        return false;
    }

    /**
     * No generated operation, parameter or type is named after a tenant or a tenant's filters. Checks the generated
     * sources' identifiers and wire names (snake_case and camelCase forms).
     *
     * @param extraForbidden more words (e.g. "countries" on GetChartData)
     */
    public static void assertTenantNeutral(String... extraForbidden) throws IOException {
        Path dir = Paths.get(System.getProperty("corra.generatedDir"));
        List<String> words = new ArrayList<>(TENANT_WORDS);
        for (String w : TENANT_WORDS) {
            words.add(camel(w));
        }
        List<Path> files;
        try (Stream<Path> s = Files.walk(dir)) {
            files = s.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList());
        }
        assertTrue(files.size() > 10, "no generated sources in " + dir);
        List<String> hits = new ArrayList<>();
        for (Path f : files) {
            // Identifiers, wire names and file names only: Javadoc prose is the contract's text.
            String code = Files.readAllLines(f, StandardCharsets.UTF_8).stream()
                    .filter(l -> !l.trim().startsWith("*") && !l.trim().startsWith("/**") && !l.trim().startsWith("//"))
                    .collect(Collectors.joining("\n")).toLowerCase(Locale.ROOT);
            String name = f.getFileName().toString().toLowerCase(Locale.ROOT);
            if (namesACustomer(code) || namesACustomer(name)) {
                hits.add(f.getFileName() + ": a former customer name");
            }
            for (String w : words) {
                String lw = w.toLowerCase(Locale.ROOT);
                if (code.contains(lw) || name.contains(lw)) {
                    hits.add(f.getFileName() + ": " + w);
                }
            }
            for (String x : extraForbidden) {
                String[] fx = x.split(":", 2); // "FileName:word"
                if (f.getFileName().toString().equals(fx[0] + ".java") && code.contains(fx[1].toLowerCase(Locale.ROOT))) {
                    hits.add(f.getFileName() + ": " + fx[1]);
                }
            }
        }
        if (!hits.isEmpty()) {
            fail("tenant-specific names in generated code: " + hits);
        }
    }

    private static String camel(String s) {
        StringBuilder b = new StringBuilder();
        boolean up = false;
        for (char c : s.toCharArray()) {
            if (c == '_') {
                up = true;
            } else {
                b.append(up ? Character.toUpperCase(c) : c);
                up = false;
            }
        }
        return b.toString();
    }
}
