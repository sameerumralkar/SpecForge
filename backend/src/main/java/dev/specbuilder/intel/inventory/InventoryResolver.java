package dev.specbuilder.intel.inventory;

import dev.specbuilder.intel.repo.SourceArtifact;
import dev.specbuilder.intel.repo.SourceArtifacts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Links what the files name to the objects the repository defines. A relationship's target, or a field's type, is
 * resolved only when its name matches exactly one discovered object: in the same file first, then in the same package
 * or document, then in the whole repository (by name, qualified name, or a JSON Schema file's name). Ambiguous and
 * unknown names stay unresolved; nothing is linked on a guess.
 */
@Service
public class InventoryResolver {

    private final DiscoveredObjects objects;
    private final DiscoveredFields fields;
    private final DiscoveredRelationships relationships;
    private final SourceArtifacts artifacts;

    public InventoryResolver(DiscoveredObjects objects, DiscoveredFields fields, DiscoveredRelationships relationships, SourceArtifacts artifacts) {
        this.objects = objects;
        this.fields = fields;
        this.relationships = relationships;
        this.artifacts = artifacts;
    }

    /** Resolves every live relationship and object-typed field of the repository; returns how many relationships resolve. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int resolve(UUID repositoryId) {
        List<DiscoveredObject> live = objects.findByRepositoryIdAndRemovedInScanIdIsNull(repositoryId);
        Map<UUID, DiscoveredObject> byId = new HashMap<>();
        live.forEach(o -> byId.put(o.getId(), o));
        Map<UUID, String> fileBase = new HashMap<>();
        for (SourceArtifact a : artifacts.findByRepositoryId(repositoryId)) {
            String name = a.getPath().substring(a.getPath().lastIndexOf('/') + 1);
            fileBase.put(a.getId(), name.replaceAll("(\\.schema)?\\.(json|ya?ml)$", "").toLowerCase(Locale.ROOT));
        }
        Index index = new Index(live, fileBase);
        int resolved = 0;
        for (DiscoveredRelationship r : relationships.findByRepositoryIdAndRemovedInScanIdIsNull(repositoryId)) {
            DiscoveredObject from = byId.get(r.getFromObjectId());
            DiscoveredObject target = from == null ? null : index.find(r.getToName(), from);
            UUID id = target == null ? null : target.getId();
            if (!Objects.equals(id, r.getToObjectId())) r.setToObjectId(id);
            if (id != null) resolved++;
        }
        // A field whose type is one of the repository's enums is an enum, with its values.
        for (DiscoveredField f : fields.findByRepositoryIdAndRemovedInScanIdIsNull(repositoryId)) {
            if (f.getRefTypeName() == null) continue;
            DiscoveredObject owner = byId.get(f.getObjectId());
            DiscoveredObject target = owner == null ? null : index.find(f.getRefTypeName(), owner);
            boolean isEnum = target != null && target.getObjectType().endsWith("ENUM");
            boolean array = "ARRAY".equals(f.getNormalizedType());
            if (isEnum) {
                if (array) f.setItemType("ENUM");
                else f.setNormalizedType("ENUM");
                if (f.getEnumValues() == null) {
                    Object values = enumValues(target);
                    if (values != null) f.setEnumValues(InventoryReconciler.JSON.writeValueAsString(values));
                }
            } else if (!array && "ENUM".equals(f.getNormalizedType())) {
                f.setNormalizedType("OBJECT"); // its enum is gone or no longer one
            }
        }
        return resolved;
    }

    @SuppressWarnings("unchecked")
    private static Object enumValues(DiscoveredObject o) {
        if (o.getMetadata() == null) return null;
        Map<String, Object> meta = InventoryReconciler.JSON.readValue(o.getMetadata(), Map.class);
        Object facts = meta.get("facts");
        return facts instanceof Map<?, ?> m ? m.get("enumValues") : null;
    }

    /** Name lookups over the live objects of one repository. */
    static final class Index {
        private final Map<String, List<DiscoveredObject>> byName = new HashMap<>();
        private final Map<String, List<DiscoveredObject>> byLower = new HashMap<>();
        private final Map<String, List<DiscoveredObject>> byQualified = new HashMap<>();
        private final Map<String, List<DiscoveredObject>> byFile = new HashMap<>();

        Index(List<DiscoveredObject> live, Map<UUID, String> fileBase) {
            for (DiscoveredObject o : live) {
                byName.computeIfAbsent(o.getName(), k -> new ArrayList<>()).add(o);
                byLower.computeIfAbsent(o.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(o);
                byQualified.computeIfAbsent(o.getQualifiedName(), k -> new ArrayList<>()).add(o);
                // A JSON Schema file's root object answers to the file's name (address.schema.json → address).
                String base = fileBase.get(o.getArtifactId());
                if (base != null && o.getEnclosingName() == null && o.getObjectKey().endsWith("#" + o.getName())) {
                    byFile.computeIfAbsent(base, k -> new ArrayList<>()).add(o);
                }
            }
        }

        DiscoveredObject find(String name, DiscoveredObject from) {
            if (name == null) return null;
            DiscoveredObject hit = pick(byQualified.get(name), from);
            if (hit == null) hit = pick(byName.get(name), from);
            if (hit == null) hit = pick(byLower.get(name.toLowerCase(Locale.ROOT)), from);
            if (hit == null) hit = pick(byFile.get(name.toLowerCase(Locale.ROOT)), from);
            return hit;
        }

        /** One candidate: it. Several: the one in the same file, else the one in the same namespace, else none. */
        private static DiscoveredObject pick(List<DiscoveredObject> candidates, DiscoveredObject from) {
            if (candidates == null || candidates.isEmpty()) return null;
            if (candidates.size() == 1) return candidates.getFirst();
            List<DiscoveredObject> sameFile = candidates.stream().filter(c -> c.getArtifactId().equals(from.getArtifactId())).toList();
            if (sameFile.size() == 1) return sameFile.getFirst();
            List<DiscoveredObject> sameNamespace = candidates.stream()
                    .filter(c -> c.getNamespace() != null && c.getNamespace().equals(from.getNamespace())).toList();
            return sameNamespace.size() == 1 ? sameNamespace.getFirst() : null;
        }
    }
}
