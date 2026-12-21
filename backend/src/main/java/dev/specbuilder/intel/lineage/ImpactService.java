package dev.specbuilder.intel.lineage;

import dev.specbuilder.changes.ChangeService;
import dev.specbuilder.changes.ProjectDiff;
import dev.specbuilder.domain.Payload;
import dev.specbuilder.intel.inventory.*;
import dev.specbuilder.intel.lineage.Contract.Change;
import dev.specbuilder.intel.lineage.Contract.Direction;
import dev.specbuilder.intel.lineage.Contract.Level;
import dev.specbuilder.intel.lineage.Contract.Prop;
import dev.specbuilder.intel.registry.*;
import dev.specbuilder.intel.registry.Definitions.FieldDef;
import dev.specbuilder.intel.repo.CodeRepositories;
import dev.specbuilder.intel.repo.RepositoryScans;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.validation.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/**
 * Impact analysis: what a change touches and how badly. A change is a canonical version (against the approved one before
 * it), a change a scan found in a repository, or a specification change request. Its differences are classified with
 * {@link Contract}; the affected repositories, objects, fields, specifications and endpoints are found by following the
 * same stored links as lineage; and each endpoint is judged in its own direction (request or response).
 */
@Service
@Transactional(readOnly = true)
public class ImpactService {

    public record Subject(String kind, UUID id, String name, String description) {
    }

    /** An affected repository, object or field. {@code level}: how it is affected, when that can be judged. */
    public record Item(String kind, UUID id, String name, String detail, UUID projectId, UUID repositoryId, Level level, String why) {
    }

    public record EndpointImpact(UUID endpointId, String name, String route, UUID projectId, String projectName, boolean workingCopy,
                                 Direction direction, String place, String via, Level level, List<String> reasons) {
    }

    public record SpecImpact(UUID projectId, String projectName, boolean workingCopy, Level level, int endpoints, List<String> objects) {
    }

    /** The differences seen by one user of the change (a project copy pinned at an older version sees more). */
    public record Comparison(String title, Level asRequest, Level asResponse, List<Change> changes) {
    }

    public record Report(Subject subject, Level overall, Level asRequest, Level asResponse, List<Change> changes, List<Comparison> comparisons,
                         List<Item> repositories, List<Item> objects, List<Item> fields, List<SpecImpact> specifications,
                         List<EndpointImpact> endpoints, List<String> notes) {
    }

    /** One change of a scan, judged on its own (direction unknown), with how many canonical definitions it reaches. */
    public record ScanChange(UUID id, String subjectType, String changeType, String summary, UUID subjectId, UUID objectId, Level level,
                             int canonicalMappings) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_SCAN_CHANGES = 1000;

    private final CanonicalVersions versions;
    private final CanonicalFields canonicalFields;
    private final CanonicalObjects canonicalObjects;
    private final CanonicalObjectFields members;
    private final CanonicalObjectRelationships relationships;
    private final FieldMappings fieldMappings;
    private final ObjectMappings objectMappings;
    private final SpecObjectReferences references;
    private final SpecReferenceService referenceService;
    private final DiscoveredChanges discoveredChanges;
    private final DiscoveredFields fields;
    private final DiscoveredObjects objects;
    private final DiscoveredRelationships discoveredRelationships;
    private final CodeRepositories repositories;
    private final RepositoryScans scans;
    private final PayloadRepository payloads;
    private final ApiUsage usage;
    private final ChangeService changeRequests;
    private final dev.specbuilder.repository.FieldDefinitionRepository fieldDefinitions;

    public ImpactService(CanonicalVersions versions, CanonicalFields canonicalFields, CanonicalObjects canonicalObjects, CanonicalObjectFields members,
                         CanonicalObjectRelationships relationships, FieldMappings fieldMappings, ObjectMappings objectMappings,
                         SpecObjectReferences references, SpecReferenceService referenceService, DiscoveredChanges discoveredChanges,
                         DiscoveredFields fields, DiscoveredObjects objects, DiscoveredRelationships discoveredRelationships,
                         CodeRepositories repositories, RepositoryScans scans, PayloadRepository payloads, ApiUsage usage,
                         ChangeService changeRequests, dev.specbuilder.repository.FieldDefinitionRepository fieldDefinitions) {
        this.versions = versions;
        this.canonicalFields = canonicalFields;
        this.canonicalObjects = canonicalObjects;
        this.members = members;
        this.relationships = relationships;
        this.fieldMappings = fieldMappings;
        this.objectMappings = objectMappings;
        this.references = references;
        this.referenceService = referenceService;
        this.discoveredChanges = discoveredChanges;
        this.fields = fields;
        this.objects = objects;
        this.discoveredRelationships = discoveredRelationships;
        this.repositories = repositories;
        this.scans = scans;
        this.payloads = payloads;
        this.usage = usage;
        this.changeRequests = changeRequests;
        this.fieldDefinitions = fieldDefinitions;
    }

    /** Collects what is affected while a report is built. */
    private final class Acc {
        final Map<String, Item> repos = new LinkedHashMap<>();
        final Map<String, Item> objs = new LinkedHashMap<>();
        final Map<String, Item> flds = new LinkedHashMap<>();
        final Map<String, EndpointImpact> eps = new LinkedHashMap<>();
        final Map<UUID, Object[]> specs = new LinkedHashMap<>();
        final List<Comparison> comparisons = new ArrayList<>();
        final Set<String> notes = new LinkedHashSet<>();

