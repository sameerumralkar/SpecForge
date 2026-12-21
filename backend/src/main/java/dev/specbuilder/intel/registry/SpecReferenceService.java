package dev.specbuilder.intel.registry;

import dev.specbuilder.api.dto.FieldDefinitionView;
import dev.specbuilder.api.dto.FieldDto;
import dev.specbuilder.domain.FieldDefinition;
import dev.specbuilder.repository.FieldDefinitionRepository;
import dev.specbuilder.service.FieldDefinitionService;
import dev.specbuilder.api.dto.PayloadRequest;
import dev.specbuilder.api.dto.PayloadView;
import dev.specbuilder.domain.FieldType;
import dev.specbuilder.domain.PayloadRole;
import dev.specbuilder.importexport.ProjectExport;
import dev.specbuilder.importexport.ProjectExport.CanonicalRefData;
import dev.specbuilder.intel.registry.Resolver.Property;
import dev.specbuilder.intel.registry.Resolver.ResolvedObject;
import dev.specbuilder.security.Access;
import dev.specbuilder.security.AuditService;
import dev.specbuilder.service.PayloadService;
import dev.specbuilder.service.ProjectService;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Canonical objects in a project. Using one copies the approved version (and every object it needs, at the versions it
 * was approved with) into the project as its own objects, so the project's OpenAPI specification holds them as
 * standalone components and generated code needs nothing from the registry. Each copy records the version it came
 * from; the project can later move to a newer approved version, or unlink the copy and change it freely.
 */
@Service
@Transactional
public class SpecReferenceService {

    private static final Logger log = LoggerFactory.getLogger(SpecReferenceService.class);

    public record UseRequest(UUID canonicalObjectId, Integer version) {
    }

    public record UpdateRequest(Integer version, Boolean force) {
    }

    public record ReferenceView(UUID id, UUID payloadId, String payloadName, UUID canonicalObjectId, String canonicalName, int version,
                                Integer latestVersion, boolean updateAvailable, boolean modified, String createdBy, Instant createdAt,
                                Instant updatedAt) {
    }

    /** What using or updating did: the project objects created and updated, and those already there that were kept. */
    public record UseResult(List<String> created, List<String> updated, List<String> kept, List<ReferenceView> references) {
    }

    public record UseFieldsRequest(List<UUID> canonicalFieldIds) {
    }

    /** What using canonical fields did: the field inventory entries created, and those already there (kept). */
    public record UseFieldsResult(List<String> created, List<String> kept) {
    }

    private final SpecObjectReferences references;
    private final CanonicalObjects objects;
    private final Resolver resolver;
    private final PayloadService payloads;
    private final ProjectService projects;
    private final Access access;
    private final AuditService audit;
    private final CanonicalFields canonicalFields;
    private final CanonicalVersions versions;
    private final FieldDefinitionService fieldService;
    private final FieldDefinitionRepository fieldDefinitions;

    public SpecReferenceService(SpecObjectReferences references, CanonicalObjects objects, Resolver resolver, PayloadService payloads,
                                ProjectService projects, Access access, AuditService audit, CanonicalFields canonicalFields,
                                CanonicalVersions versions, FieldDefinitionService fieldService, FieldDefinitionRepository fieldDefinitions) {
        this.references = references;
        this.objects = objects;
        this.resolver = resolver;
        this.payloads = payloads;
        this.projects = projects;
        this.access = access;
        this.audit = audit;
        this.canonicalFields = canonicalFields;
        this.versions = versions;
        this.fieldService = fieldService;
        this.fieldDefinitions = fieldDefinitions;
    }

    @Transactional(readOnly = true)
    public List<ReferenceView> list(UUID projectId) {
        projects.require(projectId);
        Map<UUID, PayloadView> byId = new HashMap<>();
        payloads.list(projectId).forEach(p -> byId.put(p.id(), p));
        List<ReferenceView> out = new ArrayList<>();
        for (SpecObjectReference r : references.findByProjectId(projectId)) {
            PayloadView p = byId.get(r.getPayloadId());
            CanonicalObject o = objects.findById(r.getCanonicalObjectId()).orElse(null);
            Integer latest = o == null ? null : o.getCurrentVersion();
            out.add(new ReferenceView(r.getId(), r.getPayloadId(), p == null ? null : p.name(), r.getCanonicalObjectId(), o == null ? null : o.getName(),
                    r.getCanonicalVersion(), latest, latest != null && latest > r.getCanonicalVersion(), p != null && !hash(p).equals(r.getContentHash()),
                    r.getCreatedBy(), r.getCreatedAt(), r.getUpdatedAt()));
        }
        out.sort(Comparator.comparing(v -> String.valueOf(v.payloadName())));
        return out;
    }

