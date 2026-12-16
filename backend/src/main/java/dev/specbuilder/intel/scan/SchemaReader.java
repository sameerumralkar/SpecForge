package dev.specbuilder.intel.scan;

import dev.specbuilder.intel.scan.Extraction.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/**
 * Reads JSON-Schema-style object definitions, as OpenAPI components, Swagger definitions and JSON Schema files write
 * them, into objects, fields and relationships. References ($ref) are kept as references by name, never expanded, so
 * recursive and circular structures are read once. Inline object properties become nested objects of their own
 * ("Customer.address"). Keywords it does not model (oneOf, anyOf, not, if/then/else, patternProperties, …) are kept
 * in the object's metadata and reported as unsupported constructs.
 */
final class SchemaReader {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_DEPTH = 25;
    private static final Set<String> NOT_MODELLED = Set.of("oneOf", "anyOf", "not", "if", "then", "else", "patternProperties",
            "dependentSchemas", "dependentRequired", "unevaluatedProperties", "propertyNames", "contains", "prefixItems");

    private final SourceFile file;
    private final Technology technology;
    private final String objectType;
    private final String keyPrefix;
    final Result result = new Result();

    SchemaReader(SourceFile file, Technology technology, String objectType, String keyPrefix) {
        this.file = file;
        this.technology = technology;
        this.objectType = objectType;
        this.keyPrefix = keyPrefix;
    }

    static final class Result {
        final List<ExtractedObject> objects = new ArrayList<>();
        final List<ExtractedRelationship> relationships = new ArrayList<>();
        final List<Unsupported> unsupported = new ArrayList<>();
    }

    /** Reads one named schema (and the inline objects inside it). */
    void read(String name, JsonNode schema, String pointer, String namespace, Map<String, Object> extraMetadata) {
        readObject(name, name, schema, pointer, namespace, null, extraMetadata, 0);
    }

    private void readObject(String name, String qualified, JsonNode schema, String pointer, String namespace, String enclosing,
                            Map<String, Object> extraMetadata, int depth) {
        if (depth > MAX_DEPTH) {
            result.unsupported.add(new Unsupported("nesting deeper than " + MAX_DEPTH, null, pointer));
            return;
        }
        String key = keyPrefix + qualified;
        Map<String, Object> metadata = new LinkedHashMap<>(extraMetadata == null ? Map.of() : extraMetadata);
        metadata.put("pointer", pointer);
        String parent = null;
        List<JsonNode> parts = new ArrayList<>();
        parts.add(schema);
        // allOf: a reference is what it extends; inline parts add their properties.
        if (schema.has("allOf")) {
            for (JsonNode part : schema.get("allOf")) {
                if (part.has("$ref")) {
                    String target = refName(part.get("$ref").asString());
                    if (parent == null) parent = target;
                    else result.relationships.add(new ExtractedRelationship(key, target, null, "INHERITS", null));
                } else {
                    parts.add(part);
                }
            }
            metadata.put("allOf", schema.get("allOf").size());
        }
        for (String k : NOT_MODELLED) {
            if (schema.has(k)) {
                metadata.put(k, JSON.writeValueAsString(schema.get(k)));
                result.unsupported.add(new Unsupported(k, line(name), qualified + " uses " + k + ": kept as written, not turned into fields"));
                if (k.equals("oneOf") || k.equals("anyOf")) {
                    for (JsonNode option : schema.get(k)) {
                        if (option.has("$ref")) {
                            result.relationships.add(new ExtractedRelationship(key, refName(option.get("$ref").asString()), null,
                                    k.equals("oneOf") ? "ONE_OF" : "ANY_OF", null));
                        }
                    }
                }
            }
        }
        if (schema.has("discriminator")) metadata.put("discriminator", JSON.writeValueAsString(schema.get("discriminator")));
        List<String> enumValues = strings(schema.get("enum"));
        if (!enumValues.isEmpty()) metadata.put("enumValues", enumValues);
        copy(schema, metadata, "type", "format", "deprecated", "readOnly", "writeOnly", "additionalProperties", "minProperties",
                "maxProperties", "example", "examples", "title", "$id");
        extensions(schema, metadata);
        if (parent != null) result.relationships.add(new ExtractedRelationship(key, parent, null, "INHERITS", null));
        if (enclosing != null) result.relationships.add(new ExtractedRelationship(key, keyPrefixless(enclosing), null, "NESTED_IN", null));

        Set<String> required = new LinkedHashSet<>();
        List<ExtractedField> fields = new ArrayList<>();
        for (JsonNode part : parts) required.addAll(strings(part.get("required")));
        int position = 0;
        for (JsonNode part : parts) {
            JsonNode properties = part.get("properties");
            if (properties == null || !properties.isObject()) continue;
            for (Map.Entry<String, JsonNode> p : properties.properties()) {
                fields.add(field(key, qualified, p.getKey(), p.getValue(), required.contains(p.getKey()), position++,
                        pointer + "/properties/" + p.getKey(), namespace, depth));
            }
        }
        String type = enumValues.isEmpty() ? objectType : objectType + "_ENUM";
        String description = text(schema, "description");
        if (description == null) description = text(schema, "title");
        result.objects.add(new ExtractedObject(key, name, qualified, type, technology, namespace, description, parent,
                enclosing, line(name), null, List.of(), metadata, Map.of(), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(schema),
                fields));
    }