        void repo(UUID id, String why) {
            if (id == null) return;
            repositories.findById(id).ifPresent(r -> repos.putIfAbsent(r.getId().toString(), new Item("REPOSITORY", r.getId(), r.getName(), r.getLocation(),
                    null, r.getId(), null, why)));
        }

        void object(Item i) {
            objs.putIfAbsent(i.kind() + i.id(), i);
        }

        void field(Item i) {
            flds.putIfAbsent(i.kind() + i.id(), i);
        }

        /** A project object affected by these changes: its endpoints, each in its own direction. */
        void payload(Payload p, String why, List<Change> changes) {
            Level worst = Level.worst(Contract.worst(changes, Direction.REQUEST), Contract.worst(changes, Direction.RESPONSE));
            object(new Item("SPEC_OBJECT", p.getId(), p.getName(), "in " + p.getProject().getName(), p.getProject().getId(), null,
                    changes.isEmpty() ? null : worst, why));
            Object[] spec = specs.computeIfAbsent(p.getProject().getId(), k -> new Object[]{p.getProject().getName(), p.getProject().isDraft(),
                    new LinkedHashSet<String>(), new HashSet<UUID>(), null});
            @SuppressWarnings("unchecked") Set<String> names = (Set<String>) spec[2];
            names.add(p.getName());
            List<ApiUsage.Use> uses = usage.of(p.getId());
            if (uses.isEmpty() && !changes.isEmpty()) spec[4] = Level.worst((Level) spec[4], Level.ADDITIVE);
            for (ApiUsage.Use u : uses) {
                Level level = Contract.worst(changes, u.direction());
                List<String> reasons = new ArrayList<>();
                for (Change c : changes) {
                    if (c.as(u.direction()) == level && level.ordinal() >= Level.UNKNOWN.ordinal()) reasons.add(c.property() + ": " + c.reason());
                }
                if (reasons.isEmpty() && !changes.isEmpty()) reasons.add(changes.size() + " change(s), none harmful " + (u.direction() == Direction.REQUEST
                        ? "to what clients send" : "to what clients read"));
                String key = u.endpointId() + "|" + u.direction() + "|" + u.place() + "|" + u.via();
                EndpointImpact have = eps.get(key);
                if (have == null || have.level().ordinal() < level.ordinal()) {
                    eps.put(key, new EndpointImpact(u.endpointId(), u.endpointName(), u.route(), u.projectId(), u.projectName(), u.workingCopy(),
                            u.direction(), u.place(), u.via(), level, reasons.stream().distinct().limit(6).toList()));
                }
                @SuppressWarnings("unchecked") Set<UUID> eids = (Set<UUID>) spec[3];
                eids.add(u.endpointId());
                spec[4] = Level.worst((Level) spec[4], level);
            }
        }

        Report report(Subject subject, List<Change> changes, List<String> extraNotes) {
            List<EndpointImpact> endpoints = new ArrayList<>(eps.values());
            endpoints.sort(Comparator.comparing((EndpointImpact e) -> -e.level().ordinal()).thenComparing(EndpointImpact::projectName)
                    .thenComparing(EndpointImpact::name));
            List<SpecImpact> specList = new ArrayList<>();
            for (Map.Entry<UUID, Object[]> e : specs.entrySet()) {
                Object[] s = e.getValue();
                @SuppressWarnings("unchecked") Set<String> names = (Set<String>) s[2];
                @SuppressWarnings("unchecked") Set<UUID> eids = (Set<UUID>) s[3];
                specList.add(new SpecImpact(e.getKey(), (String) s[0], (boolean) s[1], (Level) s[4], eids.size(), new ArrayList<>(names)));
            }
            Level req = Contract.worst(changes, Direction.REQUEST), res = Contract.worst(changes, Direction.RESPONSE);
            for (Comparison c : comparisons) {
                req = Level.worst(req, c.asRequest());
                res = Level.worst(res, c.asResponse());
            }
            // The overall verdict: what the endpoints suffer if any use it, otherwise the worst either way.
            Level overall = null;
            for (EndpointImpact e : endpoints) overall = Level.worst(overall, e.level());
            if (overall == null) overall = Level.worst(req, res);
            if (changes.isEmpty() && comparisons.stream().allMatch(c -> c.changes().isEmpty())) {
                notes.add("No difference in the contract (type, presence, limits or allowed values).");
            }
            if (eps.isEmpty()) notes.add("No API endpoint uses what changed, so no endpoint is affected.");
            notes.addAll(extraNotes);
            return new Report(subject, overall, req, res, changes, comparisons, new ArrayList<>(repos.values()), new ArrayList<>(objs.values()),
                    new ArrayList<>(flds.values()), specList, endpoints, new ArrayList<>(notes));
        }
    }

    // ================================================================== canonical versions

