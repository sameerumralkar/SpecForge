package dev.specbuilder.intel.inventory;

import dev.specbuilder.intel.scan.Extraction.ExtractedField;
import dev.specbuilder.intel.scan.Extraction.ExtractedObject;
import dev.specbuilder.intel.scan.Extraction.ExtractedRelationship;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Brings the discovered inventory of one file in line with what the scanners extracted from it, recording every
 * difference as a {@link DiscoveredChange} (with the definition before and after). Content that hasn't changed records
 * nothing, so a scan can be repeated any number of times with the same result. Each file is its own transaction: a
 * failure or a cancellation leaves the files already done intact.
 */
@Service
public class InventoryReconciler {

    static final JsonMapper JSON = JsonMapper.builder().build();

    /** What one file changed. */
    public static final class Counts {
        public int objects, fields, objectsAdded, objectsChanged, objectsRemoved, fieldsAdded, fieldsChanged, fieldsRemoved;

        public void add(Counts c) {
            objects += c.objects;
            fields += c.fields;
            objectsAdded += c.objectsAdded;
            objectsChanged += c.objectsChanged;
            objectsRemoved += c.objectsRemoved;
            fieldsAdded += c.fieldsAdded;
            fieldsChanged += c.fieldsChanged;
            fieldsRemoved += c.fieldsRemoved;
        }
    }

    /** The repository's own facts the objects take: its configured business domain. */
    public record Context(UUID repositoryId, UUID scanId, String commitId, String configuredDomain) {
    }

    private final DiscoveredObjects objects;
    private final DiscoveredFields fields;
    private final DiscoveredRelationships relationships;
    private final DiscoveredChanges changes;

    public InventoryReconciler(DiscoveredObjects objects, DiscoveredFields fields, DiscoveredRelationships relationships,
                               DiscoveredChanges changes) {
        this.objects = objects;
        this.fields = fields;
        this.relationships = relationships;
        this.changes = changes;
    }

