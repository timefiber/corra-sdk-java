package co.timefiber.corra.codegen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Java names from contract names. */
final class Names {
    static final Set<String> KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null", "var", "record",
            "yield", "sealed", "permits"));

    /** Method names a model property must not take. */
    static final Set<String> RESERVED_MEMBERS = new HashSet<>(Arrays.asList(
            "builder", "toBuilder", "build", "hashCode", "equals", "toString", "getClass", "notify", "notifyAll", "wait",
            "clone", "finalize", "responseMetadata", "applyMutation", "serializableBuilderClass"));

    /** Class names a generated model must not take (they would shadow types the generated code uses). */
    static final Set<String> RESERVED_CLASSES = new HashSet<>(Arrays.asList(
            "Object", "String", "Integer", "Long", "Double", "Boolean", "Override", "Deprecated", "Map", "List", "Instant",
            "LocalDate", "JsonNode", "Objects", "Collections", "Optional", "Builder", "BuilderImpl", "Consumer", "Collection",
            "Class", "Void", "Math", "System", "Generated", "Arrays", "LinkedHashMap", "ArrayList", "Number", "Enum",
            "Iterable", "Exception", "RuntimeException", "Error", "Record", "Package", "Module", "Thread", "Runtime",
            "TypeReference", "RequestBody", "ClientRuntime", "HttpCall", "HttpResult", "Checksums", "Paginator", "CorraRequest",
            "CorraResponse", "ResponseMetadata", "JsonInclude", "JsonProperty", "JsonDeserialize", "JsonPOJOBuilder",
            "JsonIgnoreProperties", "EnumSet", "Set", "CorraClient", "CorraServiceException", "HashMap", "BaseClientBuilder",
            "ServiceMetadata", "Function", "BiFunction", "Supplier"));

    private Names() {
    }

    static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) {
            char ch = c[i];
            if (!Character.isLetterOrDigit(ch)) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                continue;
            }
            if (cur.length() > 0 && Character.isUpperCase(ch)) {
                char prev = c[i - 1];
                boolean nextLower = i + 1 < c.length && Character.isLowerCase(c[i + 1]);
                if (Character.isLowerCase(prev) || Character.isDigit(prev) || (Character.isUpperCase(prev) && nextLower)) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            }
            cur.append(ch);
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    static String pascal(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : words(s)) {
            boolean allUpper = w.equals(w.toUpperCase(Locale.ROOT));
            String lw = allUpper && w.length() > 1 ? w.charAt(0) + w.substring(1).toLowerCase(Locale.ROOT) : w;
            b.append(Character.toUpperCase(lw.charAt(0))).append(lw.substring(1));
        }
        String r = b.toString();
        if (r.isEmpty()) {
            r = "Value";
        }
        if (Character.isDigit(r.charAt(0))) {
            r = "V" + r;
        }
        return r;
    }

    /** A class name from a schema name: keep it if it is already a clean identifier. */
    static String className(String schemaName) {
        if (schemaName.matches("^[A-Z][A-Za-z0-9]*$")) {
            return schemaName;
        }
        return pascal(schemaName);
    }

    static String camel(String s) {
        String p = pascal(s);
        String r = Character.toLowerCase(p.charAt(0)) + p.substring(1);
        if (KEYWORDS.contains(r) || RESERVED_MEMBERS.contains(r)) {
            r = r + "Value";
        }
        return r;
    }

    static String constant(String value) {
        String s = value.replaceAll("([a-z0-9])([A-Z])", "$1_$2").replaceAll("[^A-Za-z0-9]+", "_").toUpperCase(Locale.ROOT);
        s = s.replaceAll("^_+|_+$", "");
        if (s.isEmpty()) {
            s = "EMPTY";
        }
        if (Character.isDigit(s.charAt(0))) {
            s = "VALUE_" + s;
        }
        if (KEYWORDS.contains(s.toLowerCase(Locale.ROOT)) && s.equals(s.toLowerCase(Locale.ROOT))) {
            s = s + "_";
        }
        return s;
    }

    static String lowerFirst(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    static String upperFirst(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** A Java string literal body. */
    static String lit(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': break;
                case '\t': b.append("\\t"); break;
                default:
                    if (ch < 0x20) {
                        b.append(String.format("\\u%04x", (int) ch));
                    } else {
                        b.append(ch);
                    }
            }
        }
        return b.toString();
    }

    /** Javadoc text: HTML-escaped, `code` spans, paragraphs. */
    static String doc(String text) {
        if (text == null) {
            return "";
        }
        String s = text.trim().replace("\r", "");
        s = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("@", "&#64;")
                .replace("*/", "*&#47;").replace("\\u", "\\\\u").replace("{", "&#123;").replace("}", "&#125;");
        s = s.replaceAll("\\*\\*([^*\n]+)\\*\\*", "<b>$1</b>");
        s = s.replaceAll("`([^`\n]+)`", "<code>$1</code>");
        s = s.replace("`", "&#96;");
        s = s.replaceAll("\n\\s*\n", "\n<p>\n");
        return s;
    }

    static String javadoc(String indent, String... paragraphs) {
        StringBuilder b = new StringBuilder();
        b.append(indent).append("/**\n");
        boolean first = true;
        for (String p : paragraphs) {
            if (p == null || p.trim().isEmpty()) {
                continue;
            }
            if (!first && !p.startsWith("@") && !p.startsWith("<pre") && !p.startsWith("<p>")) {
                b.append(indent).append(" *\n").append(indent).append(" * <p>\n");
            } else if (!first) {
                b.append(indent).append(" *\n");
            }
            for (String line : p.split("\n")) {
                b.append(indent).append(" * ").append(line).append('\n');
            }
            first = false;
        }
        if (first) {
            b.append(indent).append(" * See the Corra API reference.\n");
        }
        b.append(indent).append(" */\n");
        return b.toString().replace(" * \n", " *\n");
    }
}
