package dev.specbuilder.intel.registry;

import dev.specbuilder.api.dto.FieldDto;
import dev.specbuilder.api.dto.PayloadRequest;
import dev.specbuilder.api.dto.PayloadView;
import dev.specbuilder.domain.FieldType;
import dev.specbuilder.domain.PayloadRole;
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

    private final SpecObjectReferences references;
    private final CanonicalObjects objects;
    private final Resolver resolver;
    private final PayloadService payloads;
    private final ProjectService projects;
    private final Access access;
    private final AuditService audit;

    public SpecReferenceService(SpecObjectReferences references, CanonicalObjects objects, Resolver resolver, PayloadService payloads,
                                ProjectService projects, Access access, AuditService audit) {
        this.references = references;
        this.objects = objects;
        this.resolver = resolver;
        this.payloads = payloads;
        this.projects = projects;
        this.access = access;
        this.audit = audit;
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