    private ExtractedField field(String ownerKey, String ownerQualified, String name, JsonNode s, boolean required, int position,
                                 String pointer, String namespace, int depth) {
        Map<String, Object> constraints = new LinkedHashMap<>();
        Boolean nullable = null;
        JsonNode schema = s;
        String ref = null;
        NormalizedType normalized;
        NormalizedType item = null;
        String dataType;

        // OpenAPI 3.0 nullable, 3.1 / JSON Schema ["string", "null"].
        if (schema.has("nullable")) nullable = schema.get("nullable").asBoolean();
        String type = null;
        JsonNode typeNode = schema.get("type");
        if (typeNode != null && typeNode.isArray()) {
            for (JsonNode t : typeNode) {
                if (t.asString().equals("null")) nullable = true;
                else if (type == null) type = t.asString();
            }
        } else if (typeNode != null) {
            type = typeNode.asString();
        }
        // An allOf with one reference is the usual way to add a description to a reference.
        if (!schema.has("$ref") && schema.has("allOf") && schema.get("allOf").size() == 1 && schema.get("allOf").get(0).has("$ref")) {
            schema = schema.get("allOf").get(0);
        }
        String format = text(s, "format");
        if (schema.has("$ref")) {
            ref = refName(schema.get("$ref").asString());
            normalized = NormalizedType.OBJECT;
            dataType = "$ref " + schema.get("$ref").asString();
        } else if ("array".equals(type)) {
            JsonNode items = schema.get("items");
            dataType = "array";
            normalized = NormalizedType.ARRAY;
            if (items != null && items.has("$ref")) {
                ref = refName(items.get("$ref").asString());
                item = NormalizedType.OBJECT;
                dataType = "array of $ref " + items.get("$ref").asString();
            } else if (items != null && isInlineObject(items)) {
                ref = ownerQualified + "." + name + "[]";
                item = NormalizedType.OBJECT;
                readObject(Character.toUpperCase(name.charAt(0)) + name.substring(1) + "Item", ref, items, pointer + "/items", namespace,
                        ownerQualified, null, depth + 1);
            } else if (items != null) {
                item = scalar(text(items, "type"), text(items, "format"), !strings(items.get("enum")).isEmpty());
                dataType = "array of " + text(items, "type") + (text(items, "format") == null ? "" : " (" + text(items, "format") + ")");
                if (!strings(items.get("enum")).isEmpty()) constraints.put("itemEnum", strings(items.get("enum")));
            } else {
                item = NormalizedType.UNKNOWN;
            }
            copyInto(schema, constraints, "minItems", "maxItems", "uniqueItems");
        } else if (isInlineObject(schema)) {
            ref = ownerQualified + "." + name;
            normalized = NormalizedType.OBJECT;
            dataType = "object (inline)";
            readObject(Character.toUpperCase(name.charAt(0)) + name.substring(1), ref, schema, pointer, namespace, ownerQualified, null, depth + 1);
        } else if ("object".equals(type) && schema.has("additionalProperties")) {
            normalized = NormalizedType.MAP;
            dataType = "map";
            JsonNode values = schema.get("additionalProperties");
            if (values.isObject() && values.has("$ref")) {
                ref = refName(values.get("$ref").asString());
                item = NormalizedType.OBJECT;
            } else if (values.isObject()) {
                item = scalar(text(values, "type"), text(values, "format"), false);
            }
        } else {
            normalized = scalar(type, format, schema.has("enum"));
            dataType = (type == null ? "(no type)" : type) + (format == null ? "" : " (" + format + ")");
        }
        if (normalized == null) normalized = NormalizedType.UNKNOWN;
        Integer minLength = integer(s, "minLength"), maxLength = integer(s, "maxLength");
        copyInto(s, constraints, "pattern", "minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum", "multipleOf", "readOnly",
                "writeOnly", "deprecated", "example", "examples", "const");
        if (format != null) constraints.put("format", format);
        Integer precision = null, scale = null;
        if (s.has("multipleOf") && s.get("multipleOf").isNumber()) {
            String m = s.get("multipleOf").asString();
            if (m.contains(".")) scale = m.length() - m.indexOf('.') - 1;
        }
        for (String k : NOT_MODELLED) {
            if (s.has(k)) {
                constraints.put(k, JSON.writeValueAsString(s.get(k)));
                result.unsupported.add(new Unsupported(k, line(name), ownerQualified + "." + name + " uses " + k + ": kept as written"));
            }
        }
        List<String> annotations = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : s.properties()) {
            if (e.getKey().startsWith("x-")) annotations.add(e.getKey() + ": " + JSON.writeValueAsString(e.getValue()));
        }
        String defaultValue = s.has("default") ? (s.get("default").isString() ? s.get("default").asString() : JSON.writeValueAsString(s.get("default"))) : null;
        String description = text(s, "description");
        if (description == null) description = text(s, "title");
        return new ExtractedField(name, name, dataType, normalized, item, ref, minLength, maxLength, precision, scale, required, nullable,
                defaultValue, constraints, strings(s.get("enum")), description, annotations, line(name));
    }

    /** Relationships from the fields of the objects read (composition, arrays, maps). */
    void fieldRelationships() {
        for (ExtractedObject o : result.objects) {
            for (ExtractedField f : o.fields()) {
                if (f.refTypeName() == null) continue;
                String t = f.normalizedType() == NormalizedType.ARRAY ? "ARRAY_OF" : f.normalizedType() == NormalizedType.MAP ? "MAP_OF" : "COMPOSES";
                result.relationships.add(new ExtractedRelationship(o.key(), f.refTypeName(), f.name(), t,
                        t.equals("COMPOSES") ? "1" : "*"));
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static boolean isInlineObject(JsonNode s) {
        return !s.has("$ref") && s.has("properties") && s.get("properties").isObject();
    }

    static NormalizedType scalar(String type, String format, boolean isEnum) {
        if (type == null) return NormalizedType.UNKNOWN;
        if (isEnum && "string".equals(type)) return NormalizedType.ENUM;
        return switch (type) {
            case "string" -> switch (format == null ? "" : format) {
                case "date" -> NormalizedType.DATE;
                case "date-time" -> NormalizedType.DATE_TIME;
                case "time" -> NormalizedType.TIME;
                case "uuid" -> NormalizedType.UUID;
                case "byte", "binary", "base64" -> NormalizedType.BINARY;
                default -> NormalizedType.STRING;
            };
            case "integer" -> "int64".equals(format) ? NormalizedType.LONG : NormalizedType.INTEGER;
            case "number" -> "double".equals(format) || "float".equals(format) ? NormalizedType.NUMBER : NormalizedType.DECIMAL;
            case "boolean" -> NormalizedType.BOOLEAN;
            case "array" -> NormalizedType.ARRAY;
            case "object" -> NormalizedType.OBJECT;
            default -> NormalizedType.UNKNOWN;
        };
    }

    /** "#/components/schemas/Customer" → Customer; "customer.schema.json#/$defs/Address" → Address; "address.json" → address. */
    static String refName(String ref) {
        String r = ref;
        int hash = r.indexOf('#');
        String fragment = hash >= 0 ? r.substring(hash + 1) : "";
        if (!fragment.isEmpty() && !fragment.equals("/")) {
            return fragment.substring(fragment.lastIndexOf('/') + 1).replace("~1", "/").replace("~0", "~");
        }
        String file = hash >= 0 ? r.substring(0, hash) : r;
        file = file.substring(file.lastIndexOf('/') + 1);
        return file.replaceAll("(\\.schema)?\\.(json|ya?ml)$", "");
    }

    private String keyPrefixless(String qualified) {
        return qualified;
    }

    private Integer line(String name) {
        Integer l = file.lineOf("\"" + name + "\"");
        return l != null ? l : file.lineOf(" " + name + ":");
    }

    static String text(JsonNode n, String key) {
        JsonNode v = n == null ? null : n.get(key);
        return v == null || v.isNull() ? null : v.isString() ? v.asString() : v.toString();
    }

    private static Integer integer(JsonNode n, String key) {
        JsonNode v = n.get(key);
        return v != null && v.isNumber() ? v.asInt() : null;
    }

    static List<String> strings(JsonNode n) {
        List<String> out = new ArrayList<>();
        if (n != null && n.isArray()) for (JsonNode v : n) out.add(v.isString() ? v.asString() : v.toString());
        return out;
    }

    private static void copy(JsonNode from, Map<String, Object> to, String... keys) {
        for (String k : keys) {
            JsonNode v = from.get(k);
            if (v != null && !v.isNull()) to.put(k, v.isString() ? v.asString() : v.isBoolean() ? v.asBoolean() : v.isNumber() ? v.numberValue() : v.toString());
        }
    }

    private static void copyInto(JsonNode from, Map<String, Object> to, String... keys) {
        copy(from, to, keys);
    }

    private static void extensions(JsonNode schema, Map<String, Object> metadata) {
        for (Map.Entry<String, JsonNode> e : schema.properties()) {
            if (e.getKey().startsWith("x-")) metadata.put(e.getKey(), e.getValue().isString() ? e.getValue().asString() : e.getValue().toString());
        }
    }
}
