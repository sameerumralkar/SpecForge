package dev.specbuilder.intel.scan;

import dev.specbuilder.intel.scan.Extraction.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/**
 * JSON Schema files (draft-04 to 2020-12): the schema itself, when it describes an object, and each of its definitions
 * ($defs, definitions). References to other files are kept by name, and resolve against the objects of the repository.
 */
@Component
public class JsonSchemaScanner implements RepositoryScanner<JsonNode> {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public String id() {
        return "json-schema";
    }

    @Override
    public Set<Technology> technologies() {
        return EnumSet.of(Technology.JSON_SCHEMA);
    }

    @Override
    public List<String> extracts() {
        return List.of("the root schema and every $defs / definitions entry that describes an object or an enum",
                "properties: type, format, required, nullable ([type, \"null\"]), length, pattern, range, enum, default, description",
                "allOf inheritance, $ref composition (in the file or another file), arrays, maps, oneOf/anyOf as recorded alternatives");
    }

    @Override
    public boolean supports(SourceFile file) {
        return file.technologies().contains(Technology.JSON_SCHEMA);
    }

    @Override
    public Discovery<JsonNode> discover(SourceFile file) throws ScanException {
        try {
            JsonNode root = JSON.readTree(file.content());
            if (root == null || !root.isObject()) throw new ScanException("the schema is not a JSON object", null);
            return new Discovery<>(file, root, new ArrayList<>());
        } catch (RuntimeException e) {
            throw new ScanException("not valid JSON: " + String.valueOf(e.getMessage()).lines().findFirst().orElse(""), e);
        }
    }

    private final Map<Discovery<JsonNode>, SchemaReader.Result> cache = Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public List<ExtractedObject> extractObjects(Discovery<JsonNode> d) {
        return cache.computeIfAbsent(d, this::read).objects;
    }

    @Override
    public List<ExtractedRelationship> extractRelationships(Discovery<JsonNode> d) {
        return cache.computeIfAbsent(d, this::read).relationships;
    }

    private SchemaReader.Result read(Discovery<JsonNode> d) {
        JsonNode root = d.parsed();
        SchemaReader reader = new SchemaReader(d.file(), Technology.JSON_SCHEMA, "JSON_SCHEMA", "");
        String namespace = SchemaReader.text(root, "$id");
        String rootName = rootName(d.file(), root);
        if (root.has("properties") || root.has("enum") || root.has("allOf")) {
            reader.read(rootName, root, "#", namespace, Map.of("draft", String.valueOf(SchemaReader.text(root, "$schema"))));
        }
        for (String defs : List.of("$defs", "definitions")) {
            JsonNode n = root.get(defs);
            if (n == null || !n.isObject()) continue;
            for (Map.Entry<String, JsonNode> e : n.properties()) {
                JsonNode s = e.getValue();
                if (s.has("properties") || s.has("enum") || s.has("allOf")) {
                    reader.read(e.getKey(), s, "#/" + defs + "/" + e.getKey(), namespace, Map.of());
                } else {
                    d.unsupported().add(new Unsupported("non-object definition", null,
                            defs + "/" + e.getKey() + " is a " + String.valueOf(SchemaReader.text(s, "type")) + " alias: kept only where it is used"));
                }
            }
        }
        reader.fieldRelationships();
        d.unsupported().addAll(reader.result.unsupported.stream().filter(u -> !d.unsupported().contains(u)).toList());
        return reader.result;
    }

    /** The schema's title (as a name), or the file name without .schema.json. */
    static String rootName(SourceFile file, JsonNode root) {
        String title = SchemaReader.text(root, "title");
        if (title != null && title.matches("[A-Za-z][A-Za-z0-9 _-]{0,99}")) {
            StringBuilder sb = new StringBuilder();
            for (String part : title.split("[ _-]+")) if (!part.isEmpty()) sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            return sb.toString();
        }
        String base = file.fileName().replaceAll("(\\.schema)?\\.json$", "");
        StringBuilder sb = new StringBuilder();
        for (String part : base.split("[._-]+")) if (!part.isEmpty()) sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        return sb.isEmpty() ? "Schema" : sb.toString();
    }
}
