package dev.specbuilder.intel.registry;

import dev.specbuilder.domain.FieldType;
import dev.specbuilder.intel.registry.CanonicalVersion.Status;
import dev.specbuilder.intel.registry.Definitions.FieldDef;
import dev.specbuilder.intel.registry.Definitions.ObjectDef;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.util.*;

/**
 * Resolves an approved canonical object version into everything it needs, standalone: its own fields with the field
 * versions it was approved with, an extended object's fields first, and every object it holds or refers to at its
 * pinned version. Only approved (or superseded) versions resolve, so nothing unapproved reaches a specification.
 */
@Component
@Transactional(readOnly = true)
public class Resolver {

    /** A property of a resolved object: a canonical field, or a relationship to another resolved object. */
    public record Property(String name, boolean required, String description, FieldDef field, UUID targetObjectId, String targetName,
                           boolean many, String relationship) {
    }

    public record ResolvedObject(UUID objectId, String name, int version, String description, String example, List<Property> properties) {
    }

    public record OpenApiView(String yaml, List<String> schemas) {
    }

    /** An object a resolved object needs, at the version it needs. */
    private record Needed(UUID objectId, int version) {
    }

    private static final YAMLMapper YAML = YAMLMapper.builder().build();

    private final CanonicalObjects objects;
    private final CanonicalFields fields;
    private final CanonicalVersions versions;
    private final CanonicalObjectFields members;
    private final CanonicalObjectRelationships relationships;

    public Resolver(CanonicalObjects objects, CanonicalFields fields, CanonicalVersions versions, CanonicalObjectFields members,
                    CanonicalObjectRelationships relationships) {
        this.objects = objects;
        this.fields = fields;
        this.versions = versions;
        this.members = members;
        this.relationships = relationships;
    }

    /** The object and every object it needs, by canonical object id, the asked-for one first. */
    public LinkedHashMap<UUID, ResolvedObject> resolve(UUID objectId, int version) {
        LinkedHashMap<UUID, ResolvedObject> out = new LinkedHashMap<>();
        Map<UUID, Integer> needed = new HashMap<>();
        visit(objectId, version, needed, out);
        return out;
    }

    private void visit(UUID objectId, int version, Map<UUID, Integer> needed, LinkedHashMap<UUID, ResolvedObject> out) {
        Integer have = needed.get(objectId);
        if (have != null) {
            if (have != version) {
                throw ValidationErrors.single("version", name(objectId) + " is needed at both v" + have + " and v" + version
                        + ": approve new versions of the objects that hold it so they agree");
            }
            return;
        }
        needed.put(objectId, version);
        CanonicalVersion v = approved(objectId, version);
        ObjectDef def = Definitions.object(v);
        List<Property> props = new ArrayList<>();
        List<Needed> next = new ArrayList<>();
        inherited(v, props, next, new HashSet<>(Set.of(objectId)));
        own(v, props, next);
        out.put(objectId, new ResolvedObject(objectId, v.getName(), version, def.description(), def.example(), props));
        for (Needed n : next) visit(n.objectId(), n.version(), needed, out);
    }

    /** An extended object's properties come first, as if declared here (so the result needs no inheritance). */
    private void inherited(CanonicalVersion v, List<Property> props, List<Needed> next, Set<UUID> seen) {
        for (CanonicalObjectRelationship r : relationships.findByObjectVersionIdOrderByPosition(v.getId())) {
            if (r.getType() != CanonicalObjectRelationship.Type.INHERITS) continue;
            if (!seen.add(r.getTargetObjectId())) throw ValidationErrors.single("relationships", "objects extend each other in a circle");
            CanonicalVersion parent = approved(r.getTargetObjectId(), pinned(r.getTargetVersion(), r.getTargetObjectId()));
            inherited(parent, props, next, seen);
            own(parent, props, next);
        }
    }

