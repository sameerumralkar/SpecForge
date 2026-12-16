package dev.specbuilder.intel.lineage;

import dev.specbuilder.intel.registry.Definitions.FieldDef;
import tools.jackson.databind.JsonNode;

import java.util.*;

/**
 * The data contract of a field or an object, and how a change to it affects the people who use it. A change is judged
 * twice: as a request (data clients send in: tightening breaks them) and as a response (data clients read: loosening or
 * taking away breaks them), because the same change is safe one way and breaking the other. Every judgement carries its
 * reason, and when the facts don't settle it (a pattern replaced by another) it says Unknown instead of guessing.
 */
public final class Contract {

    private Contract() {
    }

    /** Ordered from harmless to harmful, so the worst of several is the largest. Unknown sits below the breaking two. */
    public enum Level { ADDITIVE, COMPATIBLE, UNKNOWN, POTENTIALLY_BREAKING, BREAKING;

        public static Level worst(Level a, Level b) {
            if (a == null) return b;
            if (b == null) return a;
            return a.ordinal() >= b.ordinal() ? a : b;
        }
    }

    /** How an endpoint uses data: clients send it (REQUEST) or read it (RESPONSE). UNKNOWN: nothing says (judged both ways). */
    public enum Direction { REQUEST, RESPONSE, UNKNOWN }

    /**
     * A property as a contract sees it. {@code type}: a FieldType or NormalizedType name; {@code ref}: the object it holds;
     * {@code many}: an array of it.
     */
    public record Prop(String name, String type, String itemType, String ref, boolean many, boolean required, String format, Integer minLength,
                       Integer maxLength, Double minimum, Double maximum, String pattern, List<String> enumValues, String description) {
        public Prop {
            enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
        }

        Prop named(String n, boolean req) {
            return new Prop(n, type, itemType, ref, many, req, format, minLength, maxLength, minimum, maximum, pattern, enumValues, description);
        }
    }

    /** One difference: what changed, before and after, and what it means for requests and for responses, with why. */
    public record Change(String property, String aspect, String before, String after, Level request, Level response, String reason) {

        public Level as(Direction d) {
            return switch (d) {
                case REQUEST -> request;
                case RESPONSE -> response;
                case UNKNOWN -> Level.worst(request, response);
            };
        }
    }

    public static Level worst(List<Change> changes, Direction d) {
        Level w = null;
        for (Change c : changes) w = Level.worst(w, c.as(d));
        return w == null ? Level.COMPATIBLE : w;
    }

    // ------------------------------------------------------------------ building

    /** A canonical field's definition as a property (the membership says whether it is required). */
    public static Prop of(String name, FieldDef d, boolean required) {
        String type = d.type() == null ? null : d.type().name();
        return new Prop(name, type, d.itemType() == null ? null : d.itemType().name(), null, "ARRAY".equals(type), required, d.format(),
                d.minLength(), d.maxLength(), d.minimum(), d.maximum(), d.pattern(), d.enumValues(), d.description());
    }

    /** A relationship to another object as a property. */
    public static Prop object(String name, String target, boolean many, boolean required, String description) {
        return new Prop(name, "OBJECT", null, target, many, required, null, null, null, null, null, null, List.of(), description);
    }

    /** A project payload field, as exported (ProjectExport.FieldData). */
    public static Prop ofExported(JsonNode f) {
        String type = text(f, "type");
        String ref = text(f, "refPayload");
        List<String> en = new ArrayList<>();
        if (f.get("enumValues") != null && f.get("enumValues").isArray()) f.get("enumValues").forEach(v -> en.add(v.asString()));
        boolean many = "ARRAY".equals(type);
        return new Prop(text(f, "name"), ref != null && !many ? "OBJECT" : type, text(f, "itemType"), ref, many,
                f.get("required") != null && f.get("required").asBoolean(), text(f, "format"), integer(f, "minLength"), integer(f, "maxLength"),
                number(f, "minimum"), number(f, "maximum"), text(f, "pattern"), en, text(f, "description"));
    }

    /** A discovered field, from its recorded state (as a scan keeps it before and after a change). */
    @SuppressWarnings("unchecked")
    public static Prop ofDiscovered(Map<String, Object> s) {
        Map<String, Object> c = s.get("constraints") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        List<String> en = new ArrayList<>();
        if (s.get("enumValues") instanceof List<?> l) l.forEach(v -> en.add(String.valueOf(v)));
        String type = str(s.get("normalizedType"));
        boolean many = "ARRAY".equals(type);
        String ref = str(s.get("refTypeName"));
        boolean holdsObject = "OBJECT".equals(type) || many && "OBJECT".equals(str(s.get("itemType")));
        return new Prop(str(s.get("name")), type, str(s.get("itemType")), holdsObject ? ref : null, many, Boolean.TRUE.equals(s.get("required")),
                str(c.get("format")), toInt(s.get("lengthMin")), toInt(s.get("lengthMax")), toDouble(c.get("minimum")), toDouble(c.get("maximum")),
                str(c.get("pattern")), en, str(s.get("description")));
    }

