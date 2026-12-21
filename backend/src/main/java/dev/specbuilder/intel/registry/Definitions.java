package dev.specbuilder.intel.registry;

import dev.specbuilder.domain.FieldType;
import dev.specbuilder.intel.inventory.DiscoveredField;
import dev.specbuilder.validation.ValidationErrors;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * What canonical definitions say, how they are checked, compared and hashed, and how a discovered field becomes one.
 * Field types are the specification designer's own ({@link FieldType}), so canonical objects become project objects
 * as they are; objects hold canonical fields and relate to canonical objects instead of having object-typed fields.
 */
public final class Definitions {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");
    static final Set<String> CARDINALITIES = Set.of("1", "0..1", "0..*", "1..*");

    /** A canonical field's definition. {@code aliases}: other names it goes by in the source repositories. */
    public record FieldDef(FieldType type, FieldType itemType, String format, String description, String example, Integer minLength,
                           Integer maxLength, Double minimum, Double maximum, String pattern, List<String> enumValues, List<String> aliases) {

        public FieldDef {
            enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }

        /** The facts that make it what it is, by name, for comparing versions. */
        Map<String, Object> facts() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", type == null ? null : type.name());
            m.put("itemType", itemType == null ? null : itemType.name());
            m.put("format", format);
            m.put("description", description);
            m.put("example", example);
            m.put("minLength", minLength);
            m.put("maxLength", maxLength);
            m.put("minimum", minimum);
            m.put("maximum", maximum);
            m.put("pattern", pattern);
            m.put("enumValues", enumValues.isEmpty() ? null : String.join(", ", enumValues));
            m.put("aliases", aliases.isEmpty() ? null : String.join(", ", aliases));
            return m;
        }
    }

    /** A canonical object's own definition; its fields and relationships are rows of their own. */
    public record ObjectDef(String description, String example) {
    }

    private Definitions() {
    }

    // ------------------------------------------------------------------ checks

    static void checkName(ValidationErrors errors, String field, String name) {
        if (name == null || name.isBlank()) errors.add(field, "is required");
        else if (name.length() > 200) errors.add(field, "is longer than 200 characters");
        else if (!NAME.matcher(name).matches()) errors.add(field, "must start with a letter and hold only letters, digits and _");
    }

    static FieldDef check(FieldDef d, ValidationErrors errors, String at) {
        if (d == null) {
            errors.add(at, "is required");
            return null;
        }
        if (d.type() == null) errors.add(at + ".type", "is required");
        else if (d.type() == FieldType.OBJECT) errors.add(at + ".type", "an object is a canonical object: relate to one instead");
        else if (d.type() == FieldType.ARRAY) {
            if (d.itemType() == null) errors.add(at + ".itemType", "is required for a list");
            else if (!d.itemType().isScalar()) errors.add(at + ".itemType", "a list of objects is a relationship to a canonical object");
        } else if (d.itemType() != null) errors.add(at + ".itemType", "only for a list");
        if (d.minLength() != null && d.minLength() < 0) errors.add(at + ".minLength", "can't be negative");
        if (d.minLength() != null && d.maxLength() != null && d.minLength() > d.maxLength()) errors.add(at + ".maxLength", "is less than the minimum length");
        if (d.minimum() != null && d.maximum() != null && d.minimum() > d.maximum()) errors.add(at + ".maximum", "is less than the minimum");
        if (d.pattern() != null) {
            try {
                Pattern.compile(d.pattern());
            } catch (PatternSyntaxException e) {
                errors.add(at + ".pattern", "is not a valid regular expression");
            }
        }
        if (!d.enumValues().isEmpty() && d.type() != FieldType.STRING && d.itemType() != FieldType.STRING) {
            errors.add(at + ".enumValues", "only for text");
        }
        if (new HashSet<>(d.enumValues()).size() != d.enumValues().size()) errors.add(at + ".enumValues", "has a value twice");
        String desc = ValidationErrors.trimToNull(d.description());
        if (desc != null && desc.length() > 2000) errors.add(at + ".description", "is longer than 2000 characters");
        return new FieldDef(d.type(), d.itemType(), ValidationErrors.trimToNull(d.format()), desc, ValidationErrors.trimToNull(d.example()),
                d.minLength(), d.maxLength(), d.minimum(), d.maximum(), ValidationErrors.trimToNull(d.pattern()),
                d.enumValues().stream().map(String::trim).filter(s -> !s.isEmpty()).toList(),
                d.aliases().stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList());
    }

    // ------------------------------------------------------------------ storage

    static String write(Object o) {
        return JSON.writeValueAsString(o);
    }

    public static FieldDef field(CanonicalVersion v) {
        return JSON.readValue(v.getDefinition(), FieldDef.class);
    }

    public static ObjectDef object(CanonicalVersion v) {
        return JSON.readValue(v.getDefinition(), ObjectDef.class);
    }

    public static String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ comparing versions

    /** What changed from one field definition to another, one line per fact: "maxLength: 12 → 20". */
    static List<String> diff(Map<String, Object> before, Map<String, Object> after) {
        List<String> out = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String k : keys) {
            Object a = before.get(k), b = after.get(k);
            if (Objects.equals(a, b)) continue;
            out.add(k + ": " + (a == null ? "—" : a) + " → " + (b == null ? "—" : b));
        }
        return out;
    }

    // ------------------------------------------------------------------ from discovered fields

    /**
     * A canonical field definition read from a discovered field. Refused (with why) for what isn't a field: objects,
     * maps, lists of objects, and types not known.
     */
    @SuppressWarnings("unchecked")
    static FieldDef fromDiscovered(DiscoveredField f) {
        String t = f.getNormalizedType();
        FieldType type, item = null;
        String format = null;
        List<String> values = f.getEnumValues() == null ? List.of() : JSON.readValue(f.getEnumValues(), List.class);
        switch (t) {
            case "STRING", "INTEGER", "LONG", "DECIMAL", "NUMBER", "BOOLEAN", "DATE", "DATE_TIME", "UUID" -> type = FieldType.valueOf(t);
            case "TIME" -> { type = FieldType.STRING; format = "time"; }
            case "BINARY" -> { type = FieldType.STRING; format = "byte"; }
            case "ENUM" -> type = FieldType.STRING;
            case "ARRAY" -> {
                type = FieldType.ARRAY;
                String it = f.getItemType();
                if (it == null || Set.of("OBJECT", "ARRAY", "MAP", "UNKNOWN").contains(it)) {
                    throw new IllegalArgumentException(f.getName() + " is a list of " + (f.getRefTypeName() != null ? f.getRefTypeName()
                            : "objects") + ": model it as a relationship to a canonical object");
                }
                item = it.equals("ENUM") ? FieldType.STRING : it.equals("TIME") || it.equals("BINARY") ? FieldType.STRING : FieldType.valueOf(it);
            }
            case "OBJECT" -> throw new IllegalArgumentException(f.getName() + " holds " + (f.getRefTypeName() == null ? "an object"
                    : f.getRefTypeName()) + ": model it as a relationship to a canonical object");
            default -> throw new IllegalArgumentException(f.getName() + " has a type SpecForge can't standardize (" + t.toLowerCase(Locale.ROOT) + ")");
        }
        Map<String, Object> c = f.getConstraints() == null ? Map.of() : JSON.readValue(f.getConstraints(), Map.class);
        if (format == null && c.get("format") instanceof String s) format = s;
        return new FieldDef(type, item, format, f.getDescription(), c.get("example") == null ? null : String.valueOf(c.get("example")),
                f.getLengthMin(), f.getLengthMax(), number(c.get("minimum")), number(c.get("maximum")),
                c.get("pattern") instanceof String p ? p : null, values, List.of());
    }

    private static Double number(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        if (o instanceof String s) {
            try {
                return Double.valueOf(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