    /** A canonical field or object version, against the approved version before it; project copies against the version they hold. */
    public Report canonicalVersion(UUID versionId) {
        CanonicalVersion v = versions.findById(versionId).orElseThrow(() -> new NotFoundException("Canonical version " + versionId + " not found"));
        CanonicalVersion base = previous(v);
        Acc acc = new Acc();
        List<String> notes = new ArrayList<>();
        String desc = v.getName() + (base == null ? " v" + v.getVersion() + " (first version)" : " v" + base.getVersion() + " → v" + v.getVersion());
        if (!approvedLike(v)) notes.add("v" + v.getVersion() + " isn't approved: this is what approving it would mean.");
        List<Change> changes;
        if (v.getSubjectType() == CanonicalVersion.SubjectType.FIELD) {
            FieldDef after = Definitions.field(v);
            changes = base == null ? List.of() : Contract.compare(Contract.of(v.getName(), Definitions.field(base), false), Contract.of(v.getName(), after, false));
            fieldUsers(acc, v.getSubjectId(), after, notes);
            for (FieldMapping m : fieldMappings.findByCanonicalId(v.getSubjectId())) {
                if (m.getStatus() == Mapping.Status.REJECTED) continue;
                fields.findById(m.getDiscoveredId()).ifPresent(f -> {
                    List<Change> gap = Contract.compare(Contract.ofDiscovered(InventoryReconciler.fieldStateOf(f)).named(v.getName(), false),
                            Contract.of(v.getName(), after, false)).stream().filter(c -> !"description".equals(c.aspect())).toList();
                    acc.field(discoveredItem(f, m, gap));
                    acc.repo(f.getRepositoryId(), "has fields mapped to " + v.getName());
                });
            }
        } else {
            Map<String, Prop> after = shape(v, new HashSet<>());
            changes = base == null ? List.of() : Contract.compare(shape(base, new HashSet<>()), after);
            objectUsers(acc, v, after, notes);
            for (ObjectMapping m : objectMappings.findByCanonicalId(v.getSubjectId())) {
                if (m.getStatus() == Mapping.Status.REJECTED) continue;
                objects.findById(m.getDiscoveredId()).ifPresent(o -> {
                    acc.object(new Item("DISCOVERED_OBJECT", o.getId(), o.getName(), o.getQualifiedName(), null, o.getRepositoryId(), null,
                            mappingWhy(m)));
                    acc.repo(o.getRepositoryId(), "has objects mapped to " + v.getName());
                });
            }
        }
        if (base == null) notes.add("There is no earlier approved version to compare with.");
        return acc.report(new Subject("CANONICAL_" + v.getSubjectType().name(), v.getId(), v.getName(), desc), changes, notes);
    }