    /** Copies an approved canonical object version (the approved one, if none is given) into the project. */
    public UseResult use(UUID projectId, UseRequest r) {
        if (r == null || r.canonicalObjectId() == null) throw ValidationErrors.single("canonicalObjectId", "choose a canonical object");
        CanonicalObject o = objects.findById(r.canonicalObjectId()).orElseThrow(() -> new NotFoundException("canonical object", r.canonicalObjectId()));
        int version = version(o, r.version());
        Optional<SpecObjectReference> already = references.findByProjectId(projectId).stream()
                .filter(x -> x.getCanonicalObjectId().equals(o.getId())).findFirst();
        if (already.isPresent()) {
            throw ValidationErrors.single("canonicalObjectId", "this project already uses " + o.getName() + " v" + already.get().getCanonicalVersion()
                    + (already.get().getCanonicalVersion() == version ? "" : ": update it instead"));
        }
        UseResult result = materialize(projectId, o.getId(), version, false);
        audit.record("CANONICAL_OBJECT_USED", o.getName() + " v" + version, "in " + projects.require(projectId).getName() + ": "
                + summary(result));
        log.info("Canonical object {} v{} used in project {}: {}", o.getName(), version, projectId, summary(result));
        return result;
    }

    /** Moves a copy to another approved version (the latest, if none is given), with the objects it needs. */
    public UseResult update(UUID projectId, UUID referenceId, UpdateRequest r) {
        SpecObjectReference ref = reference(projectId, referenceId);
        CanonicalObject o = objects.findById(ref.getCanonicalObjectId()).orElseThrow(() -> new NotFoundException("canonical object", ref.getCanonicalObjectId()));
        int version = version(o, r == null ? null : r.version());
        UseResult result = materialize(projectId, o.getId(), version, r != null && Boolean.TRUE.equals(r.force()));
        audit.record("CANONICAL_REFERENCE_UPDATED", o.getName() + " v" + ref.getCanonicalVersion() + " → v" + version,
                "in " + projects.require(projectId).getName() + ": " + summary(result));
        return result;
    }

    /** Stops treating the project's object as a canonical copy; the object stays, and is the project's own. */
    public void unlink(UUID projectId, UUID referenceId) {
        SpecObjectReference ref = reference(projectId, referenceId);
        references.delete(ref);
        String name = objects.findById(ref.getCanonicalObjectId()).map(CanonicalObject::getName).orElse("?");
        audit.record("CANONICAL_REFERENCE_UNLINKED", name + " v" + ref.getCanonicalVersion(), "in " + projects.require(projectId).getName());
    }

    private SpecObjectReference reference(UUID projectId, UUID id) {
        SpecObjectReference ref = references.findById(id).orElseThrow(() -> new NotFoundException("canonical object reference", id));
        if (!ref.getProjectId().equals(projectId)) throw new NotFoundException("canonical object reference", id);
        return ref;
    }

    private static int version(CanonicalObject o, Integer asked) {
        if (asked != null) return asked;
        if (o.getCurrentVersion() == null) throw ValidationErrors.single("version", o.getName() + " has no approved version yet");
        return o.getCurrentVersion();
    }

