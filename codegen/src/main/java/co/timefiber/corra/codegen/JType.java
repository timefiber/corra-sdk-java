package co.timefiber.corra.codegen;

/** A Java type for a schema. */
final class JType {
    enum Kind { SCALAR, ENUM, LIST, MAP, MODEL, JSON }

    final Kind kind;
    /** SCALAR: the class (String, Long...); ENUM/MODEL: the class name. */
    final String name;
    final JType elem;

    private JType(Kind kind, String name, JType elem) {
        this.kind = kind;
        this.name = name;
        this.elem = elem;
    }

    static JType scalar(String name) {
        return new JType(Kind.SCALAR, name, null);
    }

    static JType enumType(String name) {
        return new JType(Kind.ENUM, name, null);
    }

    static JType model(String name) {
        return new JType(Kind.MODEL, name, null);
    }

    static JType list(JType elem) {
        return new JType(Kind.LIST, null, elem);
    }

    static JType map(JType value) {
        return new JType(Kind.MAP, null, value);
    }

    static JType json() {
        return new JType(Kind.JSON, "JsonNode", null);
    }

    /** The declared Java type: enums are carried as their wire String inside lists and maps. */
    String decl() {
        switch (kind) {
            case SCALAR: return name;
            case ENUM: return "String";
            case MODEL: return name;
            case JSON: return "JsonNode";
            case LIST: return "List<" + elem.decl() + ">";
            case MAP: return "Map<String, " + elem.decl() + ">";
            default: throw new IllegalStateException();
        }
    }

    boolean isEnum() {
        return kind == Kind.ENUM;
    }
}