    /** Canonical objects holding the field, and the project copies of them (each against the field version it was copied with). */
    private void fieldUsers(Acc acc, UUID fieldId, FieldDef after, List<String> notes) {
        Set<UUID> objectsSeen = new HashSet<>();
        for (CanonicalObjectField m : members.findByCanonicalFieldId(fieldId)) {
            CanonicalVersion ov = versions.findById(m.getObjectVersionId()).orElse(null);
            if (ov == null || !isEffective(ov)) continue;
            if (objectsSeen.add(ov.getSubjectId())) {
                acc.object(new Item("CANONICAL_OBJECT", ov.getSubjectId(), ov.getName(), "v" + ov.getVersion() + " holds it as " + m.getPropertyName(),
                        null, null, null, "needs a new version to take the change"));
            }
        }
        // Copies: every project copy of an object whose copied version holds the field.
        for (UUID objectId : objectsOfField(fieldId)) {
            for (SpecObjectReference r : references.findByCanonicalObjectId(objectId)) {
                CanonicalVersion copied = versions.findBySubjectIdAndVersion(objectId, r.getCanonicalVersion()).orElse(null);
                if (copied == null) continue;
                for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(copied.getId())) {
                    if (!m.getCanonicalFieldId().equals(fieldId) || m.getFieldVersion() == null) continue;
                    FieldDef had = versions.findBySubjectIdAndVersion(fieldId, m.getFieldVersion()).map(Definitions::field).orElse(null);
                    if (had == null) continue;
                    List<Change> changes = Contract.compare(Contract.of(m.getPropertyName(), had, m.isRequired()), Contract.of(m.getPropertyName(), after, m.isRequired()));
                    payloads.findById(r.getPayloadId()).ifPresent(p -> {
                        acc.comparisons.add(comparison(p.getProject().getName() + " · " + p.getName() + "." + m.getPropertyName() + " (field v" + m.getFieldVersion() + ")", changes));
                        acc.payload(p, "copy of " + copied.getName() + " v" + copied.getVersion() + ", holding the field as " + m.getPropertyName(), changes);
                    });
                }
            }
        }
        // Field inventory copies: each against the version it was copied at. Which of the project's objects took the entry
        // isn't recorded (it is copied into them by value), so no endpoint is traced from here.
        boolean copies = false;
        for (dev.specbuilder.domain.FieldDefinition d : fieldDefinitions.findByCanonicalFieldId(fieldId)) {
            if (d.getCanonicalVersion() == null) continue;
            FieldDef had = versions.findBySubjectIdAndVersion(fieldId, d.getCanonicalVersion()).map(Definitions::field).orElse(null);
            if (had == null) continue;
            copies = true;
            String name = d.getField().getName();
            List<Change> changes = Contract.compare(Contract.of(name, had, false), Contract.of(name, after, false));
            dev.specbuilder.domain.Project p = d.getProject();
            acc.comparisons.add(comparison(p.getName() + " · field inventory · " + name + " (copy of v" + d.getCanonicalVersion() + ")", changes));
            acc.field(new Item("PROJECT_FIELD", d.getId(), name, "field inventory of " + p.getName() + (p.isDraft() ? " (working copy)" : ""),
                    p.getId(), null, changes.isEmpty() ? null : Level.worst(Contract.worst(changes, Direction.REQUEST), Contract.worst(changes, Direction.RESPONSE)),
                    "copy of v" + d.getCanonicalVersion()));
        }
        if (copies) notes.add(LineageService.PROJECT_FIELD_NOTE);
        if (objectsSeen.isEmpty()) notes.add("No canonical object holds this field yet.");
    }

    /** Every canonical object with any version holding the field. */
    private Set<UUID> objectsOfField(UUID fieldId) {
        Set<UUID> out = new LinkedHashSet<>();
        for (CanonicalObjectField m : members.findByCanonicalFieldId(fieldId)) versions.findById(m.getObjectVersionId()).ifPresent(v -> out.add(v.getSubjectId()));
        return out;
    }

    /** Canonical objects that hold or extend the object, and the project copies of it (each against the version it holds). */
    private void objectUsers(Acc acc, CanonicalVersion v, Map<String, Prop> after, List<String> notes) {
        for (CanonicalObjectRelationship r : relationships.findByTargetObjectId(v.getSubjectId())) {
            CanonicalVersion holder = versions.findById(r.getObjectVersionId()).orElse(null);
            if (holder == null || !isEffective(holder)) continue;
            acc.object(new Item("CANONICAL_OBJECT", holder.getSubjectId(), holder.getName(), "v" + holder.getVersion() + " "
                    + r.getType().name().toLowerCase(Locale.ROOT) + " it" + (r.getPropertyName() == null ? "" : " as " + r.getPropertyName()), null, null,
                    null, "needs a new version to take the change"));
        }
        Map<Integer, List<Change>> byVersion = new HashMap<>();
        for (SpecObjectReference r : references.findByCanonicalObjectId(v.getSubjectId())) {
            List<Change> changes = byVersion.computeIfAbsent(r.getCanonicalVersion(), n -> versions.findBySubjectIdAndVersion(v.getSubjectId(), n)
                    .map(had -> Contract.compare(shape(had, new HashSet<>()), after)).orElse(List.of()));
            payloads.findById(r.getPayloadId()).ifPresent(p -> {
                acc.comparisons.add(comparison(p.getProject().getName() + " · " + p.getName() + " (copy of v" + r.getCanonicalVersion() + ")", changes));
                acc.payload(p, "copy of " + v.getName() + " v" + r.getCanonicalVersion(), changes);
            });
        }
        if (references.findByCanonicalObjectId(v.getSubjectId()).isEmpty()) notes.add("No project uses this canonical object.");
    }

    /** An object version's properties: an extended object's first, then its fields (at their pinned, or else current, versions) and relationships. */
    Map<String, Prop> shape(CanonicalVersion v, Set<UUID> seen) {
        Map<String, Prop> out = new LinkedHashMap<>();
        if (!seen.add(v.getId())) return out;
        List<CanonicalObjectRelationship> rels = relationships.findByObjectVersionIdOrderByPosition(v.getId());
        for (CanonicalObjectRelationship r : rels) {
            if (r.getType() != CanonicalObjectRelationship.Type.INHERITS) continue;
            CanonicalVersion parent = r.getTargetVersion() != null ? versions.findBySubjectIdAndVersion(r.getTargetObjectId(), r.getTargetVersion()).orElse(null)
                    : effective(r.getTargetObjectId());
            if (parent != null) out.putAll(shape(parent, seen));
        }
        for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) {
            CanonicalVersion fv = m.getFieldVersion() != null ? versions.findBySubjectIdAndVersion(m.getCanonicalFieldId(), m.getFieldVersion()).orElse(null)
                    : effective(m.getCanonicalFieldId());
            if (fv != null) out.put(m.getPropertyName(), Contract.of(m.getPropertyName(), Definitions.field(fv), m.isRequired()));
        }
        for (CanonicalObjectRelationship r : rels) {
            if (r.getType() == CanonicalObjectRelationship.Type.INHERITS) continue;
            String target = canonicalObjects.findById(r.getTargetObjectId()).map(CanonicalObject::getName).orElse("?");
            String name = r.getPropertyName() != null ? r.getPropertyName() : Character.toLowerCase(target.charAt(0)) + target.substring(1);
            out.put(name, Contract.object(name, target, r.many(), r.isRequired(), r.getDescription()));
        }
        return out;
    }

    private CanonicalVersion previous(CanonicalVersion v) {
        if (!approvedLike(v)) {
            Canonical c = subject(v.getSubjectId());
            return c == null || c.getCurrentVersion() == null ? null : versions.findBySubjectIdAndVersion(v.getSubjectId(), c.getCurrentVersion()).orElse(null);
        }
        for (CanonicalVersion o : versions.findBySubjectIdOrderByVersionDesc(v.getSubjectId())) {
            if (o.getVersion() < v.getVersion() && approvedLike(o)) return o;
        }
        return null;
    }

    private static boolean approvedLike(CanonicalVersion v) {
        return v.getStatus() == CanonicalVersion.Status.APPROVED || v.getStatus() == CanonicalVersion.Status.SUPERSEDED;
    }

    private Canonical subject(UUID id) {
        return canonicalObjects.findById(id).map(o -> (Canonical) o).or(() -> canonicalFields.findById(id).map(f -> f)).orElse(null);
    }

    private CanonicalVersion effective(UUID subjectId) {
        Canonical c = subject(subjectId);
        if (c == null) return null;
        Integer n = c.getCurrentVersion() != null ? c.getCurrentVersion() : c.getOpenVersion();
        return n == null ? null : versions.findBySubjectIdAndVersion(subjectId, n).orElse(null);
    }

    private boolean isEffective(CanonicalVersion v) {
        CanonicalVersion e = effective(v.getSubjectId());
        return e != null && e.getId().equals(v.getId());
    }

    // ================================================================== repository changes

    /** The changes a scan found, each judged on its own, worst first. */
    public List<ScanChange> scanChanges(UUID scanId) {
        if (!scans.existsById(scanId)) throw new NotFoundException("Scan " + scanId + " not found");
        List<ScanChange> out = new ArrayList<>();
        for (DiscoveredChange c : discoveredChanges.findByScanIdOrderBySubjectTypeAscChangeTypeAsc(scanId)) {
            if (out.size() >= MAX_SCAN_CHANGES) break;
            List<Change> changes = changesOf(c);
            int mapped = switch (c.getSubjectType()) {
                case FIELD -> (int) fieldMappings.findByDiscoveredId(c.getSubjectId()).stream().filter(m -> m.getStatus() != Mapping.Status.REJECTED).count();
                case OBJECT -> (int) objectMappings.findByDiscoveredId(c.getSubjectId()).stream().filter(m -> m.getStatus() != Mapping.Status.REJECTED).count();
                case RELATIONSHIP -> 0;
            };
            out.add(new ScanChange(c.getId(), c.getSubjectType().name(), c.getChangeType().name(), c.getSummary(), c.getSubjectId(), c.getObjectId(),
                    Contract.worst(changes, Direction.UNKNOWN), mapped));
        }
        out.sort(Comparator.comparing((ScanChange s) -> -s.level().ordinal()).thenComparing(s -> -s.canonicalMappings()));
        return out;
    }

    /** One change a scan found: its own differences, the canonical definitions it is mapped to, and the endpoints that carry them. */
    public Report discoveredChange(UUID changeId) {
        DiscoveredChange c = discoveredChanges.findById(changeId).orElseThrow(() -> new NotFoundException("Change " + changeId + " not found"));
        Acc acc = new Acc();
        List<String> notes = new ArrayList<>();
        List<Change> changes = changesOf(c);
        acc.repo(c.getRepositoryId(), "where the change was found" + (c.getCommitId() == null ? "" : " (commit " + c.getCommitId().substring(0, Math.min(10, c.getCommitId().length())) + ")"));
        String name = c.getSummary();
        UUID objectId = c.getObjectId() != null ? c.getObjectId() : c.getSubjectType() == DiscoveredChange.Subject.OBJECT ? c.getSubjectId() : null;
        DiscoveredObject owner = objectId == null ? null : objects.findById(objectId).orElse(null);
        if (owner != null) {
            acc.object(new Item("DISCOVERED_OBJECT", owner.getId(), owner.getName(), owner.getQualifiedName(), null, owner.getRepositoryId(),
                    null, c.getSubjectType() == DiscoveredChange.Subject.OBJECT ? "changed" : "holds what changed"));
            for (DiscoveredRelationship r : discoveredRelationships.findByToObjectIdAndRemovedInScanIdIsNull(owner.getId())) {
                objects.findById(r.getFromObjectId()).ifPresent(o -> acc.object(new Item("DISCOVERED_OBJECT", o.getId(), o.getName(), o.getQualifiedName(),
                        null, o.getRepositoryId(), null, r.getType().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + owner.getName()
                        + (r.getViaFieldName() == null ? "" : " (field " + r.getViaFieldName() + ")"))));
            }
        }
        if (c.getSubjectType() == DiscoveredChange.Subject.FIELD) {
            DiscoveredField f = fields.findById(c.getSubjectId()).orElse(null);
            if (f != null) name = (owner == null ? "" : owner.getName() + ".") + f.getName();
            for (FieldMapping m : fieldMappings.findByDiscoveredId(c.getSubjectId())) {
                if (m.getStatus() == Mapping.Status.REJECTED) continue;
                CanonicalField cf = canonicalFields.findById(m.getCanonicalId()).orElse(null);
                if (cf == null) continue;
                CanonicalVersion cv = effective(cf.getId());
                List<Change> gap = List.of();
                if (cv != null && f != null && f.getRemovedInScanId() == null) {
                    gap = Contract.compare(Contract.ofDiscovered(InventoryReconciler.fieldStateOf(f)).named(cf.getName(), false),
                            Contract.of(cf.getName(), Definitions.field(cv), false)).stream().filter(x -> !"description".equals(x.aspect())).toList();
                }
                acc.field(new Item("CANONICAL_FIELD", cf.getId(), cf.getName(), gap.isEmpty() ? "matches the canonical definition"
                        : "now differs from the canonical definition: " + String.join("; ", gap.stream().map(x -> x.aspect() + " " + x.before() + " here, " + x.after() + " canonical").toList()),
                        null, null, Contract.worst(changes, Direction.UNKNOWN), mappingWhy(m)));
                for (FieldMapping other : fieldMappings.findByCanonicalId(cf.getId())) {
                    if (other.getDiscoveredId().equals(c.getSubjectId()) || other.getStatus() == Mapping.Status.REJECTED) continue;
                    fields.findById(other.getDiscoveredId()).ifPresent(of -> acc.repo(of.getRepositoryId(), "also implements " + cf.getName()));
                }
                // Where the canonical field travels: copies of objects holding it, each under its property name.
                for (UUID oid : objectsOfField(cf.getId())) {
                    for (SpecObjectReference r : references.findByCanonicalObjectId(oid)) {
                        versions.findBySubjectIdAndVersion(oid, r.getCanonicalVersion()).ifPresent(copied -> {
                            for (CanonicalObjectField mem : members.findByObjectVersionIdOrderByPosition(copied.getId())) {
                                if (!mem.getCanonicalFieldId().equals(cf.getId())) continue;
                                List<Change> renamed = changes.stream().map(x -> new Change(mem.getPropertyName(), x.aspect(), x.before(), x.after(),
                                        x.request(), x.response(), x.reason())).toList();
                                payloads.findById(r.getPayloadId()).ifPresent(p -> acc.payload(p, "carries " + cf.getName() + " as " + mem.getPropertyName()
                                        + " (copy of " + copied.getName() + " v" + copied.getVersion() + ")", renamed));
                            }
                        });
                    }
                }
            }
            if (acc.flds.isEmpty()) notes.add("This field isn't mapped to a canonical field, so no specification is affected through the registry.");
        } else if (c.getSubjectType() == DiscoveredChange.Subject.OBJECT) {
            if (owner != null) name = owner.getName();
            for (ObjectMapping m : objectMappings.findByDiscoveredId(c.getSubjectId())) {
                if (m.getStatus() == Mapping.Status.REJECTED) continue;
                canonicalObjects.findById(m.getCanonicalId()).ifPresent(co -> {
                    acc.object(new Item("CANONICAL_OBJECT", co.getId(), co.getName(), null, null, null, Contract.worst(changes, Direction.UNKNOWN), mappingWhy(m)));
                    for (SpecObjectReference r : references.findByCanonicalObjectId(co.getId())) {
                        payloads.findById(r.getPayloadId()).ifPresent(p -> acc.payload(p, "copy of " + co.getName() + " v" + r.getCanonicalVersion(), changes));
                    }
                });
            }
            notes.add("Changes to the object's fields are separate changes of the same scan; open them to see their impact.");
        } else {
            notes.add("A relationship change: its effect depends on how the objects are used, so it is classified Unknown unless it only adds.");
        }
        return acc.report(new Subject("DISCOVERED_" + c.getSubjectType().name(), c.getId(), name,
                c.getChangeType().name().toLowerCase(Locale.ROOT) + ": " + c.getSummary()), changes, notes);
    }

    @SuppressWarnings("unchecked")
    private List<Change> changesOf(DiscoveredChange c) {
        Map<String, Object> before = c.getBeforeState() == null ? null : JSON.readValue(c.getBeforeState(), Map.class);
        Map<String, Object> after = c.getAfterState() == null ? null : JSON.readValue(c.getAfterState(), Map.class);
        switch (c.getSubjectType()) {
            case FIELD -> {
                Map<String, Prop> b = new LinkedHashMap<>(), a = new LinkedHashMap<>();
                if (before != null) {
                    Prop p = Contract.ofDiscovered(before);
                    b.put(p.name(), p);
                }
                if (after != null) {
                    Prop p = Contract.ofDiscovered(after);
                    a.put(p.name(), p);
                }
                return Contract.compare(b, a);
            }
            case OBJECT -> {
                String n = String.valueOf((after != null ? after : before).get("name"));
                if (before == null) return List.of(new Change(n, "object", null, "new", Level.ADDITIVE, Level.ADDITIVE, "a new object"));
                if (after == null) return List.of(new Change(n, "object", "defined", null, Level.POTENTIALLY_BREAKING, Level.BREAKING,
                        "removed from the source: data mapped from it no longer has a source"));
                List<Change> out = new ArrayList<>();
                if (!Objects.equals(before.get("parentName"), after.get("parentName"))) {
                    out.add(new Change(n, "extends", str(before.get("parentName")), str(after.get("parentName")), Level.UNKNOWN, Level.UNKNOWN,
                            "now extends a different type: inherited fields may have changed"));
                }
                for (String k : List.of("description", "annotations", "metadata", "businessDomain")) {
                    if (!Objects.equals(before.get(k), after.get(k))) {
                        out.add(new Change(n, k, str(before.get(k)), str(after.get(k)), Level.COMPATIBLE, Level.COMPATIBLE, "doesn't change the data it holds"));
                    }
                }
                return out;
            }
            default -> {
                Map<String, Object> s = after != null ? after : before;
                String n = str(s == null ? null : s.get("toName"));
                if (before == null) return List.of(new Change(n, "relationship", null, str(after.get("type")), Level.ADDITIVE, Level.ADDITIVE, "a new relationship"));
                if (after == null) return List.of(new Change(n, "relationship", str(before.get("type")), null, Level.UNKNOWN, Level.UNKNOWN,
                        "a relationship was removed: whether that breaks anything depends on its use"));
                return List.of(new Change(n, "relationship", str(before), str(after), Level.UNKNOWN, Level.UNKNOWN, "a relationship changed"));
            }
        }
    }

    // ================================================================== specification changes

    /** A project change request: its objects and endpoints, against the live project, for the live project's endpoints. */
    public Report specChange(UUID changeId) {
        ChangeService.ChangeView view = changeRequests.get(changeId);
        Acc acc = new Acc();
        List<String> notes = new ArrayList<>();
        List<Change> all = new ArrayList<>();
        Map<String, Payload> live = new HashMap<>();
        if (view.projectId() != null) for (Payload p : payloads.findByProjectId(view.projectId())) live.put(p.getName(), p);
        Map<UUID, SpecObjectReference> refs = new HashMap<>();
        if (view.projectId() != null) for (SpecObjectReference r : references.findByProjectId(view.projectId())) refs.put(r.getPayloadId(), r);
        for (ProjectDiff.Item item : view.items() == null ? List.<ProjectDiff.Item>of() : view.items()) {
            if ("Payloads".equals(item.section())) {
                List<Change> changes = payloadChanges(item);
                Payload p = live.get(item.key());
                if (item.change() == ProjectDiff.Change.ADDED) {
                    acc.object(new Item("SPEC_OBJECT", null, item.key(), "new in this change", view.projectId(), null, Level.ADDITIVE, "added"));
                    continue;
                }
                all.addAll(changes.stream().map(c -> new Change(item.key() + "." + c.property(), c.aspect(), c.before(), c.after(), c.request(), c.response(), c.reason())).toList());
                if (p == null) continue;
                acc.comparisons.add(comparison(item.key(), changes));
                acc.payload(p, item.change() == ProjectDiff.Change.REMOVED ? "removed by this change" : "changed by this change", changes);
                SpecObjectReference ref = refs.get(p.getId());
                if (ref != null) canonicalObjects.findById(ref.getCanonicalObjectId()).ifPresent(co -> {
                    acc.object(new Item("CANONICAL_OBJECT", co.getId(), co.getName(), "the project's copy of v" + ref.getCanonicalVersion() + " is " +
                            (item.change() == ProjectDiff.Change.REMOVED ? "removed" : "changed, so it departs from the canonical definition"), null, null, null,
                            "copied from"));
                    for (ObjectMapping m : objectMappings.findByCanonicalId(co.getId())) {
                        if (m.getStatus() == Mapping.Status.REJECTED) continue;
                        objects.findById(m.getDiscoveredId()).ifPresent(o -> acc.repo(o.getRepositoryId(), "implements " + co.getName() + " (" + o.getName() + ")"));
                    }
                });
            } else if ("Endpoints".equals(item.section())) {
                List<Change> changes = endpointChanges(item);
                all.addAll(changes);
                Level req = Contract.worst(changes, Direction.REQUEST), res = Contract.worst(changes, Direction.RESPONSE);
                acc.comparisons.add(new Comparison("Endpoint " + item.key(), req, res, changes));
            }
        }
        if (view.items() == null || view.items().isEmpty()) notes.add("The change has no differences from the live project.");
        if (view.projectId() == null) notes.add("A new project: nothing uses it yet.");
        notes.add("Endpoints are those of the live project; a payload's direction comes from how they use it.");
        return acc.report(new Subject("SPEC_CHANGE", view.id(), view.projectName(), (view.title() == null ? "Change" : view.title()) + " (" +
                view.status().name().toLowerCase(Locale.ROOT) + ")"), all, notes);
    }

    private static List<Change> payloadChanges(ProjectDiff.Item item) {
        return Contract.compare(props(item.before()), props(item.after()));
    }

    private static Map<String, Prop> props(JsonNode payload) {
        Map<String, Prop> out = new LinkedHashMap<>();
        if (payload == null || payload.get("fields") == null) return out;
        for (JsonNode f : payload.get("fields")) {
            Prop p = Contract.ofExported(f);
            if (p.name() != null) out.put(p.name(), p);
        }
        return out;
    }

    /** An endpoint's own contract: its route, bodies, responses and parameters. */
    private static List<Change> endpointChanges(ProjectDiff.Item item) {
        String n = item.key();
        JsonNode b = item.before(), a = item.after();
        if (b == null) return List.of(new Change(n, "endpoint", null, "new", Level.ADDITIVE, Level.ADDITIVE, "a new endpoint"));
        if (a == null) return List.of(new Change(n, "endpoint", "defined", null, Level.BREAKING, Level.BREAKING, "removed: clients calling it fail"));
        List<Change> out = new ArrayList<>();
        for (String k : List.of("httpMethod", "path", "channel", "operation")) {
            if (!Objects.equals(text(b, k), text(a, k))) out.add(new Change(n, k, text(b, k), text(a, k), Level.BREAKING, Level.BREAKING, "clients call it differently"));
        }
        if (!Objects.equals(text(b, "requestPayload"), text(a, "requestPayload"))) {
            out.add(new Change(n, "request body", text(b, "requestPayload"), text(a, "requestPayload"), Level.BREAKING, Level.COMPATIBLE,
                    "clients must send a different object"));
        }
        if (!Objects.equals(text(b, "messagePayload"), text(a, "messagePayload"))) {
            out.add(new Change(n, "message", text(b, "messagePayload"), text(a, "messagePayload"), Level.BREAKING, Level.BREAKING, "a different message"));
        }
        Map<String, String> rb = responses(b), ra = responses(a);
        for (Map.Entry<String, String> e : rb.entrySet()) {
            if (!ra.containsKey(e.getKey())) out.add(new Change(n, "response " + e.getKey(), e.getValue(), null, Level.COMPATIBLE, Level.BREAKING,
                    "clients handling this response no longer get it"));
            else if (!Objects.equals(e.getValue(), ra.get(e.getKey()))) out.add(new Change(n, "response " + e.getKey(), e.getValue(), ra.get(e.getKey()),
                    Level.COMPATIBLE, Level.BREAKING, "the response holds a different object"));
        }
        for (Map.Entry<String, String> e : ra.entrySet()) {
            if (!rb.containsKey(e.getKey())) out.add(new Change(n, "response " + e.getKey(), null, e.getValue(), Level.COMPATIBLE, Level.POTENTIALLY_BREAKING,
                    "a new response clients may not handle"));
        }
        Map<String, Boolean> pb = params(b), pa = params(a);
        for (Map.Entry<String, Boolean> e : pa.entrySet()) {
            Boolean was = pb.get(e.getKey());
            if (was == null) out.add(e.getValue() ? new Change(n, "parameter " + e.getKey(), null, "required", Level.BREAKING, Level.COMPATIBLE,
                    "a new required parameter: clients that don't send it are refused")
                    : new Change(n, "parameter " + e.getKey(), null, "optional", Level.ADDITIVE, Level.ADDITIVE, "a new optional parameter"));
            else if (!was && e.getValue()) out.add(new Change(n, "parameter " + e.getKey(), "optional", "required", Level.BREAKING, Level.COMPATIBLE, "now required"));
            else if (was && !e.getValue()) out.add(new Change(n, "parameter " + e.getKey(), "required", "optional", Level.COMPATIBLE, Level.COMPATIBLE, "now optional"));
        }
        for (String k : pb.keySet()) {
            if (!pa.containsKey(k)) out.add(new Change(n, "parameter " + k, pb.get(k) ? "required" : "optional", null, Level.POTENTIALLY_BREAKING,
                    Level.COMPATIBLE, "removed: clients that still send it may be refused"));
        }
        if (!Objects.equals(String.valueOf(b.get("security")), String.valueOf(a.get("security")))) {
            out.add(new Change(n, "security", String.valueOf(b.get("security")), String.valueOf(a.get("security")), Level.POTENTIALLY_BREAKING,
                    Level.POTENTIALLY_BREAKING, "clients may need different credentials"));
        }
        if (out.isEmpty()) out.add(new Change(n, "details", null, null, Level.COMPATIBLE, Level.COMPATIBLE, "description, tags or rules only"));
        return out;
    }

    private static Map<String, String> responses(JsonNode e) {
        Map<String, String> out = new LinkedHashMap<>();
        if (e.get("responses") != null) for (JsonNode r : e.get("responses")) out.put(text(r, "statusCode"), text(r, "payload"));
        return out;
    }

    private static Map<String, Boolean> params(JsonNode e) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        if (e.get("parameters") != null) for (JsonNode p : e.get("parameters")) {
            out.put(text(p, "location") + " " + text(p, "name"), p.get("required") != null && p.get("required").asBoolean());
        }
        return out;
    }

    // ================================================================== helpers

    private static Comparison comparison(String title, List<Change> changes) {
        return new Comparison(title, Contract.worst(changes, Direction.REQUEST), Contract.worst(changes, Direction.RESPONSE), changes);
    }

    private Item discoveredItem(DiscoveredField f, Mapping m, List<Change> gap) {
        String owner = objects.findById(f.getObjectId()).map(DiscoveredObject::getName).orElse("?");
        String detail = gap.isEmpty() ? "conforms to the new definition"
                : "differs from the new definition: " + String.join("; ", gap.stream().map(x -> x.aspect() + " " + x.before() + " here, " + x.after() + " canonical").toList());
        return new Item("DISCOVERED_FIELD", f.getId(), owner + "." + f.getName(), detail, null, f.getRepositoryId(),
                gap.isEmpty() ? Level.COMPATIBLE : Level.worst(Contract.worst(gap, Direction.UNKNOWN), Level.UNKNOWN), mappingWhy(m));
    }

    private static String mappingWhy(Mapping m) {
        return m.getStatus() == Mapping.Status.APPROVED ? "approved mapping (" + m.getMappingType().name().toLowerCase(Locale.ROOT) + ")"
                : "proposed mapping, not yet reviewed (inferred)";
    }

    private static String text(JsonNode n, String k) {
        JsonNode v = n == null ? null : n.get(k);
        return v == null || v.isNull() ? null : v.isString() ? v.asString() : v.toString();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