    /**
     * Brings the project's copies of the object and everything it needs to the resolved versions: missing ones are
     * created, ones at another version are replaced (refused for copies changed in the project, unless forced), the
     * rest are kept. A project object of the same name that isn't a copy is never overwritten.
     */
    private UseResult materialize(UUID projectId, UUID rootId, int version, boolean force) {
        LinkedHashMap<UUID, ResolvedObject> all = resolver.resolve(rootId, version);
        Map<UUID, SpecObjectReference> refs = new HashMap<>();
        references.findByProjectId(projectId).forEach(x -> refs.put(x.getCanonicalObjectId(), x));
        Map<UUID, PayloadView> payloadById = new HashMap<>();
        Map<String, PayloadView> payloadByName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (PayloadView p : payloads.list(projectId)) {
            payloadById.put(p.id(), p);
            payloadByName.put(p.name(), p);
        }
        List<String> created = new ArrayList<>(), updated = new ArrayList<>(), kept = new ArrayList<>(), modified = new ArrayList<>();
        Map<UUID, UUID> payloadOf = new HashMap<>();
        List<ResolvedObject> write = new ArrayList<>();
        ValidationErrors errors = new ValidationErrors();
        for (ResolvedObject o : all.values()) {
            SpecObjectReference ref = refs.get(o.objectId());
            PayloadView existing = ref == null ? null : payloadById.get(ref.getPayloadId());
            if (existing != null) {
                payloadOf.put(o.objectId(), existing.id());
                if (ref.getCanonicalVersion() == o.version() && !o.objectId().equals(rootId)) {
                    kept.add(o.name());
                    continue;
                }
                if (!hash(existing).equals(ref.getContentHash())) modified.add(existing.name());
                write.add(o);
            } else {
                PayloadView clash = payloadByName.get(o.name());
                if (clash != null) {
                    errors.add("canonicalObjectId", "this project already has its own object called " + clash.name()
                            + ": rename it, or unlink nothing and use another project");
                    continue;
                }
                write.add(o);
            }
        }
        if (!modified.isEmpty() && !force) {
            errors.add("force", String.join(", ", modified) + " changed in this project since it was copied: updating replaces those changes");
        }
        errors.throwIfAny();
        // New objects first, empty, so the objects that hold them can refer to them.
        for (ResolvedObject o : write) {
            if (payloadOf.containsKey(o.objectId())) continue;
            PayloadView p = payloads.create(projectId, new PayloadRequest(o.name(), o.description(), o.example(), List.of(), PayloadRole.OBJECT));
            payloadOf.put(o.objectId(), p.id());
            created.add(o.name());
        }
        for (ResolvedObject o : write) {
            UUID id = payloadOf.get(o.objectId());
            PayloadView p = payloads.update(projectId, id, new PayloadRequest(o.name(), o.description(), o.example(), fields(o, payloadOf), PayloadRole.OBJECT));
            if (!created.contains(o.name())) updated.add(o.name());
            SpecObjectReference ref = refs.get(o.objectId());
            if (ref == null) references.save(new SpecObjectReference(projectId, id, o.objectId(), o.version(), hash(p), access.username()));
            else ref.repin(o.version(), hash(p));
        }
        return new UseResult(created, updated, kept, list(projectId));
    }

    private static List<FieldDto> fields(ResolvedObject o, Map<UUID, UUID> payloadOf) {
        List<FieldDto> out = new ArrayList<>();
        for (Property p : o.properties()) {
            if (p.field() != null) {
                Definitions.FieldDef d = p.field();
                out.add(new FieldDto(p.name(), d.type(), d.itemType(), null, null, p.required(), d.format(), p.description(), d.example(),
                        d.minLength(), d.maxLength(), d.minimum(), d.maximum(), d.pattern(), d.enumValues(), List.of()));
            } else {
                UUID target = payloadOf.get(p.targetObjectId());
                out.add(new FieldDto(p.name(), p.many() ? FieldType.ARRAY : FieldType.OBJECT, p.many() ? FieldType.OBJECT : null, target, null,
                        p.required(), null, p.description(), null, null, null, null, null, null, List.of(), List.of()));
            }
        }
        return out;
    }

    /** A copy's content, for telling whether the project changed it since. */
    static String hash(PayloadView p) {
        StringBuilder sb = new StringBuilder(p.name()).append('|').append(p.description()).append('|').append(p.example());
        for (FieldDto f : p.fields()) {
            sb.append("|f:").append(f.name()).append(':').append(f.type()).append(':').append(f.itemType()).append(':').append(f.refPayloadName())
                    .append(':').append(f.required()).append(':').append(f.format()).append(':').append(f.description()).append(':').append(f.example())
                    .append(':').append(f.minLength()).append(':').append(f.maxLength()).append(':').append(f.minimum()).append(':').append(f.maximum())
                    .append(':').append(f.pattern()).append(':').append(f.enumValues());
        }
        return Definitions.sha(sb.toString());
    }

    private static String summary(UseResult r) {
        return r.created().size() + " created, " + r.updated().size() + " updated, " + r.kept().size() + " kept";
    }

    // ------------------------------------------------------------------ canonical fields in the field inventory

