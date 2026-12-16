package co.timefiber.corra.codegen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Generates a Corra product client from its OpenAPI 3.1 contract, in the style of the AWS SDK for
 * Java 2.x: a client interface with a builder, immutable request/response/model classes with
 * builders, enums that tolerate new values, paginators, and an exception per error code.
 *
 * <p>Usage: {@code Generator <contract.yaml> <outDir> <serviceKey> <ClassPrefix> <error-names.json>}. The
 * error-names table is the canonical per-code exception names and categories shared by the Corra SDKs.
 */
public final class Generator {
    private static final String GEN = "@Generated(\"co.timefiber.corra.codegen\")";
    private static final Pattern SENSITIVE = Pattern.compile("(?i).*(password|secret|access_token|refresh_token|private_key|sealed).*");

    private final JsonNode root;
    private final Path out;
    private final String key;
    private final String cls;
    private final String pkg;
    private final String serviceName;

    private final Map<String, ModelDef> models = new LinkedHashMap<>();
    private final Map<String, EnumDef> enums = new LinkedHashMap<>();
    private final Map<String, String> componentClass = new HashMap<>();
    private final Set<String> usedClasses = new HashSet<>();
    private final List<Op> ops = new ArrayList<>();
    /** Inline schemas already given a class (the same contract node always maps to one class). */
    private final java.util.IdentityHashMap<JsonNode, String> inlineClass = new java.util.IdentityHashMap<>();
    private boolean hasOrganisationHeader;
    private final JsonNode errorTable;
    /** Products with hand-written conveniences mixed into the client interface ({@code <Cls>ClientExtensions}). */
    private static final Set<String> WITH_EXTENSIONS = new HashSet<>(java.util.Arrays.asList("datawarehouse", "dbaas"));
    /** Category / core class stems a per-code name must not take (it gets the prefix "Code"), as make_error_names.py. */
    private static final Set<String> CORE_STEMS = new HashSet<>(java.util.Arrays.asList("Validation", "Authentication",
            "PaymentRequired", "AccessDenied", "ResourceNotFound", "Conflict", "Throttling", "ServiceUnavailable", "Client", "Corra",
            "CorraService", "OperationNotAvailable", "Waiter", "NotImplemented", "Timeout", "Connection", "Value", "Type", "Key",
            "Lookup", "Runtime"));
    private static final Set<String> CATEGORIES = new HashSet<>(java.util.Arrays.asList("Validation", "Authentication",
            "PaymentRequired", "AccessDenied", "ResourceNotFound", "Conflict", "Throttling", "ServiceUnavailable"));

    static final class Prop {
        String wire;
        String java;
        JType type;
        String doc;
        boolean required;
        String in = "body";
        boolean explode = true;
        String role; // idempotency | defaulted | sha256 | null
        Integer statusCode; // alternatives: the 2xx status this member answers
    }

    static final class ModelDef {
        String name;
        String doc;
        String kind = "MODEL"; // MODEL | REQUEST | RESPONSE
        List<Prop> props = new ArrayList<>();
        boolean done;
    }

    static final class EnumDef {
        String name;
        String doc;
        List<String> values;
    }

    static final class Op {
        String id;
        String method;
        String path;
        JsonNode node;
        boolean planned;
        boolean idempotentFlag;
        String summary;
        String description;
        List<String> notes = new ArrayList<>();
        ModelDef request;
        ModelDef response;
        String bodyKind = "NONE"; // NONE | FLAT | SINGLE | RAW
        String rawContentType;
        String respKind = "NONE"; // NONE | FLAT | SINGLE | TEXT | ALTERNATIVES
        String accept = "application/json";
        Pager pager;
        boolean hasRequired;
    }

    static final class Pager {
        String sequenceHelper; // the sequence style's helper call, or null
        String tokenParamJava;
        String tokenParamType;
        String nextTokenExpr;
        String itemsExpr;
        String itemType;
        boolean offset;
        String limitExpr;
    }

