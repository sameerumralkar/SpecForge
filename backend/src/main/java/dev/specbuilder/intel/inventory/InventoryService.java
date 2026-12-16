package dev.specbuilder.intel.inventory;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.intel.repo.*;
import dev.specbuilder.validation.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * The Discovered Object Inventory and Discovered Field Inventory: search, filters, sorting and pages; each object and
 * field in detail, traced to its repository, commit, file and line; its history, scan by scan; and its source.
 */
@Service
@Transactional(readOnly = true)
public class InventoryService {

    public record PageView<T>(List<T> items, long total, int page, int size) {
    }

    public record ObjectRow(UUID id, String name, String qualifiedName, String objectType, String technology, UUID repositoryId,
                            String repositoryName, String path, String namespace, String businessDomain, String domainSource,
                            int fields, boolean removed) {
    }

    public record FieldRow(UUID id, String name, String serializedName, String dataType, String normalizedType, String itemType,
                           String refTypeName, Integer lengthMax, Integer precision, Integer scale, boolean required, Boolean nullable,
                           String description, UUID objectId, String objectName, UUID repositoryId, String repositoryName, String path,
                           boolean removed) {
    }

    /** Repository → commit → file → object (→ field): where a definition comes from. */
    public record Lineage(UUID repositoryId, String repositoryName, String repositoryLocation, String branch, String commitId, UUID artifactId,
                          String path, Integer line, UUID objectId, String objectName, UUID fieldId, String fieldName) {
    }

    public record RelationshipView(UUID id, String type, String cardinality, String viaField, UUID fromObjectId, String fromName,
                                   UUID toObjectId, String toName, boolean resolved) {
    }

    public record ChangeView(UUID id, UUID scanId, String subjectType, String changeType, String summary, String before, String after,
                             String commitId, Instant at) {
    }

    public record FieldView(UUID id, String name, String serializedName, int position, String dataType, String normalizedType,
                            String itemType, String refTypeName, Integer lengthMin, Integer lengthMax, Integer precision, Integer scale,
                            boolean required, Boolean nullable, String defaultValue, Map<String, Object> constraints,
                            List<String> enumValues, String description, List<String> annotations, Integer line, boolean removed) {
    }

    public record ArtifactView(UUID id, String path, String technologies, String extractor, String status, String message,
                               String commitId, Long sizeBytes, boolean removed) {
    }

    public record ObjectDetail(ObjectRow object, String description, String parentName, String enclosingName, Integer lineStart,
                               Integer lineEnd, String sourceCommit, List<String> annotations, Map<String, Object> facts,
                               Map<String, Object> inferred, String definition, ArtifactView artifact, List<FieldView> fields,
                               List<RelationshipView> outgoing, List<RelationshipView> incoming, List<ChangeView> history, Lineage lineage) {
    }

    public record FieldDetail(FieldView field, ObjectRow object, List<ChangeView> history, Lineage lineage) {
    }

    /** The file a definition is in, as it is now; {@code changed}: it differs from what the last scan read. */
    public record SourceView(String path, String content, Integer lineStart, Integer lineEnd, boolean available, boolean changed,
                             String note) {
    }

    private static final Set<String> OBJECT_SORTS = Set.of("name", "qualifiedName", "objectType", "technology", "businessDomain", "namespace");
    private static final Set<String> FIELD_SORTS = Set.of("name", "normalizedType", "dataType", "lengthMax");

    private final DiscoveredObjects objects;
    private final DiscoveredFields fields;
    private final DiscoveredRelationships relationships;
    private final DiscoveredChanges changes;
    private final CodeRepositories repositories;
    private final SourceArtifacts artifacts;
    private final IntelProperties properties;