    /**
     * Copies the approved version of each canonical field into the project's field inventory, linked to that version.
     * A field the project already has as a copy of the same canonical field is kept. A project field of the same name
     * that isn't such a copy is never taken for the canonical one (the same name needn't mean the same field): the
     * request is refused, and nothing is copied.
     */
    public UseFieldsResult useFields(UUID projectId, UseFieldsRequest r) {
        if (r == null || r.canonicalFieldIds() == null || r.canonicalFieldIds().isEmpty()) {
            throw ValidationErrors.single("canonicalFieldIds", "choose at least one canonical field");
        }
        projects.require(projectId);
        List<FieldDefinition> own = fieldDefinitions.findByProjectId(projectId);
        ValidationErrors errors = new ValidationErrors();
        List<String> kept = new ArrayList<>();
        List<CanonicalField> write = new ArrayList<>();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (UUID id : new LinkedHashSet<>(r.canonicalFieldIds())) {
            CanonicalField f = canonicalFields.findById(id).orElseThrow(() -> new NotFoundException("canonical field", id));
            Optional<FieldDefinition> linked = own.stream().filter(d -> id.equals(d.getCanonicalFieldId())).findFirst();
            if (linked.isPresent()) {
                kept.add(linked.get().getField().getName() + " (v" + linked.get().getCanonicalVersion() + ")");
                continue;
            }
            if (f.getCurrentVersion() == null) {
                errors.add("canonicalFieldIds", f.getName() + " has no approved version yet");
                continue;
            }
            Definitions.FieldDef def = Definitions.field(fieldVersion(f, f.getCurrentVersion()));
            if (def.type() == FieldType.OBJECT || (def.type() == FieldType.ARRAY && def.itemType() == FieldType.OBJECT)) {
                errors.add("canonicalFieldIds", f.getName() + " holds objects: use the canonical object that defines it instead");
                continue;
            }
            own.stream().filter(d -> dev.specbuilder.validation.Duplicates.key(d.getField().getName())
                            .equals(dev.specbuilder.validation.Duplicates.key(f.getName()))).findFirst()
                    .ifPresent(d -> errors.add("canonicalFieldIds", "this project already has its own field called " + d.getField().getName()
                            + ", which isn't a copy of the canonical " + f.getName() + ": rename or remove it first"));
            if (!names.add(f.getName())) errors.add("canonicalFieldIds", "two of the chosen canonical fields are called " + f.getName());
            write.add(f);
        }
        errors.throwIfAny();
        List<String> created = new ArrayList<>();
        for (CanonicalField f : write) {
            int version = f.getCurrentVersion();
            FieldDto dto = dto(f.getName(), Definitions.field(fieldVersion(f, version)), false);
            FieldDefinitionView view = fieldService.create(projectId, dto, true);
            fieldDefinitions.findById(view.id()).orElseThrow()
                    .linkCanonical(f.getId(), version, FieldDefinitionService.canonicalHash(view.field()));
            created.add(f.getName() + " (v" + version + ")");
        }
        String project = projects.require(projectId).getName();
        if (!created.isEmpty()) {
            audit.record("CANONICAL_FIELD_USED", String.join(", ", created), "in " + project);
            log.info("Canonical fields used in project {}: {}", projectId, created);
        }
        return new UseFieldsResult(created, kept);
    }

    /**
     * Moves a field inventory entry to the canonical field's approved version (or the one given). Refused when the
     * project changed the entry since it was copied, unless forced. Whether it is required and its error codes stay.
     */
    public FieldDefinitionView updateField(UUID projectId, UUID fieldDefinitionId, UpdateRequest r) {
        FieldDefinition d = linkedField(projectId, fieldDefinitionId);
        CanonicalField f = canonicalFields.findById(d.getCanonicalFieldId())
                .orElseThrow(() -> new NotFoundException("canonical field", d.getCanonicalFieldId()));
        Integer asked = r == null ? null : r.version();
        int version;
        if (asked != null) version = asked;
        else if (f.getCurrentVersion() != null) version = f.getCurrentVersion();
        else throw ValidationErrors.single("version", f.getName() + " has no approved version yet");
        CanonicalVersion v = fieldVersion(f, version);
        if (v.getStatus() != CanonicalVersion.Status.APPROVED && v.getStatus() != CanonicalVersion.Status.SUPERSEDED) {
            throw ValidationErrors.single("version", f.getName() + " v" + version + " isn't approved");
        }
        FieldDto current = fieldService.get(projectId, fieldDefinitionId).field();
        boolean modified = !FieldDefinitionService.canonicalHash(current).equals(d.getCanonicalHash());
        if (modified && (r == null || !Boolean.TRUE.equals(r.force()))) {
            throw ValidationErrors.single("force", current.name() + " changed in this project since it was copied: updating replaces those changes");
        }
        FieldDto dto = dto(current.name(), Definitions.field(v), Boolean.TRUE.equals(current.required()));
        FieldDefinitionView view = fieldService.update(projectId, fieldDefinitionId, dto, true);
        int from = d.getCanonicalVersion() == null ? 0 : d.getCanonicalVersion();
        fieldDefinitions.findById(fieldDefinitionId).orElseThrow().linkCanonical(f.getId(), version, FieldDefinitionService.canonicalHash(view.field()));
        audit.record("CANONICAL_FIELD_UPDATED", f.getName() + " v" + from + " → v" + version, "in " + projects.require(projectId).getName());
        return fieldService.get(projectId, fieldDefinitionId);
    }

