package dev.specbuilder.intel.scan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What a scanner found in one file: objects (each with its fields), relationships, and what it could not handle. */
public final class Extraction {

    private Extraction() {
    }

    /**
     * An object definition: a Java class, record or enum, an OpenAPI schema, a JSON Schema definition, …
     * {@code key} identifies it within its file (stable across scans); {@code metadata} keeps everything else the
     * source states (facts), and {@code inferred} what was concluded rather than read (e.g. a business domain from a
     * package name), so the two are never confused.
     */
    public record ExtractedObject(String key, String name, String qualifiedName, String objectType, Technology technology,
                                  String namespace, String description, String parentName, String enclosingName,
                                  Integer lineStart, Integer lineEnd, List<String> annotations, Map<String, Object> metadata,
                                  Map<String, Object> inferred, String definition, List<ExtractedField> fields) {
    }

    /**
     * A field (property, column, record component, …). {@code dataType} is as written in the source; {@code normalizedType}
     * its neutral equivalent. {@code nullable} is null when the source doesn't say. {@code constraints} are the
     * validation rules the source states (e.g. pattern, minimum, email), by name.
     */
    public record ExtractedField(String name, String serializedName, String dataType, NormalizedType normalizedType,
                                 NormalizedType itemType, String refTypeName, Integer lengthMin, Integer lengthMax,
                                 Integer precision, Integer scale, boolean required, Boolean nullable, String defaultValue,
                                 Map<String, Object> constraints, List<String> enumValues, String description,
                                 List<String> annotations, Integer line) {
    }

    /** INHERITS, COMPOSES (an object field), ARRAY_OF, MAP_OF, NESTED_IN (an inner type), ENUM_OF, REFERENCES (by id or foreign key). */
    public record ExtractedRelationship(String fromObjectKey, String toName, String viaField, String type, String cardinality) {
    }

    /** Something the scanner saw but does not extract (yet): reported, never silently dropped. */
    public record Unsupported(String construct, Integer line, String detail) {
    }

    /** Mutable collector used by scanners. */
    public static final class Result {
        public final List<ExtractedObject> objects = new ArrayList<>();
        public final List<ExtractedRelationship> relationships = new ArrayList<>();
        public final List<Unsupported> unsupported = new ArrayList<>();

        public static Map<String, Object> map() {
            return new LinkedHashMap<>();
        }
    }
}