    // ------------------------------------------------------------------ comparing

    /** The differences between two sets of properties (by name; a renamed property is one removed and one added). */
    public static List<Change> compare(Map<String, Prop> before, Map<String, Prop> after) {
        List<Change> out = new ArrayList<>();
        for (Prop b : before.values()) {
            Prop a = after.get(b.name());
            if (a == null) {
                out.add(new Change(b.name(), "property", describe(b), null, Level.POTENTIALLY_BREAKING, Level.BREAKING,
                        "removed: clients reading it lose it; clients still sending it may be refused"));
            } else {
                out.addAll(compare(b, a));
            }
        }
        for (Prop a : after.values()) {
            if (before.containsKey(a.name())) continue;
            out.add(a.required()
                    ? new Change(a.name(), "property", null, describe(a), Level.BREAKING, Level.ADDITIVE,
                    "new required property: clients that don't send it are refused; readers get something extra")
                    : new Change(a.name(), "property", null, describe(a), Level.ADDITIVE, Level.ADDITIVE, "new optional property"));
        }
        return out;
    }

    /** The differences within one property. */
    public static List<Change> compare(Prop b, Prop a) {
        List<Change> out = new ArrayList<>();
        String p = a.name();
        // What it holds.
        if (b.many() != a.many()) {
            out.add(new Change(p, "array", yes(b.many()), yes(a.many()), Level.BREAKING, Level.BREAKING, "a single value became a list, or a list a single value"));
        } else if (!Objects.equals(b.type(), a.type())) {
            out.add(typeChange(p, "type", b.type(), a.type()));
        } else if (b.many() && !Objects.equals(b.itemType(), a.itemType()) && b.ref() == null && a.ref() == null) {
            out.add(typeChange(p, "item type", b.itemType(), a.itemType()));
        }
        if ((b.ref() != null || a.ref() != null) && !Objects.equals(b.ref(), a.ref())) {
            out.add(new Change(p, "object", b.ref(), a.ref(), Level.BREAKING, Level.BREAKING, "now holds a different object"));
        }
        // Whether it must be there.
        if (b.required() != a.required()) {
            out.add(a.required()
                    ? new Change(p, "required", "optional", "required", Level.BREAKING, Level.COMPATIBLE,
                    "now required: clients that leave it out are refused; readers can count on it")
                    : new Change(p, "required", "required", "optional", Level.COMPATIBLE, Level.BREAKING,
                    "now optional: senders may leave it out; readers that rely on it may get nothing"));
        }
        // Limits: lower maxima and higher minima tighten.
        bound(out, p, "maxLength", b.maxLength(), a.maxLength(), true);
        bound(out, p, "minLength", b.minLength(), a.minLength(), false);
        bound(out, p, "maximum", b.maximum(), a.maximum(), true);
        bound(out, p, "minimum", b.minimum(), a.minimum(), false);
        // Allowed values.
        if (!new HashSet<>(b.enumValues()).equals(new HashSet<>(a.enumValues()))) {
            Set<String> gone = new LinkedHashSet<>(b.enumValues());
            a.enumValues().forEach(gone::remove);
            Set<String> added = new LinkedHashSet<>(a.enumValues());
            b.enumValues().forEach(added::remove);
            String bs = b.enumValues().isEmpty() ? "any" : String.join(", ", b.enumValues());
            String as = a.enumValues().isEmpty() ? "any" : String.join(", ", a.enumValues());
            if (b.enumValues().isEmpty()) out.add(tighter(p, "allowed values", bs, as, "now limited to a list of values"));
            else if (a.enumValues().isEmpty()) out.add(looser(p, "allowed values", bs, as, "no longer limited to a list of values"));
            else {
                if (!gone.isEmpty()) out.add(tighter(p, "allowed values", bs, as, "no longer allows " + String.join(", ", gone)));
                if (!added.isEmpty()) out.add(looser(p, "allowed values", bs, as, "now also allows " + String.join(", ", added)));
            }
        }
        // Pattern and format: added tightens, removed loosens, replaced can't be judged from the text alone.
        text(out, p, "pattern", b.pattern(), a.pattern(), "can't tell whether the new pattern accepts every value the old one did");
        text(out, p, "format", b.format(), a.format(), "can't tell whether the new format accepts every value the old one did");
        if (!Objects.equals(blank(b.description()), blank(a.description()))) {
            out.add(new Change(p, "description", b.description(), a.description(), Level.COMPATIBLE, Level.COMPATIBLE, "documentation only"));
        }
        return out;
    }