    /** Stops treating a field inventory entry as a canonical copy; the entry stays, and is the project's own. */
    public void unlinkField(UUID projectId, UUID fieldDefinitionId) {
        FieldDefinition d = linkedField(projectId, fieldDefinitionId);
        String name = canonicalFields.findById(d.getCanonicalFieldId()).map(CanonicalField::getName).orElse("?");
        int version = d.getCanonicalVersion() == null ? 0 : d.getCanonicalVersion();
        d.linkCanonical(null, null, null);
        audit.record("CANONICAL_FIELD_UNLINKED", name + " v" + version, "in " + projects.require(projectId).getName());
    }

    /** Restores a field inventory entry's link on import, when this server's registry has the canonical field. */
    public void restoreField(UUID projectId, UUID fieldDefinitionId, ProjectExport.CanonicalFieldRefData data) {
        if (data == null || data.fieldId() == null || data.version() == null || !canonicalFields.existsById(data.fieldId())) return;
        fieldDefinitions.findByIdAndProjectId(fieldDefinitionId, projectId).ifPresent(d -> d.linkCanonical(data.fieldId(), data.version(),
                data.contentHash() == null || data.contentHash().isEmpty() ? "unknown" : data.contentHash()));
    }

    /** The canonical field links of a project's field inventory, by entry name, for its export. */
    @Transactional(readOnly = true)
    public List<ProjectExport.CanonicalFieldRefData> fieldsForExport(UUID projectId) {
        List<ProjectExport.CanonicalFieldRefData> out = new ArrayList<>();
        for (FieldDefinition d : fieldDefinitions.findByProjectId(projectId)) {
            if (d.getCanonicalFieldId() == null) continue;
            String canonical = canonicalFields.findById(d.getCanonicalFieldId()).map(CanonicalField::getName).orElse(null);
            out.add(new ProjectExport.CanonicalFieldRefData(d.getField().getName(), d.getCanonicalFieldId(), canonical, d.getCanonicalVersion(),
                    d.getCanonicalHash()));
        }
        out.sort(Comparator.comparing(ProjectExport.CanonicalFieldRefData::field, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private FieldDefinition linkedField(UUID projectId, UUID fieldDefinitionId) {
        FieldDefinition d = fieldDefinitions.findByIdAndProjectId(fieldDefinitionId, projectId)
                .orElseThrow(() -> new NotFoundException("Field definition", fieldDefinitionId));
        if (d.getCanonicalFieldId() == null) throw ValidationErrors.single("field", d.getField().getName() + " isn't a copy of a canonical field");
        return d;
    }

    private CanonicalVersion fieldVersion(CanonicalField f, int version) {
        return versions.findBySubjectIdAndVersion(f.getId(), version)
                .orElseThrow(() -> ValidationErrors.single("version", f.getName() + " has no version " + version));
    }

    private static FieldDto dto(String name, Definitions.FieldDef d, boolean required) {
        return new FieldDto(name, d.type(), d.itemType(), null, null, required, d.format(), d.description(), d.example(), d.minLength(),
                d.maxLength(), d.minimum(), d.maximum(), d.pattern(), d.enumValues(), null);
    }

    // ------------------------------------------------------------------ export and import

    /** The canonical copies of a project, by object name, for its export (working copies and files keep them). */
    @Transactional(readOnly = true)
    public Map<String, CanonicalRefData> forExport(UUID projectId) {
        Map<UUID, String> names = new HashMap<>();
        payloads.list(projectId).forEach(p -> names.put(p.id(), p.name()));
        Map<String, CanonicalRefData> out = new HashMap<>();
        for (SpecObjectReference r : references.findByProjectId(projectId)) {
            String name = names.get(r.getPayloadId());
            String canonical = objects.findById(r.getCanonicalObjectId()).map(CanonicalObject::getName).orElse(null);
            if (name != null) out.put(name, new CanonicalRefData(r.getCanonicalObjectId(), canonical, r.getCanonicalVersion(), r.getContentHash()));
        }
        return out;
    }

    /** Restores a copy's link on import, when this server's registry has the canonical object. */
    public void restore(UUID projectId, UUID payloadId, CanonicalRefData data) {
        if (data == null || data.objectId() == null || data.version() == null || !objects.existsById(data.objectId())) return;
        if (references.findByPayloadId(payloadId).isPresent()) return;
        references.save(new SpecObjectReference(projectId, payloadId, data.objectId(), data.version(),
                data.contentHash() == null || data.contentHash().isEmpty() ? "unknown" : data.contentHash(), access.username()));
    }
}
