package dev.specbuilder.intel.scan;

import dev.specbuilder.intel.scan.Extraction.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.util.*;

/**
 * OpenAPI 3.x and Swagger 2.0 documents (YAML or JSON): every component schema (Swagger: definition), and request and
 * response bodies defined inline in an operation. Each object also records the operations that use it, and whether as
 * a request or a response. The document is read as data; nothing in it is fetched or run (external $refs are kept as
 * references).
 */
@Component
public class OpenApiScanner implements RepositoryScanner<JsonNode> {

    private static final YAMLMapper YAML = YAMLMapper.builder().build();
    private static final List<String> METHODS = List.of("get", "put", "post", "delete", "options", "head", "patch", "trace");

    @Override
    public String id() {
        return "openapi";
    }

    @Override
    public Set<Technology> technologies() {
        return EnumSet.of(Technology.OPENAPI, Technology.SWAGGER);
    }

    @Override
    public List<String> extracts() {
        return List.of("component schemas (OpenAPI 3) and definitions (Swagger 2), inline objects, enums",
                "properties: type, format, required, nullable, length, pattern, range, enum, default, description, x- extensions",
                "allOf inheritance, $ref composition, arrays, maps, and which operations use each schema (request or response)");
    }

    @Override
    public boolean supports(SourceFile file) {
        return file.technologies().contains(Technology.OPENAPI) || file.technologies().contains(Technology.SWAGGER);
    }

    @Override
    public Discovery<JsonNode> discover(SourceFile file) throws ScanException {
        JsonNode root;
        try {
            root = YAML.readTree(file.content());
        } catch (RuntimeException e) {
            throw new ScanException("not valid YAML or JSON: " + e.getMessage().lines().findFirst().orElse(""), e);
        }
        if (root == null || !root.isObject() || !(root.has("openapi") || root.has("swagger"))) {
            throw new ScanException("no openapi or swagger version at the top", null);
        }
        return new Discovery<>(file, root, new ArrayList<>());
    }

    @Override
    public List<ExtractedObject> extractObjects(Discovery<JsonNode> d) {
        return read(d).objects;
    }

    @Override
    public List<ExtractedRelationship> extractRelationships(Discovery<JsonNode> d) {
        return read(d).relationships;
    }

    private final Map<Discovery<JsonNode>, SchemaReader.Result> cache = Collections.synchronizedMap(new WeakHashMap<>());

    private SchemaReader.Result read(Discovery<JsonNode> d) {
        return cache.computeIfAbsent(d, this::readNow);
    }

    private SchemaReader.Result readNow(Discovery<JsonNode> d) {
        JsonNode root = d.parsed();
        boolean swagger = root.has("swagger");
        Technology tech = swagger ? Technology.SWAGGER : Technology.OPENAPI;
        String namespace = SchemaReader.text(root.get("info"), "title");
        if (namespace != null && SchemaReader.text(root.get("info"), "version") != null) {
            namespace += " " + SchemaReader.text(root.get("info"), "version");
        }
        JsonNode schemas = swagger ? root.get("definitions") : root.path("components").get("schemas");
        Map<String, List<String>> usage = usage(root, swagger);
        SchemaReader reader = new SchemaReader(d.file(), tech, "OPENAPI_SCHEMA", "");
        if (schemas != null && schemas.isObject()) {
            for (Map.Entry<String, JsonNode> e : schemas.properties()) {
                Map<String, Object> extra = new LinkedHashMap<>();
                if (usage.containsKey(e.getKey())) extra.put("apiUsage", usage.get(e.getKey()));
                reader.read(e.getKey(), e.getValue(), swagger ? "#/definitions/" + e.getKey() : "#/components/schemas/" + e.getKey(),
                        namespace, extra);
            }
        }
        inlineBodies(root, swagger, reader, namespace);
        reader.fieldRelationships();
        d.unsupported().addAll(reader.result.unsupported.stream().filter(u -> !d.unsupported().contains(u)).toList());
        return reader.result;
    }

    /** Schema name → the operations that use it: "POST /customers (request)", "GET /customers/{id} (response 200)". */
    private static Map<String, List<String>> usage(JsonNode root, boolean swagger) {
        Map<String, List<String>> out = new TreeMap<>();
        JsonNode paths = root.get("paths");
        if (paths == null || !paths.isObject()) return out;
        for (Map.Entry<String, JsonNode> p : paths.properties()) {
            for (String m : METHODS) {
                JsonNode op = p.getValue().get(m);
                if (op == null) continue;
                String where = m.toUpperCase(Locale.ROOT) + " " + p.getKey();
                for (Map.Entry<String, JsonNode> body : bodies(op, swagger).entrySet()) {
                    String name = referenced(body.getValue());
                    if (name != null) out.computeIfAbsent(name, k -> new ArrayList<>()).add(where + " (" + body.getKey() + ")");
                }
            }
        }
        return out;
    }

    /** The request and response body schemas of an operation, by "request" / "response 200". */
    private static Map<String, JsonNode> bodies(JsonNode op, boolean swagger) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        if (swagger) {
            for (JsonNode param : op.path("parameters")) {
                if ("body".equals(SchemaReader.text(param, "in")) && param.has("schema")) out.put("request", param.get("schema"));
            }
            for (Map.Entry<String, JsonNode> r : op.path("responses").properties()) {
                if (r.getValue().has("schema")) out.put("response " + r.getKey(), r.getValue().get("schema"));
            }
        } else {
            for (Map.Entry<String, JsonNode> c : op.path("requestBody").path("content").properties()) {
                if (c.getValue().has("schema")) {
                    out.put("request", c.getValue().get("schema"));
                    break;
                }
            }
            for (Map.Entry<String, JsonNode> r : op.path("responses").properties()) {
                for (Map.Entry<String, JsonNode> c : r.getValue().path("content").properties()) {
                    if (c.getValue().has("schema")) {
                        out.put("response " + r.getKey(), c.getValue().get("schema"));
                        break;
                    }
                }
            }
        }
        return out;
    }

    private static String referenced(JsonNode schema) {
        if (schema.has("$ref")) return SchemaReader.refName(schema.get("$ref").asString());
        if (schema.has("items") && schema.get("items").has("$ref")) return SchemaReader.refName(schema.get("items").get("$ref").asString());
        return null;
    }

    /** Request and response bodies written inline in an operation become objects of their own. */
    private static void inlineBodies(JsonNode root, boolean swagger, SchemaReader reader, String namespace) {
        JsonNode paths = root.get("paths");
        if (paths == null || !paths.isObject()) return;
        for (Map.Entry<String, JsonNode> p : paths.properties()) {
            for (String m : METHODS) {
                JsonNode op = p.getValue().get(m);
                if (op == null) continue;
                String base = op.has("operationId") ? op.get("operationId").asString()
                        : m + p.getKey().replaceAll("[^A-Za-z0-9]+", "_");
                base = Character.toUpperCase(base.charAt(0)) + base.substring(1);
                for (Map.Entry<String, JsonNode> body : bodies(op, swagger).entrySet()) {
                    JsonNode schema = body.getValue();
                    if (schema.has("properties") && !schema.has("$ref")) {
                        String suffix = body.getKey().equals("request") ? "Request" : "Response" + body.getKey().substring(9);
                        String where = m.toUpperCase(Locale.ROOT) + " " + p.getKey() + " (" + body.getKey() + ")";
                        reader.read(base + suffix, schema, "#/paths/" + p.getKey().replace("/", "~1") + "/" + m, namespace,
                                Map.of("inlineIn", where, "apiUsage", List.of(where)));
                    }
                }
            }
        }
    }
}