    public InventoryService(DiscoveredObjects objects, DiscoveredFields fields, DiscoveredRelationships relationships, DiscoveredChanges changes,
                            CodeRepositories repositories, SourceArtifacts artifacts, IntelProperties properties) {
        this.objects = objects;
        this.fields = fields;
        this.relationships = relationships;
        this.changes = changes;
        this.repositories = repositories;
        this.artifacts = artifacts;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ objects

    public PageView<ObjectRow> objects(String q, UUID repositoryId, String technology, String objectType, String domain,
                                       boolean includeRemoved, int page, int size, String sort, boolean descending) {
        Specification<DiscoveredObject> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("name")), like), cb.like(cb.lower(root.get("qualifiedName")), like),
                        cb.like(cb.lower(root.get("description")), like)));
            }
            if (repositoryId != null) p.add(cb.equal(root.get("repositoryId"), repositoryId));
            if (technology != null && !technology.isBlank()) p.add(cb.equal(root.get("technology"), technology));
            if (objectType != null && !objectType.isBlank()) p.add(cb.equal(root.get("objectType"), objectType));
            if (domain != null && !domain.isBlank()) p.add(cb.equal(cb.lower(root.get("businessDomain")), domain.toLowerCase(Locale.ROOT)));
            if (!includeRemoved) p.add(cb.isNull(root.get("removedInScanId")));
            return cb.and(p.toArray(Predicate[]::new));
        };
        String by = OBJECT_SORTS.contains(sort) ? sort : "name";
        Page<DiscoveredObject> result = objects.findAll(spec, PageRequest.of(Math.max(0, page), clamp(size),
                Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, by).and(Sort.by("id"))));
        Map<UUID, String> repoNames = repoNames();
        Map<UUID, String> paths = paths(result.getContent().stream().map(DiscoveredObject::getArtifactId).toList());
        Map<UUID, Integer> fieldCounts = fieldCounts(result.getContent().stream().map(DiscoveredObject::getId).toList());
        return new PageView<>(result.getContent().stream().map(o -> row(o, repoNames, paths, fieldCounts)).toList(),
                result.getTotalElements(), result.getNumber(), result.getSize());
    }

    @SuppressWarnings("unchecked")
    public ObjectDetail object(UUID id) {
        DiscoveredObject o = objects.findById(id).orElseThrow(() -> new NotFoundException("discovered object", id));
        Map<UUID, String> repoNames = repoNames();
        SourceArtifact a = artifacts.findById(o.getArtifactId()).orElse(null);
        Map<UUID, String> paths = a == null ? Map.of() : Map.of(a.getId(), a.getPath());
        List<DiscoveredField> fs = fields.findByObjectIdOrderByPosition(id);
        Map<String, Object> meta = o.getMetadata() == null ? Map.of() : InventoryReconciler.JSON.readValue(o.getMetadata(), Map.class);
        Map<UUID, String> objectNames = new HashMap<>();
        List<DiscoveredRelationship> out = relationships.findByFromObjectIdAndRemovedInScanIdIsNull(id);
        List<DiscoveredRelationship> in = relationships.findByToObjectIdAndRemovedInScanIdIsNull(id);
        Set<UUID> related = new HashSet<>();
        out.forEach(r -> { if (r.getToObjectId() != null) related.add(r.getToObjectId()); });
        in.forEach(r -> related.add(r.getFromObjectId()));
        objects.findAllById(related).forEach(x -> objectNames.put(x.getId(), x.getName()));
        objectNames.put(o.getId(), o.getName());
        CodeRepository repo = repositories.findById(o.getRepositoryId()).orElse(null);
        return new ObjectDetail(row(o, repoNames, paths, Map.of(id, (int) fs.stream().filter(f -> f.getRemovedInScanId() == null).count())),
                o.getDescription(), o.getParentName(), o.getEnclosingName(), o.getLineStart(), o.getLineEnd(), o.getSourceCommit(),
                o.getAnnotations() == null ? List.of() : InventoryReconciler.JSON.readValue(o.getAnnotations(), List.class),
                (Map<String, Object>) meta.getOrDefault("facts", Map.of()), (Map<String, Object>) meta.getOrDefault("inferred", Map.of()),
                o.getDefinition(), a == null ? null : artifact(a),
                fs.stream().sorted(Comparator.comparing((DiscoveredField f) -> f.getRemovedInScanId() != null).thenComparingInt(DiscoveredField::getPosition))
                        .map(InventoryService::field).toList(),
                out.stream().map(r -> rel(r, objectNames)).toList(), in.stream().map(r -> rel(r, objectNames)).toList(),
                changes.findByObjectIdOrderByCreatedAtDesc(id).stream().map(InventoryService::change).toList(),
                new Lineage(o.getRepositoryId(), repo == null ? null : repo.getName(), repo == null ? null : repo.getLocation(),
                        repo == null ? null : repo.getBranch(), o.getSourceCommit(), o.getArtifactId(), a == null ? null : a.getPath(),
                        o.getLineStart(), o.getId(), o.getName(), null, null));
    }

    // ------------------------------------------------------------------ fields

    public PageView<FieldRow> fields(String q, UUID repositoryId, UUID objectId, String normalizedType, Boolean required,
                                     boolean includeRemoved, int page, int size, String sort, boolean descending) {
        Specification<DiscoveredField> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("name")), like), cb.like(cb.lower(root.get("serializedName")), like),
                        cb.like(cb.lower(root.get("description")), like)));
            }
            if (repositoryId != null) p.add(cb.equal(root.get("repositoryId"), repositoryId));
            if (objectId != null) p.add(cb.equal(root.get("objectId"), objectId));
            if (normalizedType != null && !normalizedType.isBlank()) p.add(cb.equal(root.get("normalizedType"), normalizedType));
            if (required != null) p.add(cb.equal(root.get("required"), required));
            if (!includeRemoved) p.add(cb.isNull(root.get("removedInScanId")));
            return cb.and(p.toArray(Predicate[]::new));
        };
        String by = FIELD_SORTS.contains(sort) ? sort : "name";
        Page<DiscoveredField> result = fields.findAll(spec, PageRequest.of(Math.max(0, page), clamp(size),
                Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, by).and(Sort.by("id"))));
        Map<UUID, DiscoveredObject> owners = new HashMap<>();
        objects.findAllById(result.getContent().stream().map(DiscoveredField::getObjectId).distinct().toList()).forEach(o -> owners.put(o.getId(), o));
        Map<UUID, String> paths = paths(owners.values().stream().map(DiscoveredObject::getArtifactId).toList());
        Map<UUID, String> repoNames = repoNames();
        return new PageView<>(result.getContent().stream().map(f -> {
            DiscoveredObject o = owners.get(f.getObjectId());
            return new FieldRow(f.getId(), f.getName(), f.getSerializedName(), f.getDataType(), f.getNormalizedType(), f.getItemType(),
                    f.getRefTypeName(), f.getLengthMax(), f.getPrecision(), f.getScale(), f.isRequired(), f.getNullable(), f.getDescription(),
                    f.getObjectId(), o == null ? null : o.getName(), f.getRepositoryId(), repoNames.get(f.getRepositoryId()),
                    o == null ? null : paths.get(o.getArtifactId()), f.getRemovedInScanId() != null);
        }).toList(), result.getTotalElements(), result.getNumber(), result.getSize());
    }

    public FieldDetail field(UUID id) {
        DiscoveredField f = fields.findById(id).orElseThrow(() -> new NotFoundException("discovered field", id));
        DiscoveredObject o = objects.findById(f.getObjectId()).orElseThrow();
        SourceArtifact a = artifacts.findById(o.getArtifactId()).orElse(null);
        CodeRepository repo = repositories.findById(o.getRepositoryId()).orElse(null);
        Map<UUID, String> paths = a == null ? Map.of() : Map.of(a.getId(), a.getPath());
        return new FieldDetail(field(f), row(o, repoNames(), paths, Map.of()),
                changes.findBySubjectIdOrderByCreatedAtDesc(id).stream().map(InventoryService::change).toList(),
                new Lineage(o.getRepositoryId(), repo == null ? null : repo.getName(), repo == null ? null : repo.getLocation(),
                        repo == null ? null : repo.getBranch(), o.getSourceCommit(), o.getArtifactId(), a == null ? null : a.getPath(),
                        f.getLineNumber(), o.getId(), o.getName(), f.getId(), f.getName()));
    }

    // ------------------------------------------------------------------ scans and files

    public List<ChangeView> scanChanges(UUID scanId) {
        return changes.findByScanIdOrderBySubjectTypeAscChangeTypeAsc(scanId).stream().map(InventoryService::change).toList();
    }

    public List<ArtifactView> artifacts(UUID repositoryId) {
        return artifacts.findByRepositoryId(repositoryId).stream().sorted(Comparator.comparing(SourceArtifact::getPath))
                .map(InventoryService::artifact).toList();
    }

    /** The file an object is defined in, from the repository's folder or clone; never more than 1 MB. */
    public SourceView source(UUID objectId) {
        DiscoveredObject o = objects.findById(objectId).orElseThrow(() -> new NotFoundException("discovered object", objectId));
        SourceArtifact a = artifacts.findById(o.getArtifactId()).orElseThrow();
        CodeRepository repo = repositories.findById(o.getRepositoryId()).orElseThrow();
        Path root = repo.getType() == CodeRepository.Type.LOCAL ? Path.of(repo.getLocation()).toAbsolutePath().normalize()
                : Path.of(properties.getWorkspace()).toAbsolutePath().normalize().resolve(repo.getId().toString());
        Path file = root.resolve(a.getPath()).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            return new SourceView(a.getPath(), o.getDefinition(), 1, null, false, false,
                    "The file isn't on the server now; this is the definition as the last scan read it.");
        }
        try {
            if (Files.size(file) > 1024 * 1024) {
                return new SourceView(a.getPath(), o.getDefinition(), 1, null, false, false, "The file is over 1 MB; this is the definition only.");
            }
            byte[] bytes = Files.readAllBytes(file);
            boolean changed = a.getContentHash() != null && !a.getContentHash().equals(sha(bytes));
            return new SourceView(a.getPath(), new String(bytes, StandardCharsets.UTF_8), o.getLineStart(), o.getLineEnd(), true, changed,
                    changed ? "The file has changed since the last scan: lines may have moved. Scan again to bring the inventory up to date." : null);
        } catch (IOException e) {
            return new SourceView(a.getPath(), o.getDefinition(), 1, null, false, false, "The file can't be read: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ helpers

    private static int clamp(int size) {
        return Math.max(1, Math.min(size <= 0 ? 50 : size, 500));
    }

    private Map<UUID, String> repoNames() {
        Map<UUID, String> out = new HashMap<>();
        repositories.findAll().forEach(r -> out.put(r.getId(), r.getName()));
        return out;
    }

    private Map<UUID, String> paths(Collection<UUID> artifactIds) {
        Map<UUID, String> out = new HashMap<>();
        artifacts.findAllById(new HashSet<>(artifactIds)).forEach(a -> out.put(a.getId(), a.getPath()));
        return out;
    }

    private Map<UUID, Integer> fieldCounts(Collection<UUID> objectIds) {
        Map<UUID, Integer> out = new HashMap<>();
        if (objectIds.isEmpty()) return out;
        for (DiscoveredField f : fields.findByObjectIdIn(objectIds)) {
            if (f.getRemovedInScanId() == null) out.merge(f.getObjectId(), 1, Integer::sum);
        }
        return out;
    }

    private static ObjectRow row(DiscoveredObject o, Map<UUID, String> repoNames, Map<UUID, String> paths, Map<UUID, Integer> fieldCounts) {
        return new ObjectRow(o.getId(), o.getName(), o.getQualifiedName(), o.getObjectType(), o.getTechnology(), o.getRepositoryId(),
                repoNames.get(o.getRepositoryId()), paths.get(o.getArtifactId()), o.getNamespace(), o.getBusinessDomain(), o.getDomainSource(),
                fieldCounts.getOrDefault(o.getId(), 0), o.getRemovedInScanId() != null);
    }

    @SuppressWarnings("unchecked")
    public static FieldView field(DiscoveredField f) {
        return new FieldView(f.getId(), f.getName(), f.getSerializedName(), f.getPosition(), f.getDataType(), f.getNormalizedType(),
                f.getItemType(), f.getRefTypeName(), f.getLengthMin(), f.getLengthMax(), f.getPrecision(), f.getScale(), f.isRequired(),
                f.getNullable(), f.getDefaultValue(),
                f.getConstraints() == null ? Map.of() : InventoryReconciler.JSON.readValue(f.getConstraints(), Map.class),
                f.getEnumValues() == null ? List.of() : InventoryReconciler.JSON.readValue(f.getEnumValues(), List.class),
                f.getDescription(), f.getAnnotations() == null ? List.of() : InventoryReconciler.JSON.readValue(f.getAnnotations(), List.class),
                f.getLineNumber(), f.getRemovedInScanId() != null);
    }

    private static RelationshipView rel(DiscoveredRelationship r, Map<UUID, String> names) {
        return new RelationshipView(r.getId(), r.getType(), r.getCardinality(), r.getViaFieldName(), r.getFromObjectId(),
                names.get(r.getFromObjectId()), r.getToObjectId(), r.getToObjectId() != null && names.containsKey(r.getToObjectId())
                ? names.get(r.getToObjectId()) : r.getToName(), r.getToObjectId() != null);
    }

    private static ChangeView change(DiscoveredChange c) {
        return new ChangeView(c.getId(), c.getScanId(), c.getSubjectType().name(), c.getChangeType().name(), c.getSummary(),
                c.getBeforeState(), c.getAfterState(), c.getCommitId(), c.getCreatedAt());
    }

    static ArtifactView artifact(SourceArtifact a) {
        return new ArtifactView(a.getId(), a.getPath(), a.getTechnologies(), a.getExtractor(), a.getStatus().name(), a.getMessage(),
                a.getCommitId(), a.getSizeBytes(), a.getRemovedInScanId() != null);
    }

    private static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