    /** The objects of the file at {@code path} are now {@code extracted} (empty: the file is gone or holds none). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Counts reconcile(Context ctx, UUID artifactId, String path, List<ExtractedObject> extracted, List<ExtractedRelationship> rels) {
        Counts counts = new Counts();
        Map<String, DiscoveredObject> existing = new HashMap<>();
        for (DiscoveredObject o : objects.findByArtifactId(artifactId)) existing.put(o.getObjectKey(), o);
        Map<String, DiscoveredObject> byLocalKey = new HashMap<>();
        Set<String> seen = new HashSet<>();

        for (ExtractedObject x : extracted) {
            String key = path + "#" + x.key();
            if (!seen.add(key)) continue; // the same object twice in one file: keep the first
            counts.objects++;
            Map<String, Object> state = objectState(x, ctx.configuredDomain());
            String hash = sha(state);
            DiscoveredObject o = existing.get(key);
            if (o == null) {
                o = new DiscoveredObject(ctx.repositoryId(), artifactId, key, ctx.scanId());
                apply(o, x, state, hash, ctx);
                objects.save(o);
                change(ctx, DiscoveredChange.Subject.OBJECT, o.getId(), o.getId(), DiscoveredChange.Type.ADDED,
                        "New " + label(x.objectType()) + " " + x.name(), null, state);
                counts.objectsAdded++;
            } else if (o.getRemovedInScanId() != null) {
                Map<String, Object> before = stateOf(o);
                apply(o, x, state, hash, ctx);
                o.setRemovedInScanId(null);
                o.setChangedScanId(ctx.scanId());
                change(ctx, DiscoveredChange.Subject.OBJECT, o.getId(), o.getId(), DiscoveredChange.Type.ADDED,
                        x.name() + " is back", before, state);
                counts.objectsAdded++;
            } else if (!hash.equals(o.getContentHash())) {
                Map<String, Object> before = stateOf(o);
                apply(o, x, state, hash, ctx);
                o.setChangedScanId(ctx.scanId());
                change(ctx, DiscoveredChange.Subject.OBJECT, o.getId(), o.getId(), DiscoveredChange.Type.CHANGED,
                        x.name() + ": " + diff(before, state), before, state);
                counts.objectsChanged++;
            } else {
                // Same definition: only where it is may have moved.
                o.setLineStart(x.lineStart());
                o.setLineEnd(x.lineEnd());
                o.setSourceCommit(ctx.commitId());
                o.setDefinition(x.definition());
            }
            byLocalKey.put(x.key(), o);
            Counts f = reconcileFields(ctx, o, x.fields());
            counts.fields += f.fields;
            counts.fieldsAdded += f.fieldsAdded;
            counts.fieldsChanged += f.fieldsChanged;
            counts.fieldsRemoved += f.fieldsRemoved;
            if ((f.fieldsAdded + f.fieldsChanged + f.fieldsRemoved) > 0 && hash.equals(o.getContentHash())
                    && !o.getChangedScanId().equals(ctx.scanId())) {
                o.setChangedScanId(ctx.scanId());
                counts.objectsChanged++;
            }
        }
        // Objects no longer in the file.
        for (DiscoveredObject o : existing.values()) {
            if (seen.contains(o.getObjectKey()) || o.getRemovedInScanId() != null) continue;
            o.setRemovedInScanId(ctx.scanId());
            change(ctx, DiscoveredChange.Subject.OBJECT, o.getId(), o.getId(), DiscoveredChange.Type.REMOVED,
                    o.getName() + " is no longer defined in " + path, stateOf(o), null);
            counts.objectsRemoved++;
            for (DiscoveredField f : fields.findByObjectIdOrderByPosition(o.getId())) {
                if (f.getRemovedInScanId() != null) continue;
                f.setRemovedInScanId(ctx.scanId());
                change(ctx, DiscoveredChange.Subject.FIELD, f.getId(), o.getId(), DiscoveredChange.Type.REMOVED,
                        o.getName() + "." + f.getName() + " removed with its object", fieldStateOf(f), null);
                counts.fieldsRemoved++;
            }
        }
        reconcileRelationships(ctx, existing.values(), byLocalKey, rels);
        return counts;
    }

    private Counts reconcileFields(Context ctx, DiscoveredObject o, List<ExtractedField> extracted) {
        Counts counts = new Counts();
        Map<String, DiscoveredField> existing = new HashMap<>();
        for (DiscoveredField f : fields.findByObjectIdOrderByPosition(o.getId())) existing.put(f.getName(), f);
        Set<String> seen = new HashSet<>();
        int position = 0;
        for (ExtractedField x : extracted) {
            if (!seen.add(x.name())) continue;
            counts.fields++;
            Map<String, Object> state = fieldState(x);
            String hash = sha(state);
            DiscoveredField f = existing.get(x.name());
            if (f == null) {
                f = new DiscoveredField(o.getId(), ctx.repositoryId(), x.name(), ctx.scanId());
                apply(f, x, hash, position);
                fields.save(f);
                change(ctx, DiscoveredChange.Subject.FIELD, f.getId(), o.getId(), DiscoveredChange.Type.ADDED,
                        "New field " + o.getName() + "." + x.name() + " (" + x.dataType() + ")", null, state);
                counts.fieldsAdded++;
            } else if (f.getRemovedInScanId() != null) {
                Map<String, Object> before = fieldStateOf(f);
                apply(f, x, hash, position);
                f.setRemovedInScanId(null);
                f.setChangedScanId(ctx.scanId());
                change(ctx, DiscoveredChange.Subject.FIELD, f.getId(), o.getId(), DiscoveredChange.Type.ADDED,
                        o.getName() + "." + x.name() + " is back", before, state);
                counts.fieldsAdded++;
            } else if (!hash.equals(f.getContentHash())) {
                Map<String, Object> before = fieldStateOf(f);
                apply(f, x, hash, position);
                f.setChangedScanId(ctx.scanId());
                change(ctx, DiscoveredChange.Subject.FIELD, f.getId(), o.getId(), DiscoveredChange.Type.CHANGED,
                        o.getName() + "." + x.name() + ": " + diff(before, state), before, state);
                counts.fieldsChanged++;
            } else {
                f.setPosition(position);
                f.setLineNumber(x.line());
            }
            position++;
        }
        for (DiscoveredField f : existing.values()) {
            if (seen.contains(f.getName()) || f.getRemovedInScanId() != null) continue;
            f.setRemovedInScanId(ctx.scanId());
            change(ctx, DiscoveredChange.Subject.FIELD, f.getId(), o.getId(), DiscoveredChange.Type.REMOVED,
                    o.getName() + "." + f.getName() + " removed", fieldStateOf(f), null);
            counts.fieldsRemoved++;
        }
        return counts;
    }

    private void reconcileRelationships(Context ctx, Collection<DiscoveredObject> previous, Map<String, DiscoveredObject> byLocalKey,
                                        List<ExtractedRelationship> rels) {
        Set<UUID> objectIds = new HashSet<>();
        previous.forEach(o -> objectIds.add(o.getId()));
        byLocalKey.values().forEach(o -> objectIds.add(o.getId()));
        Map<String, DiscoveredRelationship> existing = new HashMap<>();
        if (!objectIds.isEmpty()) for (DiscoveredRelationship r : relationships.findByFromObjectIdIn(objectIds)) existing.put(r.getKey(), r);
        Set<String> seen = new HashSet<>();
        for (ExtractedRelationship x : rels) {
            DiscoveredObject from = byLocalKey.get(x.fromObjectKey());
            if (from == null) continue;
            String key = from.getId() + "|" + x.type() + "|" + x.toName() + "|" + (x.viaField() == null ? "" : x.viaField());
            if (!seen.add(key)) continue;
            DiscoveredRelationship r = existing.get(key);
            if (r == null) {
                r = new DiscoveredRelationship(ctx.repositoryId(), from.getId(), x.toName(), x.viaField(), x.type(), x.cardinality(), key, ctx.scanId());
                relationships.save(r);
                if (!from.getFirstScanId().equals(ctx.scanId())) {
                    change(ctx, DiscoveredChange.Subject.RELATIONSHIP, r.getId(), from.getId(), DiscoveredChange.Type.ADDED,
                            from.getName() + " " + x.type().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + x.toName(), null, relState(r));
                }
            } else if (r.getRemovedInScanId() != null) {
                r.setRemovedInScanId(null);
                change(ctx, DiscoveredChange.Subject.RELATIONSHIP, r.getId(), from.getId(), DiscoveredChange.Type.ADDED,
                        from.getName() + " " + x.type().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + x.toName() + " again", null, relState(r));
            }
        }
        for (DiscoveredRelationship r : existing.values()) {
            if (seen.contains(r.getKey()) || r.getRemovedInScanId() != null) continue;
            r.setRemovedInScanId(ctx.scanId());
            change(ctx, DiscoveredChange.Subject.RELATIONSHIP, r.getId(), r.getFromObjectId(), DiscoveredChange.Type.REMOVED,
                    r.getType().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + r.getToName() + " removed", relState(r), null);
        }
    }

    // ------------------------------------------------------------------ state

    /** What an object's definition is, apart from where it is (lines move without the object changing). */
    static Map<String, Object> objectState(ExtractedObject x, String configuredDomain) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("name", x.name());
        s.put("qualifiedName", x.qualifiedName());
        s.put("objectType", x.objectType());
        s.put("technology", x.technology().name());
        s.put("namespace", x.namespace());
        s.put("description", x.description());
        s.put("parentName", x.parentName());
        s.put("enclosingName", x.enclosingName());
        s.put("annotations", x.annotations());
        s.put("metadata", x.metadata());
        s.put("inferred", x.inferred());
        String[] domain = domain(x, configuredDomain);
        s.put("businessDomain", domain[0]);
        s.put("domainSource", domain[1]);
        return s;
    }

    /** CONFIGURED (the repository's), DECLARED (x-business-domain in the source), or INFERRED (from the package). */
    private static String[] domain(ExtractedObject x, String configured) {
        if (configured != null && !configured.isBlank()) return new String[]{configured, "CONFIGURED"};
        Object declared = x.metadata().get("x-business-domain");
        if (declared != null) return new String[]{declared.toString(), "DECLARED"};
        Object inferred = x.inferred().get("businessDomain");
        if (inferred instanceof Map<?, ?> m && m.get("value") != null) return new String[]{m.get("value").toString(), "INFERRED"};
        return new String[]{null, null};
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> stateOf(DiscoveredObject o) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("name", o.getName());
        s.put("qualifiedName", o.getQualifiedName());
        s.put("objectType", o.getObjectType());
        s.put("technology", o.getTechnology());
        s.put("namespace", o.getNamespace());
        s.put("description", o.getDescription());
        s.put("parentName", o.getParentName());
        s.put("enclosingName", o.getEnclosingName());
        s.put("annotations", o.getAnnotations() == null ? List.of() : JSON.readValue(o.getAnnotations(), List.class));
        Map<String, Object> meta = o.getMetadata() == null ? Map.of() : JSON.readValue(o.getMetadata(), Map.class);
        s.put("metadata", meta.getOrDefault("facts", Map.of()));
        s.put("inferred", meta.getOrDefault("inferred", Map.of()));
        s.put("businessDomain", o.getBusinessDomain());
        s.put("domainSource", o.getDomainSource());
        return s;
    }

    private static void apply(DiscoveredObject o, ExtractedObject x, Map<String, Object> state, String hash, Context ctx) {
        o.setName(x.name());
        o.setQualifiedName(x.qualifiedName());
        o.setObjectType(x.objectType());
        o.setTechnology(x.technology().name());
        o.setNamespace(x.namespace());
        o.setDescription(x.description());
        o.setParentName(x.parentName());
        o.setEnclosingName(x.enclosingName());
        o.setLineStart(x.lineStart());
        o.setLineEnd(x.lineEnd());
        o.setSourceCommit(ctx.commitId());
        o.setAnnotations(JSON.writeValueAsString(x.annotations()));
        o.setMetadata(JSON.writeValueAsString(Map.of("facts", x.metadata(), "inferred", x.inferred())));
        o.setDefinition(x.definition());
        o.setBusinessDomain((String) state.get("businessDomain"));
        o.setDomainSource((String) state.get("domainSource"));
        o.setContentHash(hash);
    }

    static Map<String, Object> fieldState(ExtractedField x) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("name", x.name());
        s.put("serializedName", x.serializedName());
        s.put("dataType", x.dataType());
        s.put("normalizedType", x.normalizedType().name());
        s.put("itemType", x.itemType() == null ? null : x.itemType().name());
        s.put("refTypeName", x.refTypeName());
        s.put("lengthMin", x.lengthMin());
        s.put("lengthMax", x.lengthMax());
        s.put("precision", x.precision());
        s.put("scale", x.scale());
        s.put("required", x.required());
        s.put("nullable", x.nullable());
        s.put("defaultValue", x.defaultValue());
        s.put("constraints", x.constraints());
        s.put("enumValues", x.enumValues());
        s.put("description", x.description());
        s.put("annotations", x.annotations());
        return s;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> fieldStateOf(DiscoveredField f) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("name", f.getName());
        s.put("serializedName", f.getSerializedName());
        s.put("dataType", f.getDataType());
        s.put("normalizedType", f.getNormalizedType());
        s.put("itemType", f.getItemType());
        s.put("refTypeName", f.getRefTypeName());
        s.put("lengthMin", f.getLengthMin());
        s.put("lengthMax", f.getLengthMax());
        s.put("precision", f.getPrecision());
        s.put("scale", f.getScale());
        s.put("required", f.isRequired());
        s.put("nullable", f.getNullable());
        s.put("defaultValue", f.getDefaultValue());
        s.put("constraints", f.getConstraints() == null ? Map.of() : JSON.readValue(f.getConstraints(), Map.class));
        s.put("enumValues", f.getEnumValues() == null ? List.of() : JSON.readValue(f.getEnumValues(), List.class));
        s.put("description", f.getDescription());
        s.put("annotations", f.getAnnotations() == null ? List.of() : JSON.readValue(f.getAnnotations(), List.class));
        return s;
    }

    private static void apply(DiscoveredField f, ExtractedField x, String hash, int position) {
        f.setSerializedName(x.serializedName());
        f.setPosition(position);
        f.setDataType(x.dataType());
        f.setNormalizedType(x.normalizedType().name());
        f.setItemType(x.itemType() == null ? null : x.itemType().name());
        f.setRefTypeName(x.refTypeName());
        f.setLengthMin(x.lengthMin());
        f.setLengthMax(x.lengthMax());
        f.setPrecision(x.precision());
        f.setScale(x.scale());
        f.setRequired(x.required());
        f.setNullable(x.nullable());
        f.setDefaultValue(x.defaultValue());
        f.setConstraints(x.constraints().isEmpty() ? null : JSON.writeValueAsString(x.constraints()));
        f.setEnumValues(x.enumValues().isEmpty() ? null : JSON.writeValueAsString(x.enumValues()));
        f.setDescription(x.description());
        f.setAnnotations(x.annotations().isEmpty() ? null : JSON.writeValueAsString(x.annotations()));
        f.setLineNumber(x.line());
        f.setContentHash(hash);
    }

    private static Map<String, Object> relState(DiscoveredRelationship r) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", r.getType());
        s.put("toName", r.getToName());
        s.put("viaField", r.getViaFieldName());
        s.put("cardinality", r.getCardinality());
        return s;
    }

    /** "type string → integer; lengthMax 12 → 20". */
    static String diff(Map<String, Object> before, Map<String, Object> after) {
        List<String> parts = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>(after.keySet());
        keys.addAll(before.keySet());
        for (String k : keys) {
            Object a = norm(before.get(k)), b = norm(after.get(k));
            if (!Objects.equals(a, b)) parts.add(k + " " + brief(a) + " → " + brief(b));
        }
        return parts.isEmpty() ? "changed" : String.join("; ", parts);
    }

    private static Object norm(Object v) {
        if (v == null) return null;
        if (v instanceof Map<?, ?> m && m.isEmpty()) return null;
        if (v instanceof Collection<?> c && c.isEmpty()) return null;
        return JSON.writeValueAsString(v);
    }

    private static String brief(Object v) {
        if (v == null) return "(none)";
        String s = v.toString();
        return s.length() > 80 ? s.substring(0, 77) + "..." : s;
    }

    private void change(Context ctx, DiscoveredChange.Subject subject, UUID subjectId, UUID objectId, DiscoveredChange.Type type,
                        String summary, Map<String, Object> before, Map<String, Object> after) {
        changes.save(new DiscoveredChange(ctx.repositoryId(), ctx.scanId(), subject, subjectId, objectId, type, summary,
                before == null ? null : JSON.writeValueAsString(before), after == null ? null : JSON.writeValueAsString(after), ctx.commitId()));
    }

    private static String label(String objectType) {
        return objectType.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    static String sha(Object state) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsString(state).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