    private static final Map<String, Integer> NUMERIC = Map.of("INTEGER", 1, "LONG", 2, "DECIMAL", 3, "NUMBER", 3);
    private static final Set<String> STRINGISH = Set.of("DATE", "DATE_TIME", "TIME", "UUID", "ENUM");

    private static Change typeChange(String p, String aspect, String b, String a) {
        if (b == null || a == null || "UNKNOWN".equals(b) || "UNKNOWN".equals(a)) {
            return new Change(p, aspect, b, a, Level.UNKNOWN, Level.UNKNOWN, "the type isn't known on one side, so the change can't be judged");
        }
        Integer nb = NUMERIC.get(b), na = NUMERIC.get(a);
        if (nb != null && na != null) {
            if (nb.equals(na)) return new Change(p, aspect, b, a, Level.COMPATIBLE, Level.COMPATIBLE, "both hold the same numbers");
            return na > nb ? looser(p, aspect, b, a, "takes larger or more precise numbers")
                    : tighter(p, aspect, b, a, "takes only smaller or whole numbers");
        }
        if ("STRING".equals(a) && STRINGISH.contains(b)) return looser(p, aspect, b, a, "any text is now allowed, not only a " + b.toLowerCase(Locale.ROOT));
        if ("STRING".equals(b) && STRINGISH.contains(a)) return tighter(p, aspect, b, a, "only a " + a.toLowerCase(Locale.ROOT) + " is now allowed");
        return new Change(p, aspect, b, a, Level.BREAKING, Level.BREAKING, "a different kind of value");
    }

    private static <N extends Number & Comparable<N>> void bound(List<Change> out, String p, String aspect, N b, N a, boolean upper) {
        if (Objects.equals(b, a)) return;
        String bs = b == null ? "none" : fmt(b), as = a == null ? "none" : fmt(a);
        boolean tighter = b == null || a != null && (upper ? a.compareTo(b) < 0 : a.compareTo(b) > 0);
        if (tighter) out.add(tighter(p, aspect, bs, as, aspect + " " + bs + " → " + as + ": fewer values are accepted"));
        else out.add(looser(p, aspect, bs, as, aspect + " " + bs + " → " + as + ": more values are possible"));
    }

    private static void text(List<Change> out, String p, String aspect, String b, String a, String unknown) {
        b = blank(b);
        a = blank(a);
        if (Objects.equals(b, a)) return;
        if (b == null) out.add(tighter(p, aspect, null, a, "a " + aspect + " now applies"));
        else if (a == null) out.add(looser(p, aspect, b, null, "the " + aspect + " no longer applies"));
        else out.add(new Change(p, aspect, b, a, Level.UNKNOWN, Level.UNKNOWN, unknown));
    }

    /** Fewer values accepted: breaks senders, never readers. */
    private static Change tighter(String p, String aspect, String b, String a, String why) {
        return new Change(p, aspect, b, a, Level.BREAKING, Level.COMPATIBLE, why + " (senders may be refused; readers are unaffected)");
    }

    /** More values possible: safe for senders, readers may meet values they don't handle. */
    private static Change looser(String p, String aspect, String b, String a, String why) {
        return new Change(p, aspect, b, a, Level.COMPATIBLE, Level.POTENTIALLY_BREAKING, why + " (senders are unaffected; readers may meet values they don't expect)");
    }

    static String describe(Prop p) {
        String t = p.ref() != null ? p.ref() : p.type() == null ? "?" : p.type().toLowerCase(Locale.ROOT);
        if (p.many()) t = "list of " + (p.ref() != null ? p.ref() : p.itemType() == null ? "?" : p.itemType().toLowerCase(Locale.ROOT));
        return t + (p.required() ? ", required" : "");
    }

    private static String fmt(Number n) {
        double d = n.doubleValue();
        return d == Math.rint(d) && !Double.isInfinite(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static String yes(boolean b) {
        return b ? "list" : "single";
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String text(JsonNode n, String k) {
        JsonNode v = n.get(k);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static Integer integer(JsonNode n, String k) {
        JsonNode v = n.get(k);
        return v == null || v.isNull() ? null : v.asInt();
    }

    private static Double number(JsonNode n, String k) {
        JsonNode v = n.get(k);
        return v == null || v.isNull() ? null : v.asDouble();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static Integer toInt(Object o) {
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? null : Integer.valueOf(o.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double toDouble(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        try {
            return o == null ? null : Double.valueOf(o.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