    private Generator(JsonNode root, Path out, String key, String cls, JsonNode errorTable) {
        this.root = root;
        this.errorTable = errorTable;
        this.out = out;
        this.key = key;
        this.cls = cls;
        this.pkg = "co.timefiber.corra.services." + key;
        String title = root.path("info").path("title").asText("Corra " + cls + " API");
        this.serviceName = title.endsWith(" API") ? title.substring(0, title.length() - 4) : title;
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 5) {
            System.err.println("usage: Generator <contract.yaml> <outDir> <serviceKey> <ClassPrefix> <error-names.json>");
            System.exit(2);
        }
        JsonNode root = new ObjectMapper(new YAMLFactory()).readTree(Paths.get(args[0]).toFile());
        JsonNode table = new ObjectMapper().readTree(Paths.get(args[4]).toFile()).path("services").path(args[2]);
        if (!table.isObject() || table.size() == 0) {
            throw new IllegalStateException(args[4] + " has no codes for service " + args[2]);
        }
        Path out = Paths.get(args[1]);
        deleteTree(out);
        Generator g = new Generator(root, out, args[2], args[3], table);
        g.run();
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (Stream<Path> s = Files.walk(p)) {
            List<Path> all = new ArrayList<>();
            s.forEach(all::add);
            all.sort(Comparator.reverseOrder());
            for (Path x : all) {
                Files.delete(x);
            }
        }
    }

    // ------------------------------------------------------------------ model building

    private void run() throws IOException {
        for (String r : new String[] {cls + "Client", cls + "ClientBuilder", cls + "Exception", cls + "Waiter"}) {
            usedClasses.add(r);
        }
        JsonNode paths = root.path("paths");
        List<String[]> opIds = new ArrayList<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = paths.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> pe = it.next();
            for (String m : new String[] {"get", "post", "put", "patch", "delete"}) {
                JsonNode o = pe.getValue().get(m);
                if (o != null && o.has("operationId")) {
                    String id = Names.className(o.get("operationId").asText());
                    usedClasses.add(id + "Request");
                    usedClasses.add(id + "Response");
                    usedClasses.add(id + "Iterable");
                    opIds.add(new String[] {pe.getKey(), m});
                }
            }
        }
        for (String[] pm : opIds) {
            JsonNode pathItem = paths.get(pm[0]);
            ops.add(buildOp(pm[0], pm[1].toUpperCase(Locale.ROOT), pathItem, pathItem.get(pm[1])));
        }
        fixCollisions();
        Map<String, ErrorDef> codes = errorCodes();
        writeEnums();
        writeModels();
        writeExceptions(codes);
        writeClient();
        writeBuilder();
        writePaginators();
        boolean waiters = writeWaiters();
        writePackageInfos(waiters);
        System.out.println("corra codegen " + key + ": " + ops.size() + " operations, " + models.size() + " model classes, "
                + enums.size() + " enums, " + codes.size() + " error codes -> " + out);
    }

    private JsonNode deref(JsonNode n) {
        int guard = 0;
        while (n != null && n.has("$ref") && guard++ < 20) {
            n = refTarget(n.get("$ref").asText());
        }
        return n == null ? MissingNode.getInstance() : n;
    }

    private JsonNode refTarget(String ref) {
        if (!ref.startsWith("#/")) {
            throw new IllegalStateException("external $ref not supported: " + ref);
        }
        JsonNode n = root;
        for (String part : ref.substring(2).split("/")) {
            n = n.path(part.replace("~1", "/").replace("~0", "~"));
        }
        if (n.isMissingNode()) {
            throw new IllegalStateException("unresolved $ref " + ref);
        }
        return n;
    }

    private static String refName(String ref) {
        return ref.substring(ref.lastIndexOf('/') + 1);
    }

    private String uniqueClass(String base) {
        String n = base;
        if (Names.RESERVED_CLASSES.contains(n)) {
            n = n + "Model";
        }
        String candidate = n;
        int i = 2;
        while (usedClasses.contains(candidate)) {
            candidate = n + (i == 2 ? "Model" : "Model" + i);
            i++;
        }
        usedClasses.add(candidate);
        return candidate;
    }

    private static List<JsonNode> nonNull(JsonNode arr) {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode b : arr) {
            boolean isNull = "null".equals(b.path("type").asText(null)) || (b.has("const") && b.get("const").isNull());
            if (!isNull) {
                out.add(b);
            }
        }
        return out;
    }

    /** The schema's single non-null type, "multi", or null. */
    private static String type(JsonNode s) {
        JsonNode t = s.get("type");
        if (t == null) {
            return null;
        }
        if (t.isTextual()) {
            return t.asText();
        }
        List<String> l = new ArrayList<>();
        for (JsonNode x : t) {
            if (!"null".equals(x.asText())) {
                l.add(x.asText());
            }
        }
        if (l.size() == 1) {
            return l.get(0);
        }
        return l.isEmpty() ? null : "multi";
    }

    private boolean stringLike(JsonNode s) {
        JsonNode d = deref(s);
        if (d.has("anyOf") || d.has("oneOf")) {
            for (JsonNode b : nonNull(d.has("anyOf") ? d.get("anyOf") : d.get("oneOf"))) {
                if (!stringLike(b)) {
                    return false;
                }
            }
            return true;
        }
        if (d.has("const")) {
            return d.get("const").isTextual();
        }
        return "string".equals(type(d)) && !d.has("format");
    }

    private boolean isObjectLike(JsonNode s) {
        JsonNode d = deref(s);
        if (d.has("allOf")) {
            return true;
        }
        String t = type(d);
        return (t == null || "object".equals(t)) && d.has("properties") && d.get("properties").size() > 0;
    }

    JType typeOf(JsonNode s, String ctx, String prop, boolean allowEnumClass) {
        if (s == null || s.isMissingNode() || s.isNull() || s.isBoolean()) {
            return JType.json();
        }
        if (s.has("$ref")) {
            return refType(s.get("$ref").asText(), allowEnumClass);
        }
        for (String k : new String[] {"anyOf", "oneOf"}) {
            if (s.has(k)) {
                List<JsonNode> nn = nonNull(s.get(k));
                if (nn.size() == 1) {
                    return typeOf(nn.get(0), ctx, prop, allowEnumClass);
                }
                if (nn.isEmpty()) {
                    return JType.json();
                }
                boolean allStrings = true;
                for (JsonNode b : nn) {
                    allStrings &= stringLike(b);
                }
                return allStrings ? JType.scalar("String") : JType.json();
            }
        }
        if (s.has("allOf")) {
            JsonNode all = s.get("allOf");
            if (all.size() == 1 && !s.has("properties")) {
                return typeOf(all.get(0), ctx, prop, allowEnumClass);
            }
            return JType.model(inlineModel(ctx, s));
        }
        String t = type(s);
        if ("multi".equals(t)) {
            return JType.json();
        }
        if (s.has("const")) {
            JsonNode c = s.get("const");
            if (c.isTextual()) {
                return JType.scalar("String");
            }
            if (c.isIntegralNumber()) {
                return JType.scalar("Long");
            }
            if (c.isNumber()) {
                return JType.scalar("Double");
            }
            if (c.isBoolean()) {
                return JType.scalar("Boolean");
            }
            return JType.json();
        }
        if (s.has("enum") && (t == null || "string".equals(t))) {
            boolean texts = true;
            for (JsonNode v : s.get("enum")) {
                texts &= v.isTextual();
            }
            if (texts) {
                if (!allowEnumClass) {
                    return JType.scalar("String");
                }
                return JType.enumType(inlineEnum(ctx, s));
            }
        }
        if (t == null) {
            if (s.has("properties") && s.get("properties").size() > 0) {
                return JType.model(inlineModel(ctx, s));
            }
            if (s.has("items")) {
                t = "array";
            } else {
                return mapOrJson(s, ctx);
            }
        }
        switch (t) {
            case "string": {
                String f = s.path("format").asText("");
                if (f.equals("date-time")) {
                    return JType.scalar("Instant");
                }
                if (f.equals("date")) {
                    return JType.scalar("LocalDate");
                }
                return JType.scalar("String");
            }
            case "integer":
                return JType.scalar(intType(s, prop));
            case "number":
                return JType.scalar("Double");
            case "boolean":
                return JType.scalar("Boolean");
            case "array":
                return JType.list(typeOf(s.has("items") ? s.get("items") : null, ctx + "Item", prop, false));
            case "object":
                if (s.has("properties") && s.get("properties").size() > 0) {
                    return JType.model(inlineModel(ctx, s));
                }
                return mapOrJson(s, ctx);
            default:
                return JType.json();
        }
    }

    private JType mapOrJson(JsonNode s, String ctx) {
        JsonNode ap = s.get("additionalProperties");
        if (ap != null && ap.isObject() && ap.size() > 0) {
            return JType.map(typeOf(ap, ctx + "Value", null, false));
        }
        return JType.json();
    }

    private static String intType(JsonNode s, String prop) {
        String f = s.path("format").asText("");
        if (f.equals("int64")) {
            return "Long";
        }
        if (f.equals("int32")) {
            return "Integer";
        }
        if (s.has("maximum") && s.get("maximum").asDouble() > Integer.MAX_VALUE) {
            return "Long";
        }
        String p = prop == null ? "" : prop.toLowerCase(Locale.ROOT);
        if (p.matches(".*(bytes|_ms$|millis|^size|_size|rows|_seq|^seq|epoch|offset).*")) {
            return "Long";
        }
        return "Integer";
    }

    private JType refType(String ref, boolean allowEnumClass) {
        String name = refName(ref);
        JsonNode target = refTarget(ref);
        if (!ref.startsWith("#/components/schemas/")) {
            return typeOf(target, Names.className(name), null, allowEnumClass);
        }
        if (isObjectLike(target)) {
            return JType.model(componentModel(name, target));
        }
        String t = type(target);
        if (target.has("enum") && (t == null || "string".equals(t))) {
            if (!allowEnumClass) {
                return JType.scalar("String");
            }
            return JType.enumType(componentEnum(name, target));
        }
        return typeOf(target, Names.className(name), null, allowEnumClass);
    }

    private String componentModel(String name, JsonNode schema) {
        String c = componentClass.get("schema:" + name);
        if (c != null) {
            return c;
        }
        c = uniqueClass(Names.className(name));
        componentClass.put("schema:" + name, c);
        ModelDef m = new ModelDef();
        m.name = c;
        m.doc = schema.path("description").asText(schema.path("title").asText(null));
        models.put(c, m);
        fillProps(m, schema);
        return c;
    }

    private String componentEnum(String name, JsonNode schema) {
        String c = componentClass.get("enum:" + name);
        if (c != null) {
            return c;
        }
        c = uniqueClass(Names.className(name));
        componentClass.put("enum:" + name, c);
        addEnum(c, schema);
        return c;
    }

    private String inlineEnum(String ctx, JsonNode schema) {
        String known = inlineClass.get(schema);
        if (known != null) {
            return known;
        }
        String c = uniqueClass(ctx);
        inlineClass.put(schema, c);
        addEnum(c, schema);
        return c;
    }

    private void addEnum(String c, JsonNode schema) {
        EnumDef e = new EnumDef();
        e.name = c;
        e.doc = schema.path("description").asText(null);
        e.values = new ArrayList<>();
        for (JsonNode v : schema.get("enum")) {
            e.values.add(v.asText());
        }
        enums.put(c, e);
    }

    private String inlineModel(String ctx, JsonNode schema) {
        String known = inlineClass.get(schema);
        if (known != null) {
            return known;
        }
        String c = uniqueClass(ctx);
        inlineClass.put(schema, c);
        ModelDef m = new ModelDef();
        m.name = c;
        m.doc = schema.path("description").asText(null);
        models.put(c, m);
        fillProps(m, schema);
        return c;
    }

    /** Properties of an object schema, following allOf and $ref. */
    private void collect(JsonNode schema, Map<String, JsonNode> props, Set<String> required) {
        JsonNode s = deref(schema);
        if (s.has("anyOf") || s.has("oneOf")) {
            List<JsonNode> nn = nonNull(s.has("anyOf") ? s.get("anyOf") : s.get("oneOf"));
            if (nn.size() == 1) {
                collect(nn.get(0), props, required);
            }
            return;
        }
        if (s.has("allOf")) {
            for (JsonNode part : s.get("allOf")) {
                collect(part, props, required);
            }
        }
        JsonNode p = s.get("properties");
        if (p != null) {
            for (Iterator<Map.Entry<String, JsonNode>> it = p.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                props.put(e.getKey(), e.getValue());
            }
        }
        if (s.has("required")) {
            for (JsonNode r : s.get("required")) {
                required.add(r.asText());
            }
        }
    }

    private void fillProps(ModelDef m, JsonNode schema) {
        Map<String, JsonNode> props = new LinkedHashMap<>();
        Set<String> required = new HashSet<>();
        collect(schema, props, required);
        Set<String> taken = new HashSet<>();
        for (Prop p : m.props) {
            taken.add(p.java);
        }
        for (Map.Entry<String, JsonNode> e : props.entrySet()) {
            Prop p = new Prop();
            p.wire = e.getKey();
            p.java = uniqueMember(Names.camel(e.getKey()), taken);
            p.type = typeOf(e.getValue(), m.name + Names.pascal(e.getKey()), e.getKey(), true);
            p.doc = describe(e.getValue());
            p.required = required.contains(e.getKey());
            m.props.add(p);
        }
        m.done = true;
    }

    private String describe(JsonNode s) {
        JsonNode d = deref(s);
        String doc = s.path("description").asText(d.path("description").asText(null));
        if (doc == null && (d.has("anyOf") || d.has("oneOf"))) {
            for (JsonNode b : nonNull(d.has("anyOf") ? d.get("anyOf") : d.get("oneOf"))) {
                String bd = deref(b).path("description").asText(null);
                if (bd != null) {
                    return bd;
                }
            }
        }
        return doc;
    }

    private static String uniqueMember(String base, Set<String> taken) {
        String n = base;
        int i = 2;
        while (taken.contains(n) || taken.contains(n + "AsString")) {
            n = base + i++;
        }
        taken.add(n);
        return n;
    }

    // ------------------------------------------------------------------ operations

    private Op buildOp(String path, String method, JsonNode pathItem, JsonNode o) {
        Op op = new Op();
        op.id = Names.className(o.get("operationId").asText());
        op.method = method;
        op.path = path;
        op.node = o;
        // A missing x-corra-availability means available (older contracts had none).
        op.planned = "planned".equals(o.path("x-corra-availability").asText(""));
        op.idempotentFlag = o.path("x-corra-idempotent").asBoolean(false);
        op.summary = o.path("summary").asText(null);
        op.description = o.path("description").asText(null);
        JsonNode gaps = o.get("x-corra-convention-gap");
        if (gaps != null) {
            for (JsonNode g : gaps) {
                op.notes.add(g.isTextual() ? g.asText() : g.path("detail").asText(""));
            }
        }

        ModelDef req = new ModelDef();
        req.name = op.id + "Request";
        req.kind = "REQUEST";
        req.doc = "The request of {@link " + pkg + "." + cls + "Client#" + Names.lowerFirst(op.id) + "}.";
        models.put(req.name, req);
        op.request = req;
        Set<String> taken = new HashSet<>();

        Map<String, JsonNode> params = new LinkedHashMap<>();
        for (JsonNode src : new JsonNode[] {pathItem.get("parameters"), o.get("parameters")}) {
            if (src == null) {
                continue;
            }
            for (JsonNode p : src) {
                JsonNode d = deref(p);
                params.put(d.path("in").asText() + ":" + d.path("name").asText(), d);
            }
        }
        for (JsonNode d : params.values()) {
            Prop p = new Prop();
            p.wire = d.path("name").asText();
            p.in = d.path("in").asText();
            p.java = uniqueMember(Names.camel(p.wire), taken);
            p.required = d.path("required").asBoolean(false) || "path".equals(p.in);
            p.doc = d.path("description").asText(deref(d.path("schema")).path("description").asText(null));
            p.type = typeOf(d.get("schema"), req.name + Names.pascal(p.wire), p.wire, true);
            String style = d.path("style").asText("form");
            p.explode = d.has("explode") ? d.get("explode").asBoolean() : "form".equals(style);
            String lw = p.wire.toLowerCase(Locale.ROOT);
            if ("header".equals(p.in) && lw.equals("idempotency-key")) {
                p.role = "idempotency";
                p.required = false;
                p.doc = (p.doc == null ? "" : p.doc + "\n\n") + "Optional: the SDK sends a random UUID per call and reuses it on every retry.";
            } else if ("header".equals(p.in) && lw.equals("corra-organisation")) {
                p.role = "defaulted";
                p.required = false;
                hasOrganisationHeader = true;
                p.doc = (p.doc == null ? "" : p.doc + "\n\n") + "Optional when the client was built with organisationId(...) (or CORRA_ORGANISATION_ID).";
            } else if ("header".equals(p.in) && lw.equals("x-corra-content-sha256")) {
                p.role = "sha256";
                p.required = false;
                p.doc = (p.doc == null ? "" : p.doc + "\n\n") + "Optional: the SDK computes it from the body when not set.";
            }
            req.props.add(p);
        }

        JsonNode rb = deref(o.get("requestBody"));
        if (!rb.isMissingNode()) {
            JsonNode content = rb.path("content");
            if (content.has("application/json")) {
                JsonNode schema = content.get("application/json").get("schema");
                if (isObjectLike(unwrapNullable(schema))) {
                    op.bodyKind = "FLAT";
                    ModelDef tmp = new ModelDef();
                    tmp.name = req.name;
                    fillPropsInto(tmp, unwrapNullable(schema), taken, ctxOf(schema, req.name));
                    for (Prop p : tmp.props) {
                        p.in = "body";
                        req.props.add(p);
                    }
                } else {
                    op.bodyKind = "SINGLE";
                    Prop p = new Prop();
                    p.wire = "body";
                    p.java = uniqueMember("body", taken);
                    p.in = "body-single";
                    p.type = typeOf(schema, req.name + "Body", null, true);
                    p.doc = "The request body.";
                    p.required = rb.path("required").asBoolean(false);
                    req.props.add(p);
                }
            } else if (content.size() > 0) {
                op.bodyKind = "RAW";
                op.rawContentType = content.fieldNames().next();
            }
        }
        for (Prop p : req.props) {
            if (p.required) {
                op.hasRequired = true;
            }
        }
        req.done = true;

        ModelDef res = new ModelDef();
        res.name = op.id + "Response";
        res.kind = "RESPONSE";
        res.doc = "The response of {@link " + pkg + "." + cls + "Client#" + Names.lowerFirst(op.id) + "}.";
        models.put(res.name, res);
        op.response = res;
        buildResponse(op, res);
        res.done = true;
        op.pager = pager(op);
        return op;
    }

    private JsonNode unwrapNullable(JsonNode schema) {
        JsonNode d = deref(schema);
        for (String k : new String[] {"anyOf", "oneOf"}) {
            if (d.has(k)) {
                List<JsonNode> nn = nonNull(d.get(k));
                if (nn.size() == 1) {
                    return deref(nn.get(0));
                }
            }
        }
        return d;
    }

    private void fillPropsInto(ModelDef m, JsonNode schema, Set<String> taken) {
        fillPropsInto(m, schema, taken, m.name);
    }

    private String ctxOf(JsonNode schema, String fallback) {
        JsonNode d = schema;
        for (String k : new String[] {"anyOf", "oneOf"}) {
            if (d != null && d.has(k)) {
                List<JsonNode> nn = nonNull(d.get(k));
                if (nn.size() == 1) {
                    d = nn.get(0);
                }
            }
        }
        if (d != null && d.has("$ref")) {
            return Names.className(refName(d.get("$ref").asText()));
        }
        return fallback;
    }

    private void fillPropsInto(ModelDef m, JsonNode schema, Set<String> taken, String ctx) {
        Map<String, JsonNode> props = new LinkedHashMap<>();
        Set<String> required = new HashSet<>();
        collect(schema, props, required);
        for (Map.Entry<String, JsonNode> e : props.entrySet()) {
            Prop p = new Prop();
            p.wire = e.getKey();
            String base = Names.camel(e.getKey());
            p.java = uniqueMember(taken.contains(base) ? "body" + Names.upperFirst(base) : base, taken);
            p.type = typeOf(e.getValue(), ctx + Names.pascal(e.getKey()), e.getKey(), true);
            p.doc = describe(e.getValue());
            p.required = required.contains(e.getKey());
            m.props.add(p);
        }
    }

    private void buildResponse(Op op, ModelDef res) {
        JsonNode responses = op.node.path("responses");
        List<String> codes = new ArrayList<>();
        for (Iterator<String> it = responses.fieldNames(); it.hasNext(); ) {
            String c = it.next();
            if (c.startsWith("2")) {
                codes.add(c);
            }
        }
        codes.sort(Comparator.naturalOrder());
        LinkedHashMap<String, JsonNode> jsonSchemas = new LinkedHashMap<>();
        String textType = null;
        for (String c : codes) {
            JsonNode r = deref(responses.get(c));
            JsonNode content = r.path("content");
            if (content.has("application/json")) {
                jsonSchemas.put(c, content.get("application/json").path("schema"));
            } else if (content.size() > 0) {
                textType = content.fieldNames().next();
            }
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (JsonNode s : jsonSchemas.values()) {
            distinct.add(s.toString());
        }
        Set<String> taken = new HashSet<>();
        if (jsonSchemas.isEmpty() && textType != null) {
            op.respKind = "TEXT";
            op.accept = textType;
            Prop p = new Prop();
            p.wire = "body";
            p.java = "body";
            p.in = "body-single";
            p.type = JType.scalar("String");
            p.doc = "The answer, as text (" + textType + ").";
            res.props.add(p);
            return;
        }
        if (jsonSchemas.isEmpty()) {
            op.respKind = "NONE";
            return;
        }
        if (distinct.size() > 1) {
            op.respKind = "ALTERNATIVES";
            for (Map.Entry<String, JsonNode> e : jsonSchemas.entrySet()) {
                JsonNode s = e.getValue();
                String nm = s.has("$ref") ? refName(s.get("$ref").asText()) : "status" + e.getKey();
                Prop p = new Prop();
                p.wire = nm;
                p.java = uniqueMember(Names.camel(nm), taken);
                p.in = "alternative";
                p.statusCode = Integer.valueOf(e.getKey());
                p.type = typeOf(s, res.name + Names.pascal(nm), null, true);
                p.doc = "Set when Corra answered " + e.getKey() + ": " + deref(responses.get(e.getKey())).path("description").asText("") ;
                res.props.add(p);
            }
            return;
        }
        JsonNode schema = jsonSchemas.values().iterator().next();
        if (isObjectLike(unwrapNullable(schema))) {
            op.respKind = "FLAT";
            fillPropsInto(res, unwrapNullable(schema), taken, ctxOf(schema, res.name));
            JsonNode d = unwrapNullable(schema);
            if (res.doc != null && d.has("description")) {
                res.doc = res.doc + "\n\n" + Names.doc(d.get("description").asText());
            }
            return;
        }
        op.respKind = "SINGLE";
        Prop p = new Prop();
        JType t = typeOf(schema, res.name + "Body", null, true);
        p.wire = t.kind == JType.Kind.LIST ? "items" : "body";
        p.java = p.wire;
        p.in = "body-single";
        p.type = t;
        p.doc = t.kind == JType.Kind.LIST ? "The items Corra answered." : "The answer.";
        res.props.add(p);
    }

    /** A response member reached by a JSON pointer ("/page/next_cursor"), as a null-safe accessor chain on {@code r}. */
    private String pointerExpr(ModelDef res, String pointer, Op op) {
        String[] parts = pointer.replaceFirst("^/", "").split("/");
        ModelDef m = res;
        String expr = "r";
        StringBuilder guard = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            Prop hit = null;
            for (Prop p : m.props) {
                if (p.wire.equals(parts[i])) {
                    hit = p;
                }
            }
            if (hit == null) {
                throw new IllegalStateException(op.id + ": x-corra-pagination pointer " + pointer + " names no response member");
            }
            String acc = expr + "." + hit.java + (hit.type.isEnum() ? "AsString" : "") + "()";
            if (i < parts.length - 1) {
                if (hit.type.kind != JType.Kind.MODEL) {
                    throw new IllegalStateException(op.id + ": " + pointer + " passes through a non-object");
                }
                guard.append(acc).append(" == null ? null : ");
                m = models.get(hit.type.name);
            }
            expr = acc;
        }
        return guard + expr;
    }

    /** The paginator described by the operation's {@code x-corra-pagination}; null when it says "none". */
    private Pager contractPager(Op op, JsonNode x) {
        String style = x.path("style").asText("");
        if (style.equals("none")) {
            return null;
        }
        Map<String, Prop> q = new HashMap<>();
        for (Prop p : op.request.props) {
            if ("query".equals(p.in)) {
                q.put(p.wire, p);
            }
        }
        String inTok;
        String itemsPtr;
        String outPtr;
        if (x.has("input_token")) { // Corra Intelligence: input_token / output_token / items / limit_key
            inTok = x.get("input_token").asText();
            outPtr = "/" + x.path("output_token").asText();
            itemsPtr = "/" + x.path("items").asText("items");
        } else { // Corra DBaaS: request.page_token / response.items / response.next_page_token
            inTok = x.path("request").path("page_token").asText();
            itemsPtr = x.path("response").path("items").asText("/items");
            outPtr = x.path("response").path("next_page_token").asText();
        }
        Prop tok = q.get(inTok);
        if (tok == null) {
            throw new IllegalStateException(op.id + ": x-corra-pagination names request parameter " + inTok + ", which it does not have");
        }
        Pager pg = new Pager();
        pg.tokenParamJava = tok.java;
        pg.tokenParamType = tok.type.decl();
        String itemsExpr = pointerExpr(op.response, itemsPtr, op);
        Prop itemsProp = null;
        for (Prop p : op.response.props) {
            if (("/" + p.wire).equals(itemsPtr)) {
                itemsProp = p;
            }
        }
        if (itemsProp == null || itemsProp.type.kind != JType.Kind.LIST) {
            throw new IllegalStateException(op.id + ": x-corra-pagination items " + itemsPtr + " is not a list");
        }
        pg.itemsExpr = itemsExpr;
        pg.itemType = itemsProp.type.elem.decl();
        if (style.equals("sequence")) {
            // The next page starts after the last item's seq; a page shorter than the page size is the last.
            ModelDef item = models.get(itemsProp.type.elem.name);
            Prop seq = null;
            for (Prop p : item == null ? new ArrayList<Prop>() : item.props) {
                if (p.wire.equals("seq")) {
                    seq = p;
                }
            }
            if (seq == null) {
                throw new IllegalStateException(op.id + ": sequence pagination needs items with a seq");
            }
            String limitParam = x.path("request").path("page_size").asText("limit");
            Prop lim = q.get(limitParam);
            long def = x.path("page_size").path("default").asLong(-1);
            String limitExpr = lim == null ? def + "L" : "q." + lim.java + "() != null ? q." + lim.java + "().longValue() : " + def + "L";
            pg.nextTokenExpr = "nextSeq(" + itemsExpr + ", " + limitExpr + ")";
            pg.sequenceHelper = "    private static String nextSeq(List<" + pg.itemType + "> items, long pageSize) {\n"
                    + "        if (items == null || items.isEmpty() || (pageSize > 0 && items.size() < pageSize)) {\n            return null;\n        }\n"
                    + "        Object seq = items.get(items.size() - 1)." + seq.java + "();\n"
                    + "        return seq == null ? null : String.valueOf(seq);\n    }\n";
            return pg;
        }
        pg.nextTokenExpr = pointerExpr(op.response, outPtr, op);
        return pg;
    }

    private Pager pager(Op op) {
        JsonNode x = op.node.get("x-corra-pagination");
        if (x != null && x.isObject()) {
            return contractPager(op, x);
        }
        if (!op.method.equals("GET")) {
            return null;
        }
        Map<String, Prop> q = new HashMap<>();
        for (Prop p : op.request.props) {
            if ("query".equals(p.in)) {
                q.put(p.wire, p);
            }
        }
        Map<String, Prop> r = new HashMap<>();
        for (Prop p : op.response.props) {
            r.put(p.wire, p);
        }
        Prop items = r.get("items") != null && r.get("items").type.kind == JType.Kind.LIST ? r.get("items")
                : r.get("data") != null && r.get("data").type.kind == JType.Kind.LIST ? r.get("data") : null;
        if (items == null) {
            return null;
        }
        Pager pg = new Pager();
        pg.itemsExpr = "r." + items.java + "()";
        pg.itemType = items.type.elem.decl();
        if (q.containsKey("next_token") && r.containsKey("next_token")) {
            pg.tokenParamJava = q.get("next_token").java;
            pg.tokenParamType = q.get("next_token").type.decl();
            pg.nextTokenExpr = "r." + r.get("next_token").java + "()";
            return pg;
        }
        if (q.containsKey("cursor")) {
            pg.tokenParamJava = q.get("cursor").java;
            pg.tokenParamType = q.get("cursor").type.decl();
            if (r.containsKey("next_cursor")) {
                pg.nextTokenExpr = "r." + r.get("next_cursor").java + "()";
                return pg;
            }
            for (String holder : new String[] {"page", "meta"}) {
                Prop h = r.get(holder);
                if (h != null && h.type.kind == JType.Kind.MODEL) {
                    ModelDef hm = models.get(h.type.name);
                    for (Prop hp : hm.props) {
                        if (hp.wire.equals("next_cursor")) {
                            pg.nextTokenExpr = "r." + h.java + "() == null ? null : r." + h.java + "()." + hp.java + "()";
                            return pg;
                        }
                    }
                }
            }
            return null;
        }
        if (q.containsKey("offset") && q.containsKey("limit") && "items".equals(items.wire)) {
            Prop off = q.get("offset");
            Prop lim = q.get("limit");
            pg.offset = true;
            pg.tokenParamJava = off.java;
            pg.tokenParamType = off.type.decl();
            JsonNode limSchema = null;
            for (JsonNode src : new JsonNode[] {op.node.get("parameters")}) {
                if (src != null) {
                    for (JsonNode p : src) {
                        JsonNode d = deref(p);
                        if ("limit".equals(d.path("name").asText())) {
                            limSchema = deref(d.path("schema"));
                        }
                    }
                }
            }
            String def = defaultOf(limSchema);
            pg.limitExpr = "q." + lim.java + "() != null ? q." + lim.java + "().longValue() : " + (def == null ? "-1L" : def + "L");
            pg.nextTokenExpr = "nextOffset(q." + off.java + "(), " + pg.itemsExpr + ", " + pg.limitExpr + ")";
            return pg;
        }
        return null;
    }

    private String defaultOf(JsonNode s) {
        if (s == null) {
            return null;
        }
        if (s.has("default") && s.get("default").isIntegralNumber()) {
            return s.get("default").asText();
        }
        for (String k : new String[] {"anyOf", "oneOf"}) {
            if (s.has(k)) {
                for (JsonNode b : nonNull(s.get(k))) {
                    String d = defaultOf(deref(b));
                    if (d != null) {
                        return d;
                    }
                }
            }
        }
        return null;
    }

    /** A property named like another's has...() accessor is renamed. */
    private void fixCollisions() {
        for (ModelDef m : models.values()) {
            Set<String> hasNames = new HashSet<>();
            for (Prop p : m.props) {
                if (p.type.kind == JType.Kind.LIST || p.type.kind == JType.Kind.MAP) {
                    hasNames.add("has" + Names.upperFirst(p.java));
                }
            }
            for (Prop p : m.props) {
                if (hasNames.contains(p.java)) {
                    p.java = p.java + "Value";
                }
            }
        }
    }

    // ------------------------------------------------------------------ errors

    /** A code's exception: its class name, category (or null) and HTTP status (or null). */
    static final class ErrorDef {
        String name;
        String category;
        Integer status;
    }

    /** The class stem of a code, by the rule every Corra SDK uses (make_error_names.py). */
    static String exceptionName(String code) {
        StringBuilder stem = new StringBuilder();
        for (String w : code.split("[^0-9A-Za-z]+")) {
            if (!w.isEmpty()) {
                stem.append(w.substring(0, 1).toUpperCase(Locale.ROOT)).append(w.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        String st = stem.toString();
        if (!st.isEmpty() && Character.isDigit(st.charAt(0))) {
            st = "E" + st;
        }
        String pyStem = st.endsWith("Error") ? st.substring(0, st.length() - 5) : st;
        String pre = CORE_STEMS.contains(pyStem) || CORE_STEMS.contains(st) ? "Code" : "";
        return pre + st + "Exception";
    }

    /**
     * Error codes -> exceptions, from the canonical table. Every name is checked against the naming rule, and
     * every code of the contract's {@code ProblemCode} enum must be in the table.
     */
    private Map<String, ErrorDef> errorCodes() {
        Map<String, ErrorDef> out = new java.util.TreeMap<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = errorTable.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            ErrorDef d = new ErrorDef();
            d.name = e.getValue().path("java").asText();
            JsonNode c = e.getValue().get("category");
            d.category = c == null || c.isNull() ? null : c.asText();
            JsonNode st = e.getValue().get("status");
            d.status = st == null || st.isNull() ? null : st.asInt();
            if (!d.name.equals(exceptionName(e.getKey()))) {
                throw new IllegalStateException("error-names.json: " + e.getKey() + " -> " + d.name + ", the rule gives " + exceptionName(e.getKey()));
            }
            if (d.category != null && !CATEGORIES.contains(d.category)) {
                throw new IllegalStateException("error-names.json: unknown category " + d.category + " for " + e.getKey());
            }
            if (usedClasses.contains(d.name) || Names.RESERVED_CLASSES.contains(d.name)) {
                throw new IllegalStateException("exception " + d.name + " (" + e.getKey() + ") collides with a generated class");
            }
            usedClasses.add(d.name);
            out.put(e.getKey(), d);
        }
        JsonNode pc = root.path("components").path("schemas").path("ProblemCode").path("enum");
        for (JsonNode v : pc) {
            if (!out.containsKey(v.asText())) {
                throw new IllegalStateException("ProblemCode " + v.asText() + " is not in error-names.json: regenerate the table");
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ writing

    private void write(String subpkg, String name, String body) throws IOException {
        String p = subpkg == null ? pkg : pkg + "." + subpkg;
        Path dir = out.resolve(p.replace('.', '/'));
        Files.createDirectories(dir);
        Files.write(dir.resolve(name + ".java"), body.getBytes(StandardCharsets.UTF_8));
    }

    private String header(String subpkg, String... imports) {
        StringBuilder b = new StringBuilder();
        b.append("// Generated by the Corra SDK code generator from the ").append(serviceName)
                .append(" OpenAPI contract. Do not edit.\n");
        b.append("package ").append(subpkg == null ? pkg : pkg + "." + subpkg).append(";\n\n");
        TreeSet<String> imp = new TreeSet<>();
        for (String i : imports) {
            imp.add(i);
        }
        for (String i : imp) {
            b.append("import ").append(i).append(";\n");
        }
        b.append('\n');
        return b.toString();
    }

    private void writeEnums() throws IOException {
        for (EnumDef e : enums.values()) {
            StringBuilder b = new StringBuilder(header("model", "javax.annotation.processing.Generated", "java.util.Collections",
                    "java.util.EnumSet", "java.util.Set"));
            b.append(Names.javadoc("", Names.doc(e.doc),
                    "Values this SDK version knows; a value Corra adds later reads as {@link #UNKNOWN_TO_SDK_VERSION} "
                            + "(the accessor ending {@code AsString} returns it as sent)."));
            b.append(GEN).append("\npublic enum ").append(e.name).append(" {\n");
            Set<String> seen = new HashSet<>();
            for (String v : e.values) {
                String c = Names.constant(v);
                String cc = c;
                int i = 2;
                while (seen.contains(cc) || cc.equals("UNKNOWN_TO_SDK_VERSION")) {
                    cc = c + "_" + i++;
                }
                seen.add(cc);
                b.append("    /** {@code ").append(Names.doc(v)).append("}. */\n");
                b.append("    ").append(cc).append("(\"").append(Names.lit(v)).append("\"),\n\n");
            }
            b.append("    /** A value this SDK version does not know. */\n    UNKNOWN_TO_SDK_VERSION(null);\n\n");
            b.append("    private final String value;\n\n");
            b.append("    ").append(e.name).append("(String value) {\n        this.value = value;\n    }\n\n");
            b.append("    /** @return the value as Corra sends it */\n    @Override\n    public String toString() {\n        return String.valueOf(value);\n    }\n\n");
            b.append("    /**\n     * @param value a value as Corra sends it\n     * @return the constant, {@link #UNKNOWN_TO_SDK_VERSION} for a value this SDK does not know, null for null\n     */\n");
            b.append("    public static ").append(e.name).append(" fromValue(String value) {\n");
            b.append("        if (value == null) {\n            return null;\n        }\n");
            b.append("        for (").append(e.name).append(" v : values()) {\n");
            b.append("            if (v.value != null && v.value.equals(value)) {\n                return v;\n            }\n        }\n");
            b.append("        return UNKNOWN_TO_SDK_VERSION;\n    }\n\n");
            b.append("    /** @return the values this SDK version knows */\n");
            b.append("    public static Set<").append(e.name).append("> knownValues() {\n");
            b.append("        Set<").append(e.name).append("> s = EnumSet.allOf(").append(e.name).append(".class);\n");
            b.append("        s.remove(UNKNOWN_TO_SDK_VERSION);\n        return Collections.unmodifiableSet(s);\n    }\n}\n");
            write("model", e.name, b.toString());
        }
    }

    private void writeModels() throws IOException {
        for (ModelDef m : models.values()) {
            writeModel(m);
        }
    }

    private static boolean isBodyProp(Prop p) {
        return "body".equals(p.in);
    }

    private void writeModel(ModelDef m) throws IOException {
        boolean req = m.kind.equals("REQUEST");
        boolean res = m.kind.equals("RESPONSE");
        List<String> imports = new ArrayList<>();
        imports.add("javax.annotation.processing.Generated");
        imports.add("java.util.Objects");
        imports.add("java.util.function.Consumer");
        imports.add("com.fasterxml.jackson.annotation.JsonInclude");
        imports.add("com.fasterxml.jackson.annotation.JsonProperty");
        if (!req) {
            imports.add("com.fasterxml.jackson.databind.annotation.JsonDeserialize");
            imports.add("com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder");
            imports.add("com.fasterxml.jackson.annotation.JsonIgnoreProperties");
        }
        if (req) {
            imports.add("co.timefiber.corra.core.CorraRequest");
        }
        if (res) {
            imports.add("co.timefiber.corra.core.CorraResponse");
            imports.add("co.timefiber.corra.core.ResponseMetadata");
        }
        String all = m.props.stream().map(p -> p.type.decl()).reduce("", (a, b) -> a + " " + b);
        boolean anyList = m.props.stream().anyMatch(p -> p.type.kind == JType.Kind.LIST);
        boolean anyMap = m.props.stream().anyMatch(p -> p.type.kind == JType.Kind.MAP);
        if (all.contains("List<") || anyList) {
            imports.add("java.util.List");
            imports.add("java.util.ArrayList");
            imports.add("java.util.Arrays");
            imports.add("java.util.Collection");
            imports.add("java.util.Collections");
        }
        if (all.contains("Map<") || anyMap) {
            imports.add("java.util.Map");
            imports.add("java.util.LinkedHashMap");
            imports.add("java.util.Collections");
        }
        if (all.contains("Instant")) {
            imports.add("java.time.Instant");
        }
        if (all.contains("LocalDate")) {
            imports.add("java.time.LocalDate");
        }
        if (all.contains("JsonNode")) {
            imports.add("com.fasterxml.jackson.databind.JsonNode");
        }
        StringBuilder b = new StringBuilder(header("model", imports.toArray(new String[0])));
        b.append(Names.javadoc("", m.kind.equals("MODEL") ? Names.doc(m.doc) : m.doc));
        b.append(GEN).append('\n');
        b.append("@JsonInclude(JsonInclude.Include.NON_NULL)\n");
        if (!req) {
            b.append("@JsonDeserialize(builder = ").append(m.name).append(".BuilderImpl.class)\n");
        }
        b.append("public final class ").append(m.name);
        if (req) {
            b.append(" extends CorraRequest");
        }
        if (res) {
            b.append(" extends CorraResponse");
        }
        b.append(" {\n");
        // fields
        for (Prop p : m.props) {
            if (isBodyProp(p) || m.kind.equals("MODEL")) {
                b.append("    @JsonProperty(\"").append(Names.lit(p.wire)).append("\")\n");
            }
            b.append("    private final ").append(p.type.decl()).append(' ').append(p.java).append(";\n");
        }
        if (!m.props.isEmpty()) {
            b.append('\n');
        }
        // constructor
        b.append("    private ").append(m.name).append("(BuilderImpl b) {\n");
        if (res) {
            b.append("        super(b.responseMetadata);\n");
        }
        for (Prop p : m.props) {
            b.append("        this.").append(p.java).append(" = ").append(copyExpr(p, "b." + p.java)).append(";\n");
        }
        b.append("    }\n\n");
        // accessors
        for (Prop p : m.props) {
            String d = Names.doc(p.doc);
            String reqNote = p.required ? "Required." : null;
            if (p.type.isEnum()) {
                b.append(Names.javadoc("    ", d, reqNote, "@return the value, {@link " + p.type.name
                        + "#UNKNOWN_TO_SDK_VERSION} for one this SDK version does not know, or null if not set"));
                b.append("    public ").append(p.type.name).append(' ').append(p.java).append("() {\n        return ")
                        .append(p.type.name).append(".fromValue(").append(p.java).append(");\n    }\n\n");
                b.append(Names.javadoc("    ", d, "@return the value as Corra sends it, or null if not set"));
                b.append("    public String ").append(p.java).append("AsString() {\n        return ").append(p.java).append(";\n    }\n\n");
            } else if (p.type.kind == JType.Kind.LIST || p.type.kind == JType.Kind.MAP) {
                boolean list = p.type.kind == JType.Kind.LIST;
                b.append(Names.javadoc("    ", d, reqNote, "@return the " + (list ? "items" : "entries") + " (unmodifiable; empty if not set: see {@link #has"
                        + Names.upperFirst(p.java) + "()})"));
                b.append("    public ").append(p.type.decl()).append(' ').append(p.java).append("() {\n        return ")
                        .append(p.java).append(" == null ? Collections.").append(list ? "emptyList()" : "emptyMap()").append(" : ")
                        .append(p.java).append(";\n    }\n\n");
                b.append("    /** @return true if Corra sent (or the caller set) this value, even empty */\n");
                b.append("    public boolean has").append(Names.upperFirst(p.java)).append("() {\n        return ").append(p.java)
                        .append(" != null;\n    }\n\n");
            } else {
                b.append(Names.javadoc("    ", d, reqNote, "@return the value, or null if not set"));
                b.append("    public ").append(p.type.decl()).append(' ').append(p.java).append("() {\n        return ")
                        .append(p.java).append(";\n    }\n\n");
            }
        }
        // builder statics
        b.append("    /** @return a new builder */\n    public static Builder builder() {\n        return new BuilderImpl();\n    }\n\n");
        b.append("    /** @return a builder with this object's values */\n    public Builder toBuilder() {\n        return new BuilderImpl(this);\n    }\n\n");
        // equals / hashCode / toString
        b.append("    @Override\n    public boolean equals(Object o) {\n        if (this == o) {\n            return true;\n        }\n");
        b.append("        if (!(o instanceof ").append(m.name).append(")) {\n            return false;\n        }\n");
        if (m.props.isEmpty()) {
            b.append("        return true;\n    }\n\n");
        } else {
            b.append("        ").append(m.name).append(" that_ = (").append(m.name).append(") o;\n        return ");
            List<String> eq = new ArrayList<>();
            for (Prop p : m.props) {
                eq.add("Objects.equals(" + p.java + ", that_." + p.java + ")");
            }
            b.append(String.join("\n                && ", eq)).append(";\n    }\n\n");
        }
        b.append("    @Override\n    public int hashCode() {\n        return Objects.hash(");
        List<String> hs = new ArrayList<>();
        for (Prop p : m.props) {
            hs.add(p.java);
        }
        b.append(String.join(", ", hs)).append(");\n    }\n\n");
        b.append("    @Override\n    public String toString() {\n        StringBuilder str_ = new StringBuilder(\"").append(m.name).append("(\");\n");
        boolean first = true;
        for (Prop p : m.props) {
            String sep = first ? "" : ", ";
            first = false;
            boolean secret = SENSITIVE.matcher(p.wire).matches() && !p.wire.toLowerCase(Locale.ROOT).contains("ref");
            if (secret) {
                b.append("        str_.append(\"").append(sep).append(p.java).append("=\").append(").append(p.java)
                        .append(" == null ? \"null\" : \"*** redacted ***\");\n");
            } else {
                b.append("        str_.append(\"").append(sep).append(p.java).append("=\").append(").append(p.java).append(");\n");
            }
        }
        b.append("        return str_.append(')').toString();\n    }\n\n");
        // Builder interface
        b.append("    /** Builds a {@link ").append(m.name).append("}. */\n");
        b.append("    public interface Builder {\n");
        for (Prop p : m.props) {
            String d = Names.doc(p.doc);
            b.append(Names.javadoc("        ", d, "@param " + p.java + " the value", "@return this builder"));
            b.append("        Builder ").append(p.java).append('(').append(p.type.decl()).append(' ').append(p.java).append(");\n\n");
            if (p.type.isEnum()) {
                b.append(Names.javadoc("        ", d, "@param " + p.java + " the value", "@return this builder"));
                b.append("        Builder ").append(p.java).append('(').append(p.type.name).append(' ').append(p.java).append(");\n\n");
            }
            if (p.type.kind == JType.Kind.LIST && !p.type.elem.decl().contains("<")) {
                b.append(Names.javadoc("        ", d, "@param " + p.java + " the items", "@return this builder"));
                b.append("        Builder ").append(p.java).append('(').append(p.type.elem.decl()).append("... ").append(p.java).append(");\n\n");
            }
            if (p.type.kind == JType.Kind.MODEL) {
                b.append(Names.javadoc("        ", d, "@param " + p.java + " sets up a new " + p.type.name, "@return this builder"));
                b.append("        default Builder ").append(p.java).append("(Consumer<").append(p.type.name).append(".Builder> ")
                        .append(p.java).append(") {\n            ").append(p.type.name).append(".Builder built_ = ").append(p.type.name)
                        .append(".builder();\n            ").append(p.java).append(".accept(built_);\n            return ").append(p.java)
                        .append("(built_.build());\n        }\n\n");
            }
        }
        if (res) {
            b.append("        /**\n         * @param responseMetadata the exchange's metadata (set by the SDK)\n         * @return this builder\n         */\n");
            b.append("        Builder responseMetadata(ResponseMetadata responseMetadata);\n\n");
        }
        b.append("        /**\n         * @param mutation changes to apply\n         * @return this builder\n         */\n");
        b.append("        default Builder applyMutation(Consumer<Builder> mutation) {\n            mutation.accept(this);\n            return this;\n        }\n\n");
        b.append("        /** @return the object */\n        ").append(m.name).append(" build();\n    }\n\n");
        // BuilderImpl
        if (!req) {
            b.append("    @JsonPOJOBuilder(withPrefix = \"jsonSet\", buildMethodName = \"build\")\n");
            b.append("    @JsonIgnoreProperties(ignoreUnknown = true)\n");
        }
        b.append("    static final class BuilderImpl implements Builder {\n");
        for (Prop p : m.props) {
            b.append("        private ").append(p.type.decl()).append(' ').append(p.java).append(";\n");
        }
        if (res) {
            b.append("        private ResponseMetadata responseMetadata;\n");
        }
        b.append("\n        BuilderImpl() {\n        }\n\n");
        b.append("        BuilderImpl(").append(m.name).append(" m) {\n");
        if (res) {
            b.append("            this.responseMetadata = m.responseMetadata();\n");
        }
        for (Prop p : m.props) {
            b.append("            this.").append(p.java).append(" = m.").append(p.java).append(";\n");
        }
        b.append("        }\n\n");
        for (Prop p : m.props) {
            b.append("        @Override\n        public Builder ").append(p.java).append('(').append(p.type.decl()).append(" v) {\n");
            b.append("            this.").append(p.java).append(" = ").append(copyExpr(p, "v")).append(";\n            return this;\n        }\n\n");
            if (p.type.isEnum()) {
                b.append("        @Override\n        public Builder ").append(p.java).append('(').append(p.type.name).append(" v) {\n");
                b.append("            this.").append(p.java).append(" = v == null ? null : v.toString();\n            return this;\n        }\n\n");
            }
            if (p.type.kind == JType.Kind.LIST && !p.type.elem.decl().contains("<")) {
                b.append("        @Override\n        public Builder ").append(p.java).append('(').append(p.type.elem.decl()).append("... v) {\n");
                b.append("            this.").append(p.java).append(" = v == null ? null : new ArrayList<>(Arrays.asList(v));\n            return this;\n        }\n\n");
            }
            if (!req && !"alternative".equals(p.in) && !"body-single".equals(p.in)) {
                b.append("        @JsonProperty(\"").append(Names.lit(p.wire)).append("\")\n");
                b.append("        BuilderImpl jsonSet").append(Names.upperFirst(p.java)).append('(').append(p.type.decl()).append(" v) {\n");
                b.append("            this.").append(p.java).append(" = v;\n            return this;\n        }\n\n");
            }
        }
        if (res) {
            b.append("        @Override\n        public Builder responseMetadata(ResponseMetadata v) {\n            this.responseMetadata = v;\n            return this;\n        }\n\n");
        }
        b.append("        @Override\n        public ").append(m.name).append(" build() {\n            return new ").append(m.name).append("(this);\n        }\n    }\n}\n");
        write("model", m.name, b.toString());
    }

    private static String copyExpr(Prop p, String v) {
        if (p.type.kind == JType.Kind.LIST) {
            return v + " == null ? null : Collections.unmodifiableList(new ArrayList<>(" + v + "))";
        }
        if (p.type.kind == JType.Kind.MAP) {
            return v + " == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(" + v + "))";
        }
        return v;
    }

    private void writeExceptions(Map<String, ErrorDef> codes) throws IOException {
        StringBuilder b = new StringBuilder(header("model", "javax.annotation.processing.Generated",
                "co.timefiber.corra.core.exception.CorraServiceException"));
        b.append(Names.javadoc("", "A refusal from " + serviceName + " with a code that has no category (no HTTP status in the contract). "
                + "Every other code's exception extends its category in {@code co.timefiber.corra.core.exception} "
                + "({@code ValidationException}, {@code AccessDeniedException}, ...); catch "
                + "{@link co.timefiber.corra.core.exception.CorraServiceException} for every refusal."));
        b.append(GEN).append("\npublic class ").append(cls).append("Exception extends CorraServiceException {\n");
        b.append("    private static final long serialVersionUID = 1L;\n\n");
        b.append("    /** @param b the exception's values */\n    public ").append(cls).append("Exception(CorraServiceException.Builder b) {\n        super(b);\n    }\n}\n");
        write("model", cls + "Exception", b.toString());
        for (Map.Entry<String, ErrorDef> e : codes.entrySet()) {
            ErrorDef d = e.getValue();
            String base = d.category == null ? cls + "Exception" : d.category + "Exception";
            StringBuilder x = new StringBuilder(d.category == null
                    ? header("model", "javax.annotation.processing.Generated", "co.timefiber.corra.core.exception.CorraServiceException")
                    : header("model", "javax.annotation.processing.Generated", "co.timefiber.corra.core.exception.CorraServiceException",
                            "co.timefiber.corra.core.exception." + base));
            x.append(Names.javadoc("", serviceName + " refused the request with the error code {@code " + e.getKey() + "}"
                    + (d.status == null ? "." : " (HTTP " + d.status + ").")));
            x.append(GEN).append("\npublic class ").append(d.name).append(" extends ").append(base).append(" {\n");
            x.append("    private static final long serialVersionUID = 1L;\n\n");
            x.append("    /** The error code. */\n    public static final String ERROR_CODE = \"").append(e.getKey()).append("\";\n\n");
            x.append("    /** @param b the exception's values */\n    public ").append(d.name)
                    .append("(CorraServiceException.Builder b) {\n        super(b);\n    }\n}\n");
            write("model", d.name, x.toString());
        }
        StringBuilder f = new StringBuilder(header("internal", "javax.annotation.processing.Generated", "java.util.Collections",
                "java.util.LinkedHashMap", "java.util.Map", "java.util.function.Function",
                "co.timefiber.corra.core.exception.CorraServiceException", pkg + ".model.*"));
        f.append("/** Maps an error code to its exception class. */\n").append(GEN).append("\npublic final class ").append(cls)
                .append("ExceptionFactory {\n");
        f.append("    private static final Map<String, Class<? extends CorraServiceException>> CODES;\n\n");
        f.append("    static {\n        Map<String, Class<? extends CorraServiceException>> m = new LinkedHashMap<>();\n");
        for (Map.Entry<String, ErrorDef> e : codes.entrySet()) {
            f.append("        m.put(\"").append(e.getKey()).append("\", ").append(e.getValue().name).append(".class);\n");
        }
        f.append("        CODES = Collections.unmodifiableMap(m);\n    }\n\n");
        f.append("    private ").append(cls).append("ExceptionFactory() {\n    }\n\n");
        f.append("    /** @return every code the contract names, with its exception class */\n");
        f.append("    public static Map<String, Class<? extends CorraServiceException>> codes() {\n        return CODES;\n    }\n\n");
        f.append("    /**\n     * @param b the parsed refusal\n     * @return the exception for its code; an unknown code by its HTTP status category\n     */\n");
        f.append("    public static CorraServiceException create(CorraServiceException.Builder b) {\n");
        f.append("        String code = b.errorCode();\n        if (code != null) {\n            switch (code) {\n");
        for (Map.Entry<String, ErrorDef> e : codes.entrySet()) {
            f.append("                case \"").append(e.getKey()).append("\":\n                    return new ").append(e.getValue().name).append("(b);\n");
        }
        f.append("                default:\n                    break;\n            }\n        }\n");
        f.append("        Function<CorraServiceException.Builder, CorraServiceException> category = CorraServiceException.categoryFor(b.statusCode());\n");
        f.append("        return category != null ? category.apply(b) : new ").append(cls).append("Exception(b);\n    }\n}\n");
        write("internal", cls + "ExceptionFactory", f.toString());
    }

    private String opDoc(Op op, String... tail) {
        List<String> paras = new ArrayList<>();
        paras.add(op.summary == null ? op.id : Names.doc(op.summary) + ".");
        if (op.description != null) {
            paras.add(Names.doc(op.description));
        }
        paras.add("<code>" + op.method + " " + Names.doc(op.path) + "</code> (operation {@code " + op.id + "}).");
        if (op.planned) {
            paras.add("<b>Planned:</b> " + Names.doc(serviceName) + " does not accept access keys for this operation yet: it throws "
                    + "{@link co.timefiber.corra.core.exception.OperationNotAvailableException} unless the client was built with "
                    + "{@code overrideConfiguration(c -> c.enablePlannedOperations(true))}.");
        }
        if (op.idempotentFlag) {
            paras.add("Safe to retry ({@code x-corra-idempotent}): the SDK retries it like a read.");
        }
        for (String n : op.notes) {
            paras.add("Note: " + Names.doc(n));
        }
        for (String t : tail) {
            paras.add(t);
        }
        return Names.javadoc("    ", paras.toArray(new String[0]));
    }

    private void writeClient() throws IOException {
        String ext = WITH_EXTENSIONS.contains(key) ? cls + "ClientExtensions" : null;
        StringBuilder b = new StringBuilder(header(null, "javax.annotation.processing.Generated", "java.util.function.Consumer",
                "co.timefiber.corra.core.RequestBody", "co.timefiber.corra.core.client.CorraClient", pkg + ".model.*",
                pkg + ".paginators.*", pkg + ".waiters." + cls + "Waiter", pkg + ".internal.Default" + cls + "ClientBuilder"));
        b.append(Names.javadoc("", "The " + serviceName + " client: one method per operation of the " + serviceName + " API ("
                + root.path("info").path("version").asText() + ").",
                "<pre>{@code\n" + cls + "Client client = " + cls + "Client.builder()\n    .cell(Cell.NG)\n    .credentialsProvider(DefaultCredentialsProvider.create())\n    .build();\n}</pre>",
                "Clients are thread-safe: create one, reuse it, and close it when your application stops. Every method throws "
                        + "{@link co.timefiber.corra.core.exception.CorraServiceException} (a per-code subclass of one of its eight "
                        + "categories, such as {@code ValidationException}) when Corra refuses the request, and "
                        + "{@link co.timefiber.corra.core.exception.CorraClientException} when there is no usable answer."));
        b.append(GEN).append("\npublic interface ").append(cls).append("Client extends CorraClient")
                .append(ext == null ? "" : ", " + ext).append(" {\n");
        b.append("    /** The product key, also the {@code service/} part of the user agent. */\n");
        b.append("    String SERVICE_NAME = \"").append(key).append("\";\n\n");
        b.append("    /** @return a client with the default settings (cell and credentials from the default chain) */\n");
        b.append("    static ").append(cls).append("Client create() {\n        return builder().build();\n    }\n\n");
        b.append("    /** @return a builder */\n    static ").append(cls).append("ClientBuilder builder() {\n        return new Default")
                .append(cls).append("ClientBuilder();\n    }\n\n");
        b.append("    @Override\n    default String serviceName() {\n        return SERVICE_NAME;\n    }\n\n");
        b.append("    /** @return waiters that poll this client until a resource reaches a state */\n");
        b.append("    default ").append(cls).append("Waiter waiter() {\n        return ").append(cls).append("Waiter.create(this);\n    }\n\n");
        for (Op op : ops) {
            String m = Names.lowerFirst(op.id);
            String reqT = op.id + "Request";
            String resT = op.id + "Response";
            boolean raw = "RAW".equals(op.bodyKind);
            String rawParam = raw ? ", RequestBody body" : "";
            String rawArg = raw ? ", body" : "";
            String throwsDoc = "@throws co.timefiber.corra.core.exception.CorraServiceException when Corra refuses the request";
            b.append(opDoc(op, "@param request the request", raw ? "@param body the bytes to send (" + op.rawContentType + ")" : null,
                    "@return the response", throwsDoc));
            b.append("    ").append(resT).append(' ').append(m).append('(').append(reqT).append(" request").append(rawParam).append(");\n\n");
            b.append(opDoc(op, "@param request sets up the request", raw ? "@param body the bytes to send" : null, "@return the response", throwsDoc));
            b.append("    default ").append(resT).append(' ').append(m).append("(Consumer<").append(reqT).append(".Builder> request")
                    .append(rawParam).append(") {\n        return ").append(m).append('(').append(reqT)
                    .append(".builder().applyMutation(request).build()").append(rawArg).append(");\n    }\n\n");
            if (!op.hasRequired && !raw) {
                b.append(opDoc(op, "@return the response", throwsDoc));
                b.append("    default ").append(resT).append(' ').append(m).append("() {\n        return ").append(m).append('(')
                        .append(reqT).append(".builder().build());\n    }\n\n");
            }
            if (op.pager != null) {
                String it = op.id + "Iterable";
                b.append(opDoc(op, "Pages are fetched as you iterate; {@code items()} iterates over every item of every page.",
                        "@param request the first page's request", "@return the pages"));
                b.append("    default ").append(it).append(' ').append(m).append("Paginator(").append(reqT)
                        .append(" request) {\n        return new ").append(it).append("(this, request);\n    }\n\n");
                b.append(opDoc(op, "@param request sets up the first page's request", "@return the pages"));
                b.append("    default ").append(it).append(' ').append(m).append("Paginator(Consumer<").append(reqT)
                        .append(".Builder> request) {\n        return ").append(m).append("Paginator(").append(reqT)
                        .append(".builder().applyMutation(request).build());\n    }\n\n");
                if (!op.hasRequired) {
                    b.append(opDoc(op, "@return the pages"));
                    b.append("    default ").append(it).append(' ').append(m).append("Paginator() {\n        return ").append(m)
                            .append("Paginator(").append(reqT).append(".builder().build());\n    }\n\n");
                }
            }
        }
        b.append("}\n");
        write(null, cls + "Client", b.toString());

        // implementation
        StringBuilder d = new StringBuilder(header("internal", "javax.annotation.processing.Generated", "java.util.Objects",
                "com.fasterxml.jackson.core.type.TypeReference", "co.timefiber.corra.core.RequestBody",
                "co.timefiber.corra.core.internal.ClientRuntime", "co.timefiber.corra.core.internal.HttpCall",
                "co.timefiber.corra.core.internal.HttpResult", "co.timefiber.corra.core.internal.Checksums", "java.util.List",
                "java.util.Map", "java.time.Instant", "java.time.LocalDate", "com.fasterxml.jackson.databind.JsonNode",
                pkg + "." + cls + "Client", pkg + ".model.*"));
        d.append("/** The generated implementation of {@link ").append(cls).append("Client}. */\n").append(GEN)
                .append("\n@SuppressWarnings(\"unused\")\npublic final class Default").append(cls).append("Client implements ")
                .append(cls).append("Client {\n");
        d.append("    private final ClientRuntime runtime;\n\n");
        d.append("    /** @param runtime the runtime */\n    public Default").append(cls).append("Client(ClientRuntime runtime) {\n        this.runtime = runtime;\n    }\n\n");
        d.append("    /** @return the runtime (endpoint, configuration) */\n    public ClientRuntime runtime() {\n        return runtime;\n    }\n\n");
        d.append("    @Override\n    public void close() {\n        runtime.close();\n    }\n\n");
        for (Op op : ops) {
            String m = Names.lowerFirst(op.id);
            String reqT = op.id + "Request";
            String resT = op.id + "Response";
            boolean raw = "RAW".equals(op.bodyKind);
            d.append("    @Override\n    public ").append(resT).append(' ').append(m).append('(').append(reqT).append(" request")
                    .append(raw ? ", RequestBody body" : "").append(") {\n");
            d.append("        Objects.requireNonNull(request, \"request\");\n");
            d.append("        HttpCall.Builder c = HttpCall.builder(\"").append(op.id).append("\", \"").append(op.method).append("\", \"")
                    .append(Names.lit(op.path)).append("\")");
            if (op.planned) {
                d.append(".planned(true)");
            }
            if (op.idempotentFlag) {
                d.append(".idempotent(true)");
            }
            if (!op.accept.equals("application/json")) {
                d.append(".accept(\"").append(op.accept).append("\")");
            }
            d.append(";\n");
            for (Prop p : op.request.props) {
                String get = "request." + p.java + (p.type.isEnum() ? "AsString" : "") + "()";
                String rawGet = "request." + p.java + (p.type.isEnum() ? "AsString" : "") + "()";
                if (p.type.kind == JType.Kind.LIST || p.type.kind == JType.Kind.MAP) {
                    get = "(request.has" + Names.upperFirst(p.java) + "() ? request." + p.java + "() : null)";
                }
                switch (p.in) {
                    case "path":
                        d.append("        c.pathParam(\"").append(p.wire).append("\", ").append(rawGet).append(");\n");
                        break;
                    case "query":
                        d.append("        c.queryParam(\"").append(Names.lit(p.wire)).append("\", ").append(get).append(", ")
                                .append(p.explode).append(");\n");
                        break;
                    case "header":
                        if ("idempotency".equals(p.role)) {
                            d.append("        c.idempotencyKey(\"").append(p.wire).append("\", ").append(rawGet).append(");\n");
                        } else if ("defaulted".equals(p.role)) {
                            d.append("        c.defaultedHeader(\"").append(p.wire).append("\", ").append(rawGet).append(", \"organisationId\");\n");
                        } else if ("sha256".equals(p.role) && raw) {
                            d.append("        c.header(\"").append(p.wire).append("\", ").append(rawGet).append(" != null ? ").append(rawGet)
                                    .append(" : Checksums.sha256Hex(body.unsafeBytes()));\n");
                        } else {
                            d.append("        c.header(\"").append(p.wire).append("\", ").append(get).append(");\n");
                        }
                        break;
                    case "cookie":
                        break;
                    default:
                        break;
                }
            }
            if ("FLAT".equals(op.bodyKind)) {
                d.append("        c.jsonBody(request);\n");
            } else if ("SINGLE".equals(op.bodyKind)) {
                Prop bp = null;
                for (Prop p : op.request.props) {
                    if ("body-single".equals(p.in)) {
                        bp = p;
                    }
                }
                d.append("        c.jsonBody(request.").append(bp.java).append(bp.type.isEnum() ? "AsString" : "").append("());\n");
            } else if (raw) {
                d.append("        c.rawBody(body);\n");
            }
            d.append("        HttpResult r = runtime.execute(c.build());\n");
            switch (op.respKind) {
                case "FLAT":
                    d.append("        ").append(resT).append(" out = r.bodyIsEmpty() ? ").append(resT).append(".builder().build() : runtime.read(r, ")
                            .append(resT).append(".class);\n");
                    d.append("        return out.toBuilder().responseMetadata(r.metadata()).build();\n");
                    break;
                case "SINGLE": {
                    Prop p = op.response.props.get(0);
                    String decl = p.type.decl();
                    d.append("        ").append(decl).append(" v = r.bodyIsEmpty() ? null : runtime.<").append(decl)
                            .append(">read(r, runtime.json().getTypeFactory().constructType(new TypeReference<").append(decl).append(">() { }));\n");
                    d.append("        return ").append(resT).append(".builder().").append(p.java).append("(v).responseMetadata(r.metadata()).build();\n");
                    break;
                }
                case "TEXT":
                    d.append("        return ").append(resT).append(".builder().body(runtime.readText(r)).responseMetadata(r.metadata()).build();\n");
                    break;
                case "ALTERNATIVES":
                    d.append("        ").append(resT).append(".Builder out = ").append(resT).append(".builder().responseMetadata(r.metadata());\n");
                    d.append("        switch (r.statusCode()) {\n");
                    for (Prop p : op.response.props) {
                        d.append("            case ").append(p.statusCode).append(":\n                out.").append(p.java)
                                .append("(r.bodyIsEmpty() ? null : runtime.read(r, ").append(p.type.decl()).append(".class));\n                break;\n");
                    }
                    d.append("            default:\n                break;\n        }\n        return out.build();\n");
                    break;
                default:
                    d.append("        return ").append(resT).append(".builder().responseMetadata(r.metadata()).build();\n");
            }
            d.append("    }\n\n");
        }
        d.append("}\n");
        write("internal", "Default" + cls + "Client", d.toString());
    }

    private String serviceMeta(String what) {
        JsonNode scheme = root.path("components").path("securitySchemes").path("corraAccessKey");
        JsonNode flow = scheme.path("flows").path("clientCredentials");
        switch (what) {
            case "resource": {
                for (JsonNode n : new JsonNode[] {scheme.get("x-corra-resource"), flow.get("x-corra-resource"),
                        flow.path("x-corra-token-request").get("resource")}) {
                    if (n != null && n.isTextual()) {
                        return n.asText();
                    }
                }
                return "urn:corra:api:" + key;
            }
            case "token": {
                for (JsonNode n : new JsonNode[] {scheme.get("x-corra-token-url-template"), flow.get("x-corra-token-url-template")}) {
                    if (n != null && n.isTextual()) {
                        return n.asText();
                    }
                }
                return "https://{cell}-id.corra.timefiber.co/oauth2/token";
            }
            default:
                return root.path("servers").path(0).path("url").asText();
        }
    }

    private void writeBuilder() throws IOException {
        StringBuilder b = new StringBuilder(header(null, "javax.annotation.processing.Generated",
                "co.timefiber.corra.core.client.CorraClientBuilder"));
        b.append(Names.javadoc("", "Builds a {@link " + cls + "Client}. Every setting is optional: by default the cell and credentials "
                + "come from the default chain (system properties, environment variables, {@code ~/.corra})."));
        b.append(GEN).append("\npublic interface ").append(cls).append("ClientBuilder extends CorraClientBuilder<").append(cls)
                .append("ClientBuilder, ").append(cls).append("Client> {\n");
        if (hasOrganisationHeader) {
            b.append("    /**\n     * The organisation sent as {@code Corra-Organisation} on every call that does not set it (default:\n");
            b.append("     * {@code CORRA_ORGANISATION_ID}).\n     *\n     * @param organisationId the organisation's id\n     * @return this\n     */\n");
            b.append("    ").append(cls).append("ClientBuilder organisationId(String organisationId);\n");
        }
        b.append("}\n");
        write(null, cls + "ClientBuilder", b.toString());

        StringBuilder d = new StringBuilder(header("internal", "javax.annotation.processing.Generated", "java.util.HashMap", "java.util.Map",
                "co.timefiber.corra.core.internal.BaseClientBuilder", "co.timefiber.corra.core.internal.ServiceMetadata",
                pkg + "." + cls + "Client", pkg + "." + cls + "ClientBuilder"));
        d.append("/** The generated implementation of {@link ").append(cls).append("ClientBuilder}. */\n").append(GEN)
                .append("\npublic final class Default").append(cls).append("ClientBuilder extends BaseClientBuilder<").append(cls)
                .append("ClientBuilder, ").append(cls).append("Client> implements ").append(cls).append("ClientBuilder {\n");
        d.append("    /** What the runtime needs to know about ").append(serviceName).append(". */\n");
        d.append("    public static final ServiceMetadata METADATA = new ServiceMetadata(\"").append(key).append("\", \"")
                .append(Names.lit(serviceName)).append("\", \"").append(Names.lit(serviceMeta("resource"))).append("\",\n            \"")
                .append(Names.lit(serviceMeta("endpoint"))).append("\", \"").append(Names.lit(serviceMeta("token"))).append("\", \"")
                .append(Names.lit(root.path("info").path("version").asText())).append("\", ").append(cls).append("ExceptionFactory::create);\n\n");
        d.append("    /** A builder with the defaults. */\n    public Default").append(cls).append("ClientBuilder() {\n    }\n\n");
        if (hasOrganisationHeader) {
            d.append("    @Override\n    public ").append(cls).append("ClientBuilder organisationId(String organisationId) {\n");
            d.append("        clientSetting(\"organisationId\", organisationId);\n        return this;\n    }\n\n");
        }
        d.append("    @Override\n    public ").append(cls).append("Client build() {\n");
        d.append("        Map<String, String> defaults = new HashMap<>();\n");
        if (hasOrganisationHeader) {
            d.append("        defaults.put(\"organisationId\", \"CORRA_ORGANISATION_ID\");\n");
        }
        d.append("        return new Default").append(cls).append("Client(buildRuntime(METADATA, defaults));\n    }\n}\n");
        write("internal", "Default" + cls + "ClientBuilder", d.toString());
    }

    private void writePaginators() throws IOException {
        for (Op op : ops) {
            if (op.pager == null) {
                continue;
            }
            Pager pg = op.pager;
            String it = op.id + "Iterable";
            String reqT = op.id + "Request";
            String resT = op.id + "Response";
            StringBuilder b = new StringBuilder(header("paginators", "javax.annotation.processing.Generated", "java.util.List",
                    "java.util.Map", "java.time.Instant", "com.fasterxml.jackson.databind.JsonNode",
                    "co.timefiber.corra.core.pagination.Paginator", pkg + "." + cls + "Client", pkg + ".model.*"));
            b.append(Names.javadoc("", "The pages of {@link " + cls + "Client#" + Names.lowerFirst(op.id) + "}, fetched as you iterate. "
                    + "{@link #items()} iterates over every item of every page."));
            b.append(GEN).append("\n@SuppressWarnings(\"unused\")\npublic final class ").append(it).append(" extends Paginator<").append(reqT)
                    .append(", ").append(resT).append(", ").append(pg.itemType).append("> {\n");
            b.append("    /**\n     * @param client the client\n     * @param firstRequest the first page's request\n     */\n");
            b.append("    public ").append(it).append('(').append(cls).append("Client client, ").append(reqT).append(" firstRequest) {\n");
            b.append("        super(firstRequest, client::").append(Names.lowerFirst(op.id)).append(",\n");
            b.append("                (q, r) -> ").append(pg.nextTokenExpr).append(",\n");
            String conv = pg.tokenParamType.equals("String") ? "t" : pg.tokenParamType + ".valueOf(t)";
            b.append("                (q, t) -> q.toBuilder().").append(pg.tokenParamJava).append('(').append(conv).append(").build(),\n");
            b.append("                r -> ").append(pg.itemsExpr).append(");\n    }\n");
            if (pg.sequenceHelper != null) {
                b.append('\n').append(pg.sequenceHelper);
            }
            if (pg.offset) {
                b.append("\n    private static String nextOffset(Number offset, List<?> items, long limit) {\n");
                b.append("        if (items == null || items.isEmpty() || (limit > 0 && items.size() < limit)) {\n            return null;\n        }\n");
                b.append("        return String.valueOf((offset == null ? 0L : offset.longValue()) + items.size());\n    }\n");
            }
            b.append("}\n");
            write("paginators", it, b.toString());
        }
    }

    /** Every string an enum schema allows (following $ref / anyOf / oneOf / allOf). */
    private Set<String> enumValues(JsonNode s) {
        Set<String> out = new LinkedHashSet<>();
        JsonNode d = deref(s);
        if (d.has("enum")) {
            for (JsonNode v : d.get("enum")) {
                out.add(v.asText());
            }
        }
        for (String k : new String[] {"anyOf", "oneOf", "allOf"}) {
            if (d.has(k)) {
                for (JsonNode b : d.get(k)) {
                    out.addAll(enumValues(b));
                }
            }
        }
        return out;
    }

    private static String human(long seconds) {
        if (seconds % 86400 == 0 && seconds >= 86400) {
            return seconds / 86400 + (seconds == 86400 ? " day" : " days");
        }
        if (seconds % 3600 == 0 && seconds >= 3600) {
            return seconds / 3600 + (seconds == 3600 ? " hour" : " hours");
        }
        if (seconds % 60 == 0 && seconds >= 60) {
            return seconds / 60 + (seconds == 60 ? " minute" : " minutes");
        }
        return seconds + (seconds == 1 ? " second" : " seconds");
    }

    private static String quoteList(List<String> v) {
        List<String> q = new ArrayList<>();
        for (String x : v) {
            q.add("\"" + Names.lit(x) + "\"");
        }
        return String.join(", ", q);
    }

    /**
     * The waiters the contract declares ({@code x-corra-waiters} on a Get operation): success and failure
     * states, the status pointer, the poll interval and the longest wait. Every state must be in the status
     * schema's enum, or generation fails.
     *
     * @return whether a waiters class was written
     */
    private boolean writeWaiters() throws IOException {
        List<String[]> methods = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        StringBuilder consts = new StringBuilder();
        for (Op op : ops) {
            JsonNode ws = op.node.get("x-corra-waiters");
            if (ws == null || !ws.isArray()) {
                continue;
            }
            if (!"FLAT".equals(op.respKind)) {
                throw new IllegalStateException(op.id + ": a waiter needs an object response");
            }
            for (JsonNode w : ws) {
                String name = w.path("name").asText();
                String pointer = w.path("status_pointer").asText("/status");
                String schemaRef = w.path("status_schema").asText();
                JsonNode statusSchema;
                if (schemaRef.contains(".")) {
                    String[] sp = schemaRef.split("\\.", 2);
                    statusSchema = deref(root.path("components").path("schemas").path(sp[0])).path("properties").path(sp[1]);
                } else {
                    statusSchema = root.path("components").path("schemas").path(schemaRef);
                }
                Set<String> allowed = enumValues(statusSchema);
                List<String> success = new ArrayList<>();
                List<String> failure = new ArrayList<>();
                for (JsonNode v : w.path("success")) {
                    success.add(v.asText());
                }
                for (JsonNode v : w.path("failure")) {
                    failure.add(v.asText());
                }
                for (String st : success) {
                    if (!allowed.contains(st)) {
                        throw new IllegalStateException(op.id + " waiter " + name + ": success state " + st + " is not in " + schemaRef);
                    }
                }
                for (String st : failure) {
                    if (!allowed.contains(st)) {
                        throw new IllegalStateException(op.id + " waiter " + name + ": failure state " + st + " is not in " + schemaRef);
                    }
                }
                long poll = w.path("poll_interval_seconds").asLong(15);
                long max = w.path("max_wait_seconds").asLong(3600);
                String status = pointerExpr(op.response, pointer, op);
                String m = "waitUntil" + name;
                String reqT = op.id + "Request";
                String resT = op.id + "Response";
                String call = Names.lowerFirst(op.id);
                String doc = "Waits until {@code " + op.id + "} answers {@code " + Names.doc(pointer.substring(1)) + "} " + String.join(" or ", wrapCode(success))
                        + (failure.isEmpty() ? "." : "; stops with a {@link WaiterFailureException} at " + String.join(", ", wrapCode(failure)) + ".")
                        + " Defaults (from the contract): a poll every " + human(poll) + " for at most " + human(max) + ".";
                methods.add(new String[] {m, name});
                String constBase = Names.constant(name);
                consts.append("    /** The contract's poll interval for {@code ").append(m).append("}. */\n    public static final Duration ")
                        .append(constBase).append("_POLL_INTERVAL = Duration.ofSeconds(").append(poll).append(");\n");
                consts.append("    /** The contract's longest wait for {@code ").append(m).append("}. */\n    public static final Duration ")
                        .append(constBase).append("_MAX_WAIT = Duration.ofSeconds(").append(max).append(");\n");
                body.append(Names.javadoc("    ", doc, "@param request the request polled", "@param override changes to the limits, or null",
                        "@return the last response", "@throws WaiterFailureException if the resource cannot reach the state, or the limits ran out"));
                body.append("    public WaiterResponse<").append(resT).append("> ").append(m).append('(').append(reqT)
                        .append(" request, WaiterOverrideConfiguration override) {\n");
                body.append("        Waiter<").append(resT).append("> w = Waiter.<").append(resT).append(">builder(\"").append(m).append("\")\n");
                body.append("                .delay(").append(constBase).append("_POLL_INTERVAL).maxWait(").append(constBase)
                        .append("_MAX_WAIT).maxAttempts(Integer.MAX_VALUE)\n");
                body.append("                .addAcceptor(WaiterAcceptor.successOnResponse(r -> in(").append(status).append(", ")
                        .append(quoteList(success)).append(")))\n");
                if (!failure.isEmpty()) {
                    body.append("                .addAcceptor(WaiterAcceptor.failureOnResponse(r -> in(").append(status).append(", ")
                            .append(quoteList(failure)).append("),\n                        r -> \"").append(Names.lit(op.id)).append(" ")
                            .append(Names.lit(pointer.substring(1))).append(" is \" + ").append(status).append("))\n");
                }
                body.append("                .build();\n        return w.run(() -> client.").append(call).append("(request), override);\n    }\n\n");
                body.append(Names.javadoc("    ", "Polls with the contract's limits.", "@param request the request polled", "@return the last response",
                        "@throws WaiterFailureException if the resource cannot reach the state, or the limits ran out"));
                body.append("    public WaiterResponse<").append(resT).append("> ").append(m).append('(').append(reqT)
                        .append(" request) {\n        return ").append(m).append("(request, (WaiterOverrideConfiguration) null);\n    }\n\n");
                body.append(Names.javadoc("    ", "Polls with the contract's limits.", "@param request sets up the request polled", "@return the last response",
                        "@throws WaiterFailureException if the resource cannot reach the state, or the limits ran out"));
                body.append("    public WaiterResponse<").append(resT).append("> ").append(m).append("(Consumer<").append(reqT)
                        .append(".Builder> request) {\n        return ").append(m).append('(').append(reqT)
                        .append(".builder().applyMutation(request).build(), (WaiterOverrideConfiguration) null);\n    }\n\n");
                body.append(Names.javadoc("    ", "@param request sets up the request polled", "@param override changes to the limits (maxWait, maxAttempts, delay)",
                        "@return the last response", "@throws WaiterFailureException if the resource cannot reach the state, or the limits ran out"));
                body.append("    public WaiterResponse<").append(resT).append("> ").append(m).append("(Consumer<").append(reqT)
                        .append(".Builder> request, Consumer<WaiterOverrideConfiguration.Builder> override) {\n        return ").append(m)
                        .append('(').append(reqT).append(".builder().applyMutation(request).build(), override(override));\n    }\n\n");
            }
        }
        if (methods.isEmpty()) {
            return false;
        }
        StringBuilder b = new StringBuilder(header("waiters", "javax.annotation.processing.Generated", "java.time.Duration", "java.util.Arrays",
                "java.util.Objects", "java.util.function.Consumer", "co.timefiber.corra.core.exception.WaiterFailureException",
                "co.timefiber.corra.core.waiters.Waiter", "co.timefiber.corra.core.waiters.WaiterAcceptor",
                "co.timefiber.corra.core.waiters.WaiterOverrideConfiguration", "co.timefiber.corra.core.waiters.WaiterResponse",
                pkg + "." + cls + "Client", pkg + ".model.*"));
        b.append(Names.javadoc("", "Waiters of " + serviceName + ", generated from the contract's {@code x-corra-waiters}: each polls a Get "
                        + "operation until the resource reaches a success state (returns), a failure state (throws "
                        + "{@link WaiterFailureException}), or the limits run out (throws {@link WaiterFailureException}). Override the "
                        + "limits per call:",
                "<pre>{@code\nclient.waiter().waitUntil" + methods.get(0)[1] + "(r -> r..., c -> c.maxWait(Duration.ofMinutes(30)));\n}</pre>"));
        b.append(GEN).append("\npublic final class ").append(cls).append("Waiter {\n");
        b.append(consts).append('\n');
        b.append("    private final ").append(cls).append("Client client;\n\n");
        b.append("    private ").append(cls).append("Waiter(").append(cls).append("Client client) {\n        this.client = Objects.requireNonNull(client, \"client\");\n    }\n\n");
        b.append("    /**\n     * @param client the client to poll with\n     * @return the waiters\n     */\n");
        b.append("    public static ").append(cls).append("Waiter create(").append(cls).append("Client client) {\n        return new ").append(cls)
                .append("Waiter(client);\n    }\n\n");
        b.append("    private static boolean in(String value, String... states) {\n        return value != null && Arrays.asList(states).contains(value);\n    }\n\n");
        b.append("    private static WaiterOverrideConfiguration override(Consumer<WaiterOverrideConfiguration.Builder> c) {\n");
        b.append("        WaiterOverrideConfiguration.Builder b = WaiterOverrideConfiguration.builder();\n        if (c != null) {\n            c.accept(b);\n        }\n        return b.build();\n    }\n\n");
        b.append(body);
        b.setLength(b.length() - 1);
        b.append("}\n");
        write("waiters", cls + "Waiter", b.toString());
        return true;
    }

    private static List<String> wrapCode(List<String> v) {
        List<String> out = new ArrayList<>();
        for (String x : v) {
            out.add("{@code " + Names.doc(x) + "}");
        }
        return out;
    }

    private void writePackageInfos(boolean waiters) throws IOException {
        Path base = out.resolve(pkg.replace('.', '/'));
        Files.createDirectories(base);
        Files.write(base.resolve("package-info.java"), ("/**\n * " + Names.doc(serviceName) + ": the {@link " + pkg + "." + cls
                + "Client} and its builder.\n */\npackage " + pkg + ";\n").getBytes(StandardCharsets.UTF_8));
        List<String[]> subs = new ArrayList<>();
        subs.add(new String[] {"model", "Requests, responses, models, enums and exceptions of " + serviceName + "."});
        subs.add(new String[] {"paginators", "Paginators of " + serviceName + " list operations."});
        subs.add(new String[] {"internal", "Generated implementation classes. Not a public API."});
        if (waiters) {
            subs.add(new String[] {"waiters", "Waiters of " + serviceName + ", generated from the contract."});
        }
        for (String[] s : subs) {
            Path dir = base.resolve(s[0]);
            Files.createDirectories(dir);
            Files.write(dir.resolve("package-info.java"), ("/** " + Names.doc(s[1]) + " */\npackage " + pkg + "." + s[0] + ";\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
    }
}
