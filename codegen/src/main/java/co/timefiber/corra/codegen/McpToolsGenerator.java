package co.timefiber.corra.codegen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Generates {@code co.timefiber.corra.mcp.WarehouseMcpTools}: the Warehouse MCP's tool, resource and prompt names
 * and each one's argument names, from the catalogue {@code contracts/corra-warehouse-mcp-tools-*.json} (a verbatim
 * copy of tf-corra-warehouse-mcp {@code contracts/mcp-tools.json}). Nothing is written by hand, so the constants
 * cannot drift from the contract.
 *
 * <p>Usage: {@code McpToolsGenerator <mcp-tools.json> <outDir>}.
 */
public final class McpToolsGenerator {
    private static final String GEN = "@Generated(\"co.timefiber.corra.codegen\")";

    private McpToolsGenerator() {
    }

    /**
     * @param args the catalogue file and the output source directory
     * @throws IOException if a file cannot be read or written
     */
    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("usage: McpToolsGenerator <mcp-tools.json> <outDir>");
        }
        Path contract = Paths.get(args[0]);
        byte[] bytes = Files.readAllBytes(contract);
        String source = generate(new ObjectMapper().readTree(bytes), contract.getFileName().toString(), sha256(bytes));
        Path file = Paths.get(args[1]).resolve("co/timefiber/corra/mcp/WarehouseMcpTools.java");
        Files.createDirectories(file.getParent());
        Files.write(file, source.getBytes(StandardCharsets.UTF_8));
    }

    static String generate(JsonNode root, String fileName, String sha256) {
        StringBuilder s = new StringBuilder();
        s.append("package co.timefiber.corra.mcp;\n\n");
        s.append("import java.util.Arrays;\nimport java.util.Collections;\nimport java.util.List;\n");
        s.append("import javax.annotation.processing.Generated;\n\n");
        s.append("/**\n * The Corra Warehouse MCP catalogue: tool, resource and prompt names and their argument names.\n *\n");
        s.append(" * <p>Generated from {@code contracts/").append(fileName).append("} (sha256 {@code ").append(sha256)
                .append("}); do not edit.\n */\n");
        s.append(GEN).append("\npublic final class WarehouseMcpTools {\n");
        s.append("    private WarehouseMcpTools() {\n    }\n\n");
        constant(s, "The MCP protocol version the catalogue was published for.", "PROTOCOL", root.path("protocol").asText());
        constant(s, "The catalogue file this class was generated from.", "CONTRACT", fileName);
        constant(s, "The SHA-256 of the catalogue file.", "CONTRACT_SHA256", sha256);

        List<String> tools = new ArrayList<>();
        List<String> readOnly = new ArrayList<>();
        for (JsonNode t : root.path("tools")) {
            String name = t.path("name").asText();
            tools.add(upper(name));
            if (t.path("annotations").path("readOnlyHint").asBoolean(false)) {
                readOnly.add(upper(name));
            }
            constant(s, "Tool \"" + t.path("title").asText(name) + "\": " + t.path("description").asText(), upper(name), name);
        }
        list(s, "Every tool in the catalogue, in its order.", "TOOLS", tools);
        list(s, "The tools annotated {@code readOnlyHint: true}.", "READ_ONLY_TOOLS", readOnly);

        List<String> resources = new ArrayList<>();
        for (JsonNode r : root.path("resources")) {
            String c = "RESOURCE_" + upper(r.path("name").asText());
            resources.add(c);
            constant(s, "Resource \"" + r.path("title").asText() + "\": " + r.path("description").asText(), c, r.path("uri").asText());
        }
        list(s, "Every fixed resource URI.", "RESOURCES", resources);
        for (JsonNode r : root.path("resource_templates")) {
            constant(s, "Resource template \"" + r.path("title").asText() + "\": " + r.path("description").asText(),
                    "RESOURCE_TEMPLATE_" + upper(r.path("name").asText()), r.path("uriTemplate").asText());
        }
        List<String> prompts = new ArrayList<>();
        for (JsonNode p : root.path("prompts")) {
            String c = "PROMPT_" + upper(p.path("name").asText());
            prompts.add(c);
            constant(s, "Prompt \"" + p.path("title").asText() + "\": " + p.path("description").asText(), c, p.path("name").asText());
        }
        list(s, "Every prompt name.", "PROMPTS", prompts);

        for (JsonNode t : root.path("tools")) {
            List<String> names = new ArrayList<>();
            List<String> required = new ArrayList<>();
            for (Iterator<String> it = t.path("inputSchema").path("properties").fieldNames(); it.hasNext();) {
                names.add(it.next());
            }
            t.path("inputSchema").path("required").forEach(n -> required.add(n.asText()));
            args(s, pascal(t.path("name").asText()) + "Args", "The arguments of the tool {@code " + t.path("name").asText() + "}.",
                    names, required, t.path("inputSchema").path("properties"));
        }
        for (JsonNode p : root.path("prompts")) {
            List<String> names = new ArrayList<>();
            List<String> required = new ArrayList<>();
            for (JsonNode a : p.path("arguments")) {
                names.add(a.path("name").asText());
                if (a.path("required").asBoolean(false)) {
                    required.add(a.path("name").asText());
                }
            }
            args(s, pascal(p.path("name").asText()) + "PromptArgs", "The arguments of the prompt {@code " + p.path("name").asText() + "}.",
                    names, required, null);
        }
        s.append("}\n");
        return s.toString();
    }

    private static void args(StringBuilder s, String cls, String doc, List<String> names, List<String> required, JsonNode props) {
        s.append("    /** ").append(doc).append(" */\n");
        s.append("    public static final class ").append(cls).append(" {\n");
        s.append("        private ").append(cls).append("() {\n        }\n\n");
        List<String> all = new ArrayList<>();
        for (String n : names) {
            all.add(upper(n));
            String d = props == null ? "" : props.path(n).path("description").asText(props.path(n).path("title").asText(""));
            s.append("        /** Argument {@code ").append(n).append("}").append(d.isEmpty() ? "" : ": " + html(d)).append(" */\n");
            s.append("        public static final String ").append(upper(n)).append(" = \"").append(n).append("\";\n");
        }
        List<String> req = new ArrayList<>();
        for (String r : required) {
            req.add(upper(r));
        }
        s.append("        /** Every argument name. */\n        public static final List<String> ALL = ")
                .append(listExpr(all)).append(";\n");
        s.append("        /** The required argument names. */\n        public static final List<String> REQUIRED = ")
                .append(listExpr(req)).append(";\n    }\n\n");
    }

    private static void constant(StringBuilder s, String doc, String name, String value) {
        s.append("    /** ").append(html(doc)).append(" */\n");
        s.append("    public static final String ").append(name).append(" = \"").append(value.replace("\\", "\\\\").replace("\"", "\\\""))
                .append("\";\n\n");
    }

    private static void list(StringBuilder s, String doc, String name, List<String> members) {
        s.append("    /** ").append(doc).append(" */\n");
        s.append("    public static final List<String> ").append(name).append(" = ").append(listExpr(members)).append(";\n\n");
    }

    private static String listExpr(List<String> members) {
        return members.isEmpty() ? "Collections.emptyList()"
                : "Collections.unmodifiableList(Arrays.asList(" + String.join(", ", members) + "))";
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("*/", "*&#47;")
                .replace("@", "&#64;").replace("\n", " ").replace("``", "\"");
    }

    private static String upper(String name) {
        return name.replaceAll("[^A-Za-z0-9]+", "_").toUpperCase(Locale.ROOT);
    }

    private static String pascal(String name) {
        StringBuilder b = new StringBuilder();
        for (String w : name.split("[^A-Za-z0-9]+")) {
            if (!w.isEmpty()) {
                b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return b.toString();
    }

    private static String sha256(byte[] bytes) {
        try {
            StringBuilder h = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
                h.append(String.format("%02x", b));
            }
            return h.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