    private void own(CanonicalVersion v, List<Property> props, List<Needed> next) {
        List<Object[]> ordered = new ArrayList<>();
        for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) ordered.add(new Object[]{m.getPosition(), m});
        for (CanonicalObjectRelationship r : relationships.findByObjectVersionIdOrderByPosition(v.getId())) ordered.add(new Object[]{r.getPosition(), r});
        ordered.sort(Comparator.comparingInt(o -> (int) o[0]));
        Set<String> names = new HashSet<>();
        props.forEach(p -> names.add(p.name().toLowerCase(Locale.ROOT)));
        for (Object[] o : ordered) {
            if (o[1] instanceof CanonicalObjectField m) {
                CanonicalField f = fields.findById(m.getCanonicalFieldId()).orElseThrow(() -> new NotFoundException("canonical field", m.getCanonicalFieldId()));
                CanonicalVersion fv = approved(f.getId(), pinned(m.getFieldVersion(), f.getId()));
                FieldDef d = Definitions.field(fv);
                add(props, names, new Property(m.getPropertyName(), m.isRequired(), m.getDescription() != null ? m.getDescription() : d.description(),
                        d, null, null, false, null), v);
            } else if (o[1] instanceof CanonicalObjectRelationship r && r.getType() != CanonicalObjectRelationship.Type.INHERITS) {
                int tv = pinned(r.getTargetVersion(), r.getTargetObjectId());
                add(props, names, new Property(r.getPropertyName(), r.isRequired(), r.getDescription(), null, r.getTargetObjectId(),
                        name(r.getTargetObjectId()), r.many(), r.getType().name()), v);
                next.add(new Needed(r.getTargetObjectId(), tv));
            }
        }
    }

    private static void add(List<Property> props, Set<String> names, Property p, CanonicalVersion v) {
        if (!names.add(p.name().toLowerCase(Locale.ROOT))) {
            throw ValidationErrors.single("members", v.getName() + " v" + v.getVersion() + " and the object it extends both have " + p.name());
        }
        props.add(p);
    }

    private int pinned(Integer pinned, UUID subjectId) {
        if (pinned != null) return pinned;
        throw ValidationErrors.single("version", "refers to " + name(subjectId) + " without an approved version");
    }

    private CanonicalVersion approved(UUID subjectId, int version) {
        CanonicalVersion v = versions.findBySubjectIdAndVersion(subjectId, version)
                .orElseThrow(() -> new NotFoundException("Version " + version + " of " + name(subjectId) + " not found"));
        if (v.getStatus() != Status.APPROVED && v.getStatus() != Status.SUPERSEDED) {
            throw ValidationErrors.single("version", v.getName() + " v" + version + " isn't approved: only approved versions can be used");
        }
        return v;
    }

    private String name(UUID id) {
        return objects.findById(id).map(CanonicalObject::getName).or(() -> fields.findById(id).map(CanonicalField::getName)).orElse(String.valueOf(id));
    }

    // ------------------------------------------------------------------ OpenAPI

    /** The object as standalone OpenAPI 3 component schemas: it and every object it needs, referring only to each other. */
    public OpenApiView openApi(UUID objectId, int version) {
        LinkedHashMap<UUID, ResolvedObject> all = resolve(objectId, version);
        Map<String, Object> schemas = new LinkedHashMap<>();
        for (ResolvedObject o : all.values()) schemas.put(o.name(), schema(o));
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("components", Map.of("schemas", schemas));
        return new OpenApiView(YAML.writeValueAsString(doc), new ArrayList<>(schemas.keySet()));
    }

    static Map<String, Object> schema(ResolvedObject o) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", "object");
        if (o.description() != null) s.put("description", o.description());
        List<String> required = o.properties().stream().filter(Property::required).map(Property::name).toList();
        if (!required.isEmpty()) s.put("required", required);
        Map<String, Object> props = new LinkedHashMap<>();
        for (Property p : o.properties()) {
            Map<String, Object> ps;
            if (p.field() != null) ps = scalar(p.field());
            else {
                Map<String, Object> ref = Map.of("$ref", "#/components/schemas/" + p.targetName());
                ps = new LinkedHashMap<>();
                if (p.many()) {
                    ps.put("type", "array");
                    ps.put("items", ref);
                } else ps.putAll(ref);
            }
            if (p.description() != null && !ps.containsKey("$ref")) ps.put("description", p.description());
            props.put(p.name(), ps);
        }
        s.put("properties", props);
        s.put("x-canonical", Map.of("object", o.name(), "version", o.version()));
        return s;
    }

    private static Map<String, Object> scalar(FieldDef d) {
        Map<String, Object> s = new LinkedHashMap<>();
        if (d.type() == FieldType.ARRAY) {
            s.put("type", "array");
            Map<String, Object> items = new LinkedHashMap<>(typeOf(d.itemType()));
            if (!d.enumValues().isEmpty()) items.put("enum", d.enumValues());
            s.put("items", items);
        } else {
            s.putAll(typeOf(d.type()));
            if (!d.enumValues().isEmpty()) s.put("enum", d.enumValues());
        }
        if (d.format() != null) s.put("format", d.format());
        if (d.minLength() != null) s.put("minLength", d.minLength());
        if (d.maxLength() != null) s.put("maxLength", d.maxLength());
        if (d.minimum() != null) s.put("minimum", d.minimum());
        if (d.maximum() != null) s.put("maximum", d.maximum());
        if (d.pattern() != null) s.put("pattern", d.pattern());
        if (d.example() != null) s.put("example", d.example());
        return s;
    }

    private static Map<String, Object> typeOf(FieldType t) {
        return switch (t) {
            case STRING -> Map.of("type", "string");
            case INTEGER -> Map.of("type", "integer", "format", "int32");
            case LONG -> Map.of("type", "integer", "format", "int64");
            case NUMBER -> Map.of("type", "number");
            case DECIMAL -> Map.of("type", "number", "format", "decimal");
            case BOOLEAN -> Map.of("type", "boolean");
            case DATE -> Map.of("type", "string", "format", "date");
            case DATE_TIME -> Map.of("type", "string", "format", "date-time");
            case UUID -> Map.of("type", "string", "format", "uuid");
            case OBJECT, ARRAY -> Map.of("type", "object");
        };
    }
}
