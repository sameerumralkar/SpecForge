package dev.specbuilder.intel.registry;

import dev.specbuilder.intel.inventory.*;
import dev.specbuilder.intel.registry.CanonicalVersion.Status;
import dev.specbuilder.intel.registry.CanonicalVersion.SubjectType;
import dev.specbuilder.intel.registry.Definitions.FieldDef;
import dev.specbuilder.intel.registry.Definitions.ObjectDef;
import dev.specbuilder.intel.repo.CodeRepositories;
import dev.specbuilder.intel.repo.SourceArtifacts;
import dev.specbuilder.security.Access;
import dev.specbuilder.security.AuditService;
import dev.specbuilder.security.Feature;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The canonical registry: business domains, canonical fields and objects, their versions and their mappings to what
 * the repositories define. Nothing here is canonical until approved: edits make a draft version, a draft is submitted,
 * and someone with CANONICAL_APPROVE (never the person who submitted it, when four-eyes approval is on) approves or
 * rejects it. Approved versions never change. Discovered definitions are only ever read.
 */
@Service
@Transactional
public class RegistryService {

    private static final Logger log = LoggerFactory.getLogger(RegistryService.class);

    // ================================================================== requests and views

    public record DomainRequest(String name, String description, String owner) {
    }

    public record DomainView(UUID id, String name, String description, String owner, long fields, long objects, String createdBy,
                             Instant createdAt, String updatedBy, Instant updatedAt) {
    }

    public record FieldRequest(String name, UUID domainId, FieldDef definition, String changeNote) {
    }

    public record MemberRequest(UUID canonicalFieldId, String propertyName, Boolean required, String description) {
    }

    public record RelationshipRequest(UUID targetObjectId, CanonicalObjectRelationship.Type type, String propertyName, String cardinality,
                                      Boolean required, String description) {
    }

    public record ObjectRequest(String name, UUID domainId, String description, String example, String changeNote, List<MemberRequest> members,
                                List<RelationshipRequest> relationships) {
    }

    public record DecisionRequest(String comment) {
    }

    /** A field or object in lists: its identity, its approved version and its open one. */
    public record Summary(UUID id, String kind, String name, UUID domainId, String domainName, String status, Integer currentVersion,
                          Integer openVersion, String openStatus, String type, String description, int fields, long mappings, long uses,
                          String updatedBy, Instant updatedAt) {
    }

    public record MemberView(UUID canonicalFieldId, String fieldName, String propertyName, boolean required, String description,
                             Integer fieldVersion, Integer fieldCurrentVersion, String fieldStatus, FieldDef definition, boolean newerAvailable) {
    }

    public record RelationshipView(UUID targetObjectId, String targetName, Integer targetVersion, Integer targetCurrentVersion,
                                   String type, String propertyName, String cardinality, boolean required, String description,
                                   boolean newerAvailable) {
    }

    public record VersionView(UUID id, String kind, UUID subjectId, String name, int version, String status, Object definition,
                              List<MemberView> members, List<RelationshipView> relationships, String changeNote, String createdBy,
                              Instant createdAt, Instant updatedAt, String submittedBy, Instant submittedAt, String decidedBy,
                              Instant decidedAt, String decisionComment, boolean canEdit, boolean canApprove, String approveBlockedBy) {
    }

    public record VersionSummary(UUID id, String kind, UUID subjectId, String name, String domainName, int version, String status,
                                 String changeNote, String createdBy, Instant createdAt, String submittedBy, Instant submittedAt,
                                 String decidedBy, Instant decidedAt, long proposedMappings) {
    }

    /** One side of a mapping: what a repository defines. */
    public record DiscoveredRef(UUID id, String name, String objectName, UUID objectId, String repositoryName, UUID repositoryId,
                                String path, String type, boolean removed) {
    }

    public record MappingView(UUID id, String kind, UUID canonicalId, String canonicalName, DiscoveredRef discovered, String mappingType,
                              String transformation, String status, String createdBy, Instant createdAt, String decidedBy,
                              Instant decidedAt, String decisionComment) {
    }

    public record ObjectUse(UUID objectId, String objectName, int version, String status) {
    }

    public record ProjectUse(UUID projectId, String projectName, String payloadName, int version) {
    }

    public record Detail(Summary summary, VersionView current, VersionView open, List<VersionSummary> versions, List<MappingView> mappings,
                         boolean mappingsHidden, List<ObjectUse> usedIn, List<ProjectUse> projects) {
    }

    public record MappingRequest(String kind, UUID canonicalId, List<UUID> discoveredIds, Mapping.Type mappingType, String transformation) {
    }

    public record Queue(List<VersionSummary> versions, List<MappingView> mappings) {
    }

    public record VersionDiff(String kind, String name, Integer fromVersion, int toVersion, List<String> changes) {
    }

    // ================================================================== state

    final CanonicalDomains domains;
    final CanonicalFields fields;
    final CanonicalObjects objects;
    final CanonicalVersions versions;
    final CanonicalObjectFields members;
    final CanonicalObjectRelationships relationships;
    final FieldMappings fieldMappings;
    final ObjectMappings objectMappings;
    final SpecObjectReferences references;
    private final DiscoveredFields discoveredFields;
    private final DiscoveredObjects discoveredObjects;
    private final CodeRepositories repositories;
    private final SourceArtifacts artifacts;
    private final dev.specbuilder.repository.ProjectRepository projects;
    private final dev.specbuilder.repository.PayloadRepository payloads;
    private final dev.specbuilder.repository.FieldDefinitionRepository fieldDefinitions;
    final Access access;
    final AuditService audit;

    public RegistryService(CanonicalDomains domains, CanonicalFields fields, CanonicalObjects objects, CanonicalVersions versions,
                           CanonicalObjectFields members, CanonicalObjectRelationships relationships, FieldMappings fieldMappings,
                           ObjectMappings objectMappings, SpecObjectReferences references, DiscoveredFields discoveredFields,
                           DiscoveredObjects discoveredObjects, CodeRepositories repositories, SourceArtifacts artifacts,
                           dev.specbuilder.repository.ProjectRepository projects, dev.specbuilder.repository.PayloadRepository payloads,
                           dev.specbuilder.repository.FieldDefinitionRepository fieldDefinitions, Access access, AuditService audit) {
        this.domains = domains;
        this.fields = fields;
        this.objects = objects;
        this.versions = versions;
        this.members = members;
        this.relationships = relationships;
        this.fieldMappings = fieldMappings;
        this.objectMappings = objectMappings;
        this.references = references;
        this.discoveredFields = discoveredFields;
        this.discoveredObjects = discoveredObjects;
        this.repositories = repositories;
        this.artifacts = artifacts;
        this.projects = projects;
        this.payloads = payloads;
        this.fieldDefinitions = fieldDefinitions;
        this.access = access;
        this.audit = audit;
    }

    // ================================================================== domains

    @Transactional(readOnly = true)
    public List<DomainView> domains() {
        return domains.findAllByOrderByNameAsc().stream().map(this::view).toList();
    }

    private DomainView view(CanonicalDomain d) {
        return new DomainView(d.getId(), d.getName(), d.getDescription(), d.getOwner(), fields.countByDomainId(d.getId()),
                objects.countByDomainId(d.getId()), d.getCreatedBy(), d.getCreatedAt(), d.getUpdatedBy(), d.getUpdatedAt());
    }

    public DomainView createDomain(DomainRequest r) {
        CanonicalDomain d = new CanonicalDomain(checkDomain(r, null), access.username());
        d.setDescription(ValidationErrors.trimToNull(r.description()));
        d.setOwner(ValidationErrors.trimToNull(r.owner()));
        domains.save(d);
        audit.record("CANONICAL_DOMAIN_ADDED", d.getName(), d.getDescription());
        log.info("Canonical domain '{}' added", d.getName());
        return view(d);
    }

    public DomainView updateDomain(UUID id, DomainRequest r) {
        CanonicalDomain d = domain(id);
        d.setName(checkDomain(r, id));
        d.setDescription(ValidationErrors.trimToNull(r.description()));
        d.setOwner(ValidationErrors.trimToNull(r.owner()));
        d.touch(access.username());
        audit.record("CANONICAL_DOMAIN_CHANGED", d.getName(), d.getDescription());
        return view(d);
    }

    public void deleteDomain(UUID id) {
        CanonicalDomain d = domain(id);
        long used = fields.countByDomainId(id) + objects.countByDomainId(id);
        if (used > 0) throw ValidationErrors.single("domain", used + " canonical field(s) and object(s) belong to " + d.getName() + ": move them first");
        domains.delete(d);
        audit.record("CANONICAL_DOMAIN_REMOVED", d.getName(), null);
    }

    private String checkDomain(DomainRequest r, UUID self) {
        ValidationErrors e = new ValidationErrors();
        String name = r == null ? null : ValidationErrors.trimToNull(r.name());
        if (name == null) e.add("name", "is required");
        else {
            e.maxLength("name", name, 100);
            domains.findByNameKey(name.toLowerCase(Locale.ROOT)).filter(d -> !d.getId().equals(self))
                    .ifPresent(d -> e.add("name", "a domain is already called " + d.getName()));
        }
        if (r != null) {
            e.maxLength("description", r.description(), 2000);
            e.maxLength("owner", r.owner(), 200);
        }
        e.throwIfAny();
        return name;
    }

    public CanonicalDomain domain(UUID id) {
        return domains.findById(id).orElseThrow(() -> new NotFoundException("canonical domain", id));
    }

    // ================================================================== fields

    @Transactional(readOnly = true)
    public List<Summary> fieldList(String q, UUID domainId, String status) {
        Map<UUID, String> domainNames = domainNames();
        Map<UUID, Long> mappingCounts = fieldMappings.findAll().stream().filter(m -> m.getStatus() != Mapping.Status.REJECTED)
                .collect(Collectors.groupingBy(Mapping::getCanonicalId, Collectors.counting()));
        Map<UUID, Long> uses = new HashMap<>();
        for (CanonicalObjectField m : members.findAll()) uses.merge(m.getCanonicalFieldId(), 1L, Long::sum);
        return fields.findAllByOrderByNameAsc().stream().filter(f -> matches(f, q, domainId, status))
                .map(f -> fieldSummary(f, domainNames, mappingCounts.getOrDefault(f.getId(), 0L), uses.getOrDefault(f.getId(), 0L))).toList();
    }

    private Summary fieldSummary(CanonicalField f, Map<UUID, String> domainNames, long mappings, long uses) {
        CanonicalVersion shown = shownVersion(f);
        FieldDef d = shown == null ? null : Definitions.field(shown);
        CanonicalVersion open = f.getOpenVersion() == null ? null : version(f.getId(), f.getOpenVersion());
        return new Summary(f.getId(), "FIELD", f.getName(), f.getDomainId(), domainNames.get(f.getDomainId()), f.getStatus().name(),
                f.getCurrentVersion(), f.getOpenVersion(), open == null ? null : open.getStatus().name(), d == null ? null : typeText(d),
                d == null ? null : d.description(), 0, mappings, uses, f.getUpdatedBy(), f.getUpdatedAt());
    }

    static String typeText(FieldDef d) {
        String t = d.type().name().toLowerCase(Locale.ROOT);
        if (d.itemType() != null) t += " of " + d.itemType().name().toLowerCase(Locale.ROOT);
        if (d.format() != null) t += " (" + d.format() + ")";
        return t;
    }

    @Transactional(readOnly = true)
    public Detail field(UUID id) {
        CanonicalField f = canonicalField(id);
        List<FieldMapping> ms = fieldMappings.findByCanonicalId(id);
        List<ObjectUse> usedIn = new ArrayList<>();
        for (CanonicalObjectField m : members.findByCanonicalFieldId(id)) {
            versions.findById(m.getObjectVersionId()).ifPresent(v -> usedIn.add(new ObjectUse(v.getSubjectId(), v.getName(), v.getVersion(),
                    v.getStatus().name())));
        }
        usedIn.sort(Comparator.comparing(ObjectUse::objectName).thenComparing(ObjectUse::version));
        Summary s = fieldSummary(f, domainNames(), ms.stream().filter(m -> m.getStatus() != Mapping.Status.REJECTED).count(), usedIn.size());
        boolean hidden = !access.can(Feature.INTEL_VIEW);
        return new Detail(s, f.getCurrentVersion() == null ? null : versionView(version(id, f.getCurrentVersion())),
                f.getOpenVersion() == null ? null : versionView(version(id, f.getOpenVersion())), versionSummaries(id),
                hidden ? List.of() : mappingViews("FIELD", ms), hidden, usedIn, fieldProjectUses(id));
    }

    /** The projects whose field inventory holds a copy of the field, with the version copied. */
    private List<ProjectUse> fieldProjectUses(UUID id) {
        List<ProjectUse> out = new ArrayList<>();
        for (dev.specbuilder.domain.FieldDefinition d : fieldDefinitions.findByCanonicalFieldId(id)) {
            dev.specbuilder.domain.Project p = d.getProject();
            out.add(new ProjectUse(p.getId(), p.getName() + (p.isDraft() ? " (working copy)" : ""), d.getField().getName(),
                    d.getCanonicalVersion() == null ? 0 : d.getCanonicalVersion()));
        }
        out.sort(Comparator.comparing(ProjectUse::projectName, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    public Detail createField(FieldRequest r) {
        ValidationErrors e = new ValidationErrors();
        String name = r == null ? null : ValidationErrors.trimToNull(r.name());
        Definitions.checkName(e, "name", name);
        UUID domainId = r == null ? null : r.domainId();
        if (domainId != null && !domains.existsById(domainId)) e.add("domainId", "no such domain");
        FieldDef def = Definitions.check(r == null ? null : r.definition(), e, "definition");
        if (name != null && e.isEmpty()) fieldNameFree(e, domainId, name, null);
        e.throwIfAny();
        CanonicalField f = fields.save(new CanonicalField(name, domainId, access.username()));
        CanonicalVersion v = new CanonicalVersion(SubjectType.FIELD, f.getId(), 1, name, access.username());
        setField(v, def, r.changeNote());
        versions.save(v);
        f.setOpenVersion(1);
        audit.record("CANONICAL_FIELD_CREATED", name, "draft version 1");
        log.info("Canonical field '{}' created as a draft", name);
        return field(f.getId());
    }

    /** Changes the open draft (or a rejected version). The name and domain can change until a version is approved. */
    public Detail updateField(UUID id, FieldRequest r) {
        CanonicalField f = canonicalField(id);
        CanonicalVersion v = editable(f);
        ValidationErrors e = new ValidationErrors();
        String name = ValidationErrors.trimToNull(r.name());
        Definitions.checkName(e, "name", name);
        if (r.domainId() != null && !domains.existsById(r.domainId())) e.add("domainId", "no such domain");
        boolean renaming = name != null && (!name.equals(f.getName()) || !Objects.equals(r.domainId(), f.getDomainId()));
        if (renaming && f.getCurrentVersion() != null) e.add("name", "can't change once a version is approved: create another canonical field");
        FieldDef def = Definitions.check(r.definition(), e, "definition");
        if (renaming && e.isEmpty()) fieldNameFree(e, r.domainId(), name, id);
        e.throwIfAny();
        if (renaming) {
            f.setDomainId(r.domainId());
            f.setName(name);
            v.setName(name);
        }
        setField(v, def, r.changeNote());
        f.touch(access.username());
        return field(id);
    }

    private void fieldNameFree(ValidationErrors e, UUID domainId, String name, UUID self) {
        fields.findByScopeKey(CanonicalField.scopeKey(domainId, name)).filter(x -> !x.getId().equals(self))
                .ifPresent(x -> e.add("name", "a canonical field is already called " + x.getName() + (domainId == null ? "" : " in this domain")));
    }

    private void setField(CanonicalVersion v, FieldDef def, String note) {
        v.setDefinition(Definitions.write(def));
        v.setContentHash(Definitions.sha(v.getName() + "|" + v.getDefinition()));
        v.setChangeNote(note(note));
        if (v.getStatus() == Status.REJECTED) v.setStatus(Status.DRAFT);
        v.touch();
    }

    public CanonicalField canonicalField(UUID id) {
        return fields.findById(id).orElseThrow(() -> new NotFoundException("canonical field", id));
    }

    // ================================================================== objects

    @Transactional(readOnly = true)
    public List<Summary> objectList(String q, UUID domainId, String status) {
        Map<UUID, String> domainNames = domainNames();
        Map<UUID, Long> mappingCounts = objectMappings.findAll().stream().filter(m -> m.getStatus() != Mapping.Status.REJECTED)
                .collect(Collectors.groupingBy(Mapping::getCanonicalId, Collectors.counting()));
        Map<UUID, Long> uses = references.findAll().stream().collect(Collectors.groupingBy(SpecObjectReference::getCanonicalObjectId, Collectors.counting()));
        return objects.findAllByOrderByNameAsc().stream().filter(o -> matches(o, q, domainId, status))
                .map(o -> objectSummary(o, domainNames, mappingCounts.getOrDefault(o.getId(), 0L), uses.getOrDefault(o.getId(), 0L))).toList();
    }

    private Summary objectSummary(CanonicalObject o, Map<UUID, String> domainNames, long mappings, long uses) {
        CanonicalVersion shown = shownVersion(o);
        CanonicalVersion open = o.getOpenVersion() == null ? null : version(o.getId(), o.getOpenVersion());
        int n = shown == null ? 0 : members.findByObjectVersionIdOrderByPosition(shown.getId()).size()
                + relationships.findByObjectVersionIdOrderByPosition(shown.getId()).size();
        return new Summary(o.getId(), "OBJECT", o.getName(), o.getDomainId(), domainNames.get(o.getDomainId()), o.getStatus().name(),
                o.getCurrentVersion(), o.getOpenVersion(), open == null ? null : open.getStatus().name(), "object",
                shown == null ? null : Definitions.object(shown).description(), n, mappings, uses, o.getUpdatedBy(), o.getUpdatedAt());
    }

    @Transactional(readOnly = true)
    public Detail object(UUID id) {
        CanonicalObject o = canonicalObject(id);
        List<ObjectMapping> ms = objectMappings.findByCanonicalId(id);
        List<ObjectUse> usedIn = new ArrayList<>();
        for (CanonicalObjectRelationship r : relationships.findByTargetObjectId(id)) {
            versions.findById(r.getObjectVersionId()).filter(v -> !v.getSubjectId().equals(id))
                    .ifPresent(v -> usedIn.add(new ObjectUse(v.getSubjectId(), v.getName(), v.getVersion(), v.getStatus().name())));
        }
        usedIn.sort(Comparator.comparing(ObjectUse::objectName).thenComparing(ObjectUse::version));
        List<ProjectUse> projectUses = new ArrayList<>();
        for (SpecObjectReference ref : references.findByCanonicalObjectId(id)) {
            String project = projects.findById(ref.getProjectId()).map(p -> p.getName() + (p.isDraft() ? " (working copy)" : "")).orElse("?");
            String payload = payloads.findById(ref.getPayloadId()).map(p -> p.getName()).orElse("?");
            projectUses.add(new ProjectUse(ref.getProjectId(), project, payload, ref.getCanonicalVersion()));
        }
        Summary s = objectSummary(o, domainNames(), ms.stream().filter(m -> m.getStatus() != Mapping.Status.REJECTED).count(), projectUses.size());
        boolean hidden = !access.can(Feature.INTEL_VIEW);
        return new Detail(s, o.getCurrentVersion() == null ? null : versionView(version(id, o.getCurrentVersion())),
                o.getOpenVersion() == null ? null : versionView(version(id, o.getOpenVersion())), versionSummaries(id),
                hidden ? List.of() : mappingViews("OBJECT", ms), hidden, usedIn, projectUses);
    }

    public Detail createObject(ObjectRequest r) {
        ValidationErrors e = new ValidationErrors();
        String name = r == null ? null : ValidationErrors.trimToNull(r.name());
        Definitions.checkName(e, "name", name);
        UUID domainId = r == null ? null : r.domainId();
        if (domainId != null && !domains.existsById(domainId)) e.add("domainId", "no such domain");
        if (name != null && e.isEmpty()) objectNameFree(e, domainId, name, null);
        checkContent(r, e, null);
        e.throwIfAny();
        CanonicalObject o = objects.save(new CanonicalObject(name, domainId, access.username()));
        CanonicalVersion v = new CanonicalVersion(SubjectType.OBJECT, o.getId(), 1, name, access.username());
        v.setDefinition("{}");
        v.setContentHash("pending"); // set by setObject
        versions.save(v);
        setObject(v, r, o.getId());
        o.setOpenVersion(1);
        audit.record("CANONICAL_OBJECT_CREATED", name, "draft version 1");
        log.info("Canonical object '{}' created as a draft", name);
        return object(o.getId());
    }

    public Detail updateObject(UUID id, ObjectRequest r) {
        CanonicalObject o = canonicalObject(id);
        CanonicalVersion v = editable(o);
        ValidationErrors e = new ValidationErrors();
        String name = ValidationErrors.trimToNull(r.name());
        Definitions.checkName(e, "name", name);
        if (r.domainId() != null && !domains.existsById(r.domainId())) e.add("domainId", "no such domain");
        boolean renaming = name != null && (!name.equals(o.getName()) || !Objects.equals(r.domainId(), o.getDomainId()));
        if (renaming && o.getCurrentVersion() != null) e.add("name", "can't change once a version is approved: create another canonical object");
        if (renaming && e.isEmpty()) objectNameFree(e, r.domainId(), name, id);
        checkContent(r, e, id);
        e.throwIfAny();
        if (renaming) {
            o.setDomainId(r.domainId());
            o.setName(name);
            v.setName(name);
        }
        setObject(v, r, id);
        o.touch(access.username());
        return object(id);
    }

    private void objectNameFree(ValidationErrors e, UUID domainId, String name, UUID self) {
        objects.findByScopeKey(CanonicalObject.scopeKey(domainId, name)).filter(x -> !x.getId().equals(self))
                .ifPresent(x -> e.add("name", "a canonical object is already called " + x.getName() + (domainId == null ? "" : " in this domain")));
    }

    private void checkContent(ObjectRequest r, ValidationErrors e, UUID self) {
        if (r == null) return;
        e.maxLength("description", r.description(), 2000);
        e.maxLength("example", r.example(), 20000);
        List<MemberRequest> ms = r.members() == null ? List.of() : r.members();
        List<RelationshipRequest> rs = r.relationships() == null ? List.of() : r.relationships();
        if (ms.isEmpty() && rs.isEmpty()) e.add("members", "add at least one field or relationship");
        Set<String> names = new HashSet<>();
        for (int i = 0; i < ms.size(); i++) {
            MemberRequest m = ms.get(i);
            String at = "members[" + i + "]";
            if (m.canonicalFieldId() == null || !fields.existsById(m.canonicalFieldId())) e.add(at + ".canonicalFieldId", "no such canonical field");
            String p = propertyName(m.propertyName(), m.canonicalFieldId());
            Definitions.checkName(e, at + ".propertyName", p);
            if (p != null && !names.add(p.toLowerCase(Locale.ROOT))) e.add(at + ".propertyName", p + " is there twice");
            e.maxLength(at + ".description", m.description(), 2000);
        }
        int inherits = 0;
        for (int i = 0; i < rs.size(); i++) {
            RelationshipRequest x = rs.get(i);
            String at = "relationships[" + i + "]";
            if (x.targetObjectId() == null || !objects.existsById(x.targetObjectId())) e.add(at + ".targetObjectId", "no such canonical object");
            if (x.type() == null) e.add(at + ".type", "is required");
            else if (x.type() == CanonicalObjectRelationship.Type.INHERITS) {
                inherits++;
                if (x.targetObjectId() != null && x.targetObjectId().equals(self)) e.add(at + ".targetObjectId", "an object can't extend itself");
            } else {
                Definitions.checkName(e, at + ".propertyName", x.propertyName());
                if (x.propertyName() != null && !names.add(x.propertyName().toLowerCase(Locale.ROOT))) e.add(at + ".propertyName", x.propertyName() + " is there twice");
                if (x.cardinality() == null || !Definitions.CARDINALITIES.contains(x.cardinality())) e.add(at + ".cardinality", "choose 1, 0..1, 0..* or 1..*");
            }
            e.maxLength(at + ".description", x.description(), 2000);
        }
        if (inherits > 1) e.add("relationships", "an object can extend only one other");
    }

    private String propertyName(String given, UUID fieldId) {
        String p = ValidationErrors.trimToNull(given);
        if (p != null || fieldId == null) return p;
        return fields.findById(fieldId).map(CanonicalField::getName).orElse(null);
    }

    private void setObject(CanonicalVersion v, ObjectRequest r, UUID objectId) {
        ObjectDef def = new ObjectDef(ValidationErrors.trimToNull(r.description()), ValidationErrors.trimToNull(r.example()));
        v.setDefinition(Definitions.write(def));
        members.deleteByObjectVersionId(v.getId());
        relationships.deleteByObjectVersionId(v.getId());
        members.flush();
        StringBuilder content = new StringBuilder(v.getName()).append('|').append(v.getDefinition());
        int pos = 0;
        for (MemberRequest m : r.members() == null ? List.<MemberRequest>of() : r.members()) {
            String p = propertyName(m.propertyName(), m.canonicalFieldId());
            members.save(new CanonicalObjectField(v.getId(), m.canonicalFieldId(), p, Boolean.TRUE.equals(m.required()), pos++,
                    ValidationErrors.trimToNull(m.description()), null));
            content.append("|f:").append(m.canonicalFieldId()).append(':').append(p).append(':').append(Boolean.TRUE.equals(m.required()))
                    .append(':').append(m.description());
        }
        for (RelationshipRequest x : r.relationships() == null ? List.<RelationshipRequest>of() : r.relationships()) {
            boolean inherits = x.type() == CanonicalObjectRelationship.Type.INHERITS;
            relationships.save(new CanonicalObjectRelationship(v.getId(), x.targetObjectId(), x.type(), inherits ? null : x.propertyName(),
                    inherits ? "1" : x.cardinality(), !inherits && Boolean.TRUE.equals(x.required()), pos++, ValidationErrors.trimToNull(x.description()),
                    null));
            content.append("|r:").append(x.targetObjectId()).append(':').append(x.type()).append(':').append(x.propertyName()).append(':')
                    .append(x.cardinality()).append(':').append(x.required());
        }
        v.setContentHash(Definitions.sha(content.toString()));
        v.setChangeNote(note(r.changeNote()));
        if (v.getStatus() == Status.REJECTED) v.setStatus(Status.DRAFT);
        v.touch();
    }

    public CanonicalObject canonicalObject(UUID id) {
        return objects.findById(id).orElseThrow(() -> new NotFoundException("canonical object", id));
    }

    // ================================================================== the version lifecycle

    /** Starts the next version from the approved one, to change it. */
    public VersionView newVersion(String kind, UUID subjectId) {
        Canonical c = subject(kind, subjectId);
        if (c.getOpenVersion() != null) throw ValidationErrors.single("version", "version " + c.getOpenVersion() + " is already open: change that one");
        CanonicalVersion from = version(subjectId, c.getCurrentVersion());
        CanonicalVersion v = new CanonicalVersion(from.getSubjectType(), subjectId, from.getVersion() + 1, from.getName(), access.username());
        v.setDefinition(from.getDefinition());
        v.setContentHash(from.getContentHash());
        versions.save(v);
        for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(from.getId())) {
            members.save(new CanonicalObjectField(v.getId(), m.getCanonicalFieldId(), m.getPropertyName(), m.isRequired(), m.getPosition(),
                    m.getDescription(), null));
        }
        for (CanonicalObjectRelationship r : relationships.findByObjectVersionIdOrderByPosition(from.getId())) {
            relationships.save(new CanonicalObjectRelationship(v.getId(), r.getTargetObjectId(), r.getType(), r.getPropertyName(), r.getCardinality(),
                    r.isRequired(), r.getPosition(), r.getDescription(), null));
        }
        c.setOpenVersion(v.getVersion());
        c.touch(access.username());
        audit.record("CANONICAL_VERSION_STARTED", label(v), null);
        return versionView(v);
    }

    /** Drops the open draft; a canonical field or object never approved goes with it (refused while something uses it). */
    public void discard(String kind, UUID subjectId) {
        Canonical c = subject(kind, subjectId);
        CanonicalVersion v = editable(c);
        if (c.getCurrentVersion() == null) {
            if (c instanceof CanonicalField) {
                List<CanonicalObjectField> uses = members.findByCanonicalFieldId(subjectId);
                if (!uses.isEmpty()) throw ValidationErrors.single("field", "used by " + uses.size() + " canonical object version(s): remove it there first");
            } else if (relationships.findByTargetObjectId(subjectId).stream().anyMatch(r -> !versionOf(r.getObjectVersionId()).getSubjectId().equals(subjectId))) {
                throw ValidationErrors.single("object", "other canonical objects relate to it: remove those relationships first");
            }
            versions.delete(v);
            versions.flush();
            if (c instanceof CanonicalField f) fields.delete(f); else objects.delete((CanonicalObject) c);
        } else {
            versions.delete(v);
            c.setOpenVersion(null);
            c.touch(access.username());
        }
        audit.record("CANONICAL_VERSION_DISCARDED", label(v), null);
    }

    /** Sends a draft for approval. An object's member fields still in draft go with it. */
    public VersionView submit(UUID versionId, DecisionRequest r) {
        CanonicalVersion v = versionOf(versionId);
        if (!v.getStatus().editable()) throw ValidationErrors.single("status", "only a draft or a rejected version can be submitted");
        List<String> withIt = new ArrayList<>();
        if (v.getSubjectType() == SubjectType.OBJECT) {
            for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) {
                CanonicalField f = canonicalField(m.getCanonicalFieldId());
                if (f.getOpenVersion() == null) continue;
                CanonicalVersion fv = version(f.getId(), f.getOpenVersion());
                if (fv.getStatus().editable() && f.getCurrentVersion() == null) {
                    markSubmitted(fv, null);
                    withIt.add(f.getName());
                }
            }
        }
        markSubmitted(v, r == null ? null : r.comment());
        audit.record("CANONICAL_VERSION_SUBMITTED", label(v), withIt.isEmpty() ? null : "with fields " + String.join(", ", withIt));
        log.info("{} submitted for approval{}", label(v), withIt.isEmpty() ? "" : " with fields " + withIt);
        return versionView(v);
    }

    private void markSubmitted(CanonicalVersion v, String note) {
        v.setStatus(Status.SUBMITTED);
        v.submitted(access.username());
        v.decided(null, null);
        if (note != null && !note.isBlank()) v.setChangeNote(note(note));
        v.touch();
    }

    public VersionView withdraw(UUID versionId) {
        CanonicalVersion v = versionOf(versionId);
        if (v.getStatus() != Status.SUBMITTED) throw ValidationErrors.single("status", "only a submitted version can be withdrawn");
        v.setStatus(Status.DRAFT);
        v.submitted(null);
        v.touch();
        audit.record("CANONICAL_VERSION_WITHDRAWN", label(v), null);
        return versionView(v);
    }

    /**
     * Approves a submitted version: it becomes the canonical definition, the one before it is superseded, an object's
     * fields and relationships are pinned to the versions approved now, and the mappings proposed for it count.
     */
    public VersionView approve(UUID versionId, DecisionRequest r) {
        CanonicalVersion v = versionOf(versionId);
        String blocked = approveBlockedBy(v);
        if (blocked != null) throw ValidationErrors.single("approval", blocked);
        Canonical c = subject(v.getSubjectType().name(), v.getSubjectId());
        if (v.getSubjectType() == SubjectType.OBJECT) {
            for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) {
                m.setFieldVersion(canonicalField(m.getCanonicalFieldId()).getCurrentVersion());
            }
            for (CanonicalObjectRelationship x : relationships.findByObjectVersionIdOrderByPosition(v.getId())) {
                x.setTargetVersion(x.getTargetObjectId().equals(v.getSubjectId()) ? v.getVersion() : canonicalObject(x.getTargetObjectId()).getCurrentVersion());
            }
        }
        if (c.getCurrentVersion() != null) version(c.getId(), c.getCurrentVersion()).setStatus(Status.SUPERSEDED);
        v.setStatus(Status.APPROVED);
        v.decided(access.username(), comment(r));
        v.touch();
        c.setCurrentVersion(v.getVersion());
        c.setOpenVersion(null);
        c.setStatus(Canonical.Status.ACTIVE);
        c.touch(access.username());
        int mapped = 0;
        for (Mapping m : v.getSubjectType() == SubjectType.FIELD ? fieldMappings.findByCanonicalId(c.getId()) : objectMappings.findByCanonicalId(c.getId())) {
            if (m.getStatus() != Mapping.Status.PROPOSED) continue;
            m.setStatus(Mapping.Status.APPROVED);
            m.decided(access.username(), "approved with " + label(v));
            mapped++;
        }
        audit.record("CANONICAL_VERSION_APPROVED", label(v), (comment(r) == null ? "" : comment(r) + "; ") + mapped + " mapping(s) approved with it");
        log.info("{} approved by {} ({} mappings with it)", label(v), access.username(), mapped);
        return versionView(v);
    }

    public VersionView reject(UUID versionId, DecisionRequest r) {
        CanonicalVersion v = versionOf(versionId);
        if (v.getStatus() != Status.SUBMITTED) throw ValidationErrors.single("status", "only a submitted version can be rejected");
        String why = comment(r);
        if (why == null) throw ValidationErrors.single("comment", "say why, so the maker knows what to change");
        checkNotOwn(v.getSubmittedBy(), "reject");
        v.setStatus(Status.REJECTED);
        v.decided(access.username(), why);
        v.touch();
        audit.record("CANONICAL_VERSION_REJECTED", label(v), why);
        log.info("{} rejected by {}", label(v), access.username());
        return versionView(v);
    }

    /** Why a version can't be approved now, or null. */
    String approveBlockedBy(CanonicalVersion v) {
        if (v.getStatus() != Status.SUBMITTED) return "only a submitted version can be approved";
        if (ownDecision(v.getSubmittedBy())) return "you submitted it: someone else must approve it";
        if (v.getSubjectType() != SubjectType.OBJECT) return null;
        List<String> waiting = new ArrayList<>();
        for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) {
            CanonicalField f = canonicalField(m.getCanonicalFieldId());
            if (f.getCurrentVersion() == null) waiting.add("field " + f.getName());
        }
        for (CanonicalObjectRelationship x : relationships.findByObjectVersionIdOrderByPosition(v.getId())) {
            if (x.getTargetObjectId().equals(v.getSubjectId())) continue;
            CanonicalObject o = canonicalObject(x.getTargetObjectId());
            if (o.getCurrentVersion() == null) waiting.add("object " + o.getName());
        }
        return waiting.isEmpty() ? null : "approve " + String.join(", ", waiting) + " first: an approved object only refers to approved definitions";
    }

    private boolean ownDecision(String maker) {
        return access.properties().approvalOn() && maker != null && maker.equalsIgnoreCase(access.username());
    }

    private void checkNotOwn(String maker, String what) {
        if (ownDecision(maker)) throw ValidationErrors.single("approval", "you proposed it: someone else must " + what + " it");
    }

    @Transactional(readOnly = true)
    public VersionView versionDetail(UUID id) {
        return versionView(versionOf(id));
    }

    /** What changed in a version against the one before it (or {@code against}). */
    @Transactional(readOnly = true)
    public VersionDiff diff(UUID id, Integer against) {
        CanonicalVersion v = versionOf(id);
        Integer from = against != null ? against : v.getVersion() > 1 ? v.getVersion() - 1 : null;
        CanonicalVersion base = from == null ? null : versions.findBySubjectIdAndVersion(v.getSubjectId(), from)
                .orElseThrow(() -> new NotFoundException("Version " + from + " not found"));
        List<String> changes = new ArrayList<>();
        if (base == null) changes.add("first version");
        else {
            if (!base.getName().equals(v.getName())) changes.add("name: " + base.getName() + " → " + v.getName());
            if (v.getSubjectType() == SubjectType.FIELD) changes.addAll(Definitions.diff(Definitions.field(base).facts(), Definitions.field(v).facts()));
            else {
                ObjectDef a = Definitions.object(base), b = Definitions.object(v);
                changes.addAll(Definitions.diff(mapOf("description", a.description(), "example", a.example()), mapOf("description", b.description(), "example", b.example())));
                changes.addAll(Definitions.diff(memberFacts(base), memberFacts(v)));
            }
            if (changes.isEmpty()) changes.add("no changes");
        }
        return new VersionDiff(v.getSubjectType().name(), v.getName(), from, v.getVersion(), changes);
    }

    private Map<String, Object> memberFacts(CanonicalVersion v) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (CanonicalObjectField f : members.findByObjectVersionIdOrderByPosition(v.getId())) {
            m.put("field " + f.getPropertyName(), canonicalField(f.getCanonicalFieldId()).getName() + (f.isRequired() ? ", required" : ", optional")
                    + (f.getDescription() == null ? "" : ", “" + f.getDescription() + "”"));
        }
        for (CanonicalObjectRelationship r : relationships.findByObjectVersionIdOrderByPosition(v.getId())) {
            m.put(r.getType() == CanonicalObjectRelationship.Type.INHERITS ? "extends" : "relationship " + r.getPropertyName(),
                    r.getType().name().toLowerCase(Locale.ROOT) + " " + canonicalObject(r.getTargetObjectId()).getName() + " " + r.getCardinality()
                            + (r.isRequired() ? ", required" : ""));
        }
        return m;
    }

    private static Map<String, Object> mapOf(String k1, Object v1, String k2, Object v2) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(k1, v1);
        m.put(k2, v2);
        return m;
    }

    /** Every version, newest change first, optionally of one status: the history across the registry. */
    @Transactional(readOnly = true)
    public List<VersionSummary> versionList(String status, String kind) {
        Map<UUID, String> domainNames = domainNames();
        return versions.findAllByOrderByUpdatedAtDesc().stream()
                .filter(v -> status == null || status.isBlank() || v.getStatus().name().equals(status))
                .filter(v -> kind == null || kind.isBlank() || v.getSubjectType().name().equals(kind))
                .map(v -> summary(v, domainNames)).toList();
    }

    /** What waits for approval: submitted versions (oldest first) and proposed mappings whose canonical side is approved. */
    @Transactional(readOnly = true)
    public Queue queue() {
        Map<UUID, String> domainNames = domainNames();
        List<VersionSummary> vs = versions.findByStatusOrderBySubmittedAtAsc(Status.SUBMITTED).stream().map(v -> summary(v, domainNames)).toList();
        List<MappingView> ms = new ArrayList<>();
        if (access.can(Feature.INTEL_VIEW)) {
            List<FieldMapping> fm = fieldMappings.findByStatus(Mapping.Status.PROPOSED).stream()
                    .filter(m -> canonicalField(m.getCanonicalId()).getOpenVersion() == null).toList();
            List<ObjectMapping> om = objectMappings.findByStatus(Mapping.Status.PROPOSED).stream()
                    .filter(m -> canonicalObject(m.getCanonicalId()).getOpenVersion() == null).toList();
            ms.addAll(mappingViews("FIELD", fm));
            ms.addAll(mappingViews("OBJECT", om));
        }
        return new Queue(vs, ms);
    }

    // ================================================================== mappings

    /** Proposes mappings from discovered fields or objects to a canonical one; a rejected one is proposed again. */
    public List<MappingView> propose(MappingRequest r) {
        access.require(Feature.INTEL_VIEW);
        boolean field = "FIELD".equals(r.kind());
        if (!field && !"OBJECT".equals(r.kind())) throw ValidationErrors.single("kind", "FIELD or OBJECT");
        if (field) canonicalField(r.canonicalId()); else canonicalObject(r.canonicalId());
        List<UUID> ids = r.discoveredIds() == null ? List.of() : r.discoveredIds().stream().distinct().toList();
        if (ids.isEmpty()) throw ValidationErrors.single("discoveredIds", "choose what to map");
        Mapping.Type type = r.mappingType() == null ? Mapping.Type.EQUIVALENT : r.mappingType();
        String transformation = ValidationErrors.trimToNull(r.transformation());
        if (type == Mapping.Type.TRANSFORMED && transformation == null) throw ValidationErrors.single("transformation", "describe the conversion");
        List<Mapping> out = new ArrayList<>();
        for (UUID id : ids) {
            if (field ? !discoveredFields.existsById(id) : !discoveredObjects.existsById(id)) throw ValidationErrors.single("discoveredIds", "no such discovered " + r.kind().toLowerCase(Locale.ROOT));
            out.add(field ? proposeField(id, r.canonicalId(), type, transformation) : proposeObject(id, r.canonicalId(), type, transformation));
        }
        audit.record("CANONICAL_MAPPING_PROPOSED", (field ? canonicalField(r.canonicalId()).getName() : canonicalObject(r.canonicalId()).getName()),
                out.size() + " discovered " + r.kind().toLowerCase(Locale.ROOT) + "(s)");
        return mappingViews(r.kind(), out);
    }

    public FieldMapping proposeField(UUID discoveredId, UUID canonicalId, Mapping.Type type, String transformation) {
        FieldMapping m = fieldMappings.findByDiscoveredIdAndCanonicalId(discoveredId, canonicalId)
                .orElseGet(() -> fieldMappings.save(new FieldMapping(discoveredId, canonicalId, type, transformation, access.username())));
        if (m.getStatus() == Mapping.Status.REJECTED) m.setStatus(Mapping.Status.PROPOSED);
        return m;
    }

    public ObjectMapping proposeObject(UUID discoveredId, UUID canonicalId, Mapping.Type type, String transformation) {
        ObjectMapping m = objectMappings.findByDiscoveredIdAndCanonicalId(discoveredId, canonicalId)
                .orElseGet(() -> objectMappings.save(new ObjectMapping(discoveredId, canonicalId, type, transformation, access.username())));
        if (m.getStatus() == Mapping.Status.REJECTED) m.setStatus(Mapping.Status.PROPOSED);
        return m;
    }

    public MappingView decideMapping(String kind, UUID id, boolean approve, DecisionRequest r) {
        access.require(Feature.INTEL_VIEW);
        Mapping m = mapping(kind, id);
        if (m.getStatus() != Mapping.Status.PROPOSED) throw ValidationErrors.single("status", "only a proposed mapping can be decided");
        Canonical c = subject(kind, m.getCanonicalId());
        if (approve && c.getCurrentVersion() == null) {
            throw ValidationErrors.single("approval", c.getName() + " has no approved version yet: it is approved with it");
        }
        checkNotOwn(m.getCreatedBy(), approve ? "approve" : "reject");
        if (!approve && comment(r) == null) throw ValidationErrors.single("comment", "say why");
        m.setStatus(approve ? Mapping.Status.APPROVED : Mapping.Status.REJECTED);
        m.decided(access.username(), comment(r));
        audit.record(approve ? "CANONICAL_MAPPING_APPROVED" : "CANONICAL_MAPPING_REJECTED", c.getName(), comment(r));
        return mappingViews(kind, List.of(m)).getFirst();
    }

    /** Removes a mapping; an approved one only by someone who may approve. */
    public void removeMapping(String kind, UUID id) {
        access.require(Feature.INTEL_VIEW);
        Mapping m = mapping(kind, id);
        if (m.getStatus() == Mapping.Status.APPROVED) access.require(Feature.CANONICAL_APPROVE);
        Canonical c = subject(kind, m.getCanonicalId());
        if (m instanceof FieldMapping f) fieldMappings.delete(f); else objectMappings.delete((ObjectMapping) m);
        audit.record("CANONICAL_MAPPING_REMOVED", c.getName(), m.getStatus().name().toLowerCase(Locale.ROOT));
    }

    /** The canonical objects (or fields) a discovered object (or field) is mapped to. */
    @Transactional(readOnly = true)
    public List<MappingView> mappingsOfDiscovered(String kind, UUID discoveredId) {
        return "FIELD".equals(kind) ? mappingViews(kind, fieldMappings.findByDiscoveredId(discoveredId))
                : mappingViews(kind, objectMappings.findByDiscoveredId(discoveredId));
    }

    private Mapping mapping(String kind, UUID id) {
        return switch (kind) {
            case "FIELD" -> fieldMappings.findById(id).orElseThrow(() -> new NotFoundException("field mapping", id));
            case "OBJECT" -> objectMappings.findById(id).orElseThrow(() -> new NotFoundException("object mapping", id));
            default -> throw ValidationErrors.single("kind", "FIELD or OBJECT");
        };
    }

    List<MappingView> mappingViews(String kind, List<? extends Mapping> ms) {
        if (ms.isEmpty()) return List.of();
        Map<UUID, String> repoNames = new HashMap<>();
        repositories.findAll().forEach(x -> repoNames.put(x.getId(), x.getName()));
        Set<UUID> ids = ms.stream().map(Mapping::getDiscoveredId).collect(Collectors.toSet());
        Map<UUID, DiscoveredRef> refs = new HashMap<>();
        if ("FIELD".equals(kind)) {
            List<DiscoveredField> fs = discoveredFields.findAllById(ids);
            Map<UUID, DiscoveredObject> os = discoveredObjects.findAllById(fs.stream().map(DiscoveredField::getObjectId).collect(Collectors.toSet()))
                    .stream().collect(Collectors.toMap(DiscoveredObject::getId, Function.identity()));
            Map<UUID, String> paths = paths(os.values());
            for (DiscoveredField f : fs) {
                DiscoveredObject o = os.get(f.getObjectId());
                refs.put(f.getId(), new DiscoveredRef(f.getId(), f.getName(), o == null ? null : o.getName(), f.getObjectId(),
                        repoNames.get(f.getRepositoryId()), f.getRepositoryId(), o == null ? null : paths.get(o.getArtifactId()),
                        f.getNormalizedType().toLowerCase(Locale.ROOT), f.getRemovedInScanId() != null || o == null || o.getRemovedInScanId() != null));
            }
        } else {
            List<DiscoveredObject> os = discoveredObjects.findAllById(ids);
            Map<UUID, String> paths = paths(os);
            for (DiscoveredObject o : os) {
                refs.put(o.getId(), new DiscoveredRef(o.getId(), o.getName(), o.getName(), o.getId(), repoNames.get(o.getRepositoryId()),
                        o.getRepositoryId(), paths.get(o.getArtifactId()), o.getObjectType(), o.getRemovedInScanId() != null));
            }
        }
        List<MappingView> out = new ArrayList<>();
        for (Mapping m : ms) {
            Canonical c = subject(kind, m.getCanonicalId());
            out.add(new MappingView(m.getId(), kind, c.getId(), c.getName(), refs.get(m.getDiscoveredId()), m.getMappingType().name(),
                    m.getTransformation(), m.getStatus().name(), m.getCreatedBy(), m.getCreatedAt(), m.getDecidedBy(), m.getDecidedAt(),
                    m.getDecisionComment()));
        }
        out.sort(Comparator.comparing((MappingView v) -> v.discovered() == null ? "" : String.valueOf(v.discovered().repositoryName()))
                .thenComparing(v -> v.discovered() == null ? "" : String.valueOf(v.discovered().objectName())));
        return out;
    }

    private Map<UUID, String> paths(Collection<DiscoveredObject> os) {
        Map<UUID, String> paths = new HashMap<>();
        artifacts.findAllById(os.stream().map(DiscoveredObject::getArtifactId).collect(Collectors.toSet())).forEach(a -> paths.put(a.getId(), a.getPath()));
        return paths;
    }

    // ================================================================== helpers

    Canonical subject(String kind, UUID id) {
        return switch (kind) {
            case "FIELD" -> canonicalField(id);
            case "OBJECT" -> canonicalObject(id);
            default -> throw ValidationErrors.single("kind", "FIELD or OBJECT");
        };
    }

    CanonicalVersion version(UUID subjectId, int version) {
        return versions.findBySubjectIdAndVersion(subjectId, version).orElseThrow(() -> new NotFoundException("Canonical version " + version + " not found"));
    }

    CanonicalVersion versionOf(UUID id) {
        return versions.findById(id).orElseThrow(() -> new NotFoundException("canonical version", id));
    }

    private CanonicalVersion editable(Canonical c) {
        if (c.getOpenVersion() == null) {
            throw ValidationErrors.single("version", "version " + c.getCurrentVersion() + " is approved and can't change: start a new version");
        }
        CanonicalVersion v = version(c.getId(), c.getOpenVersion());
        if (!v.getStatus().editable()) throw ValidationErrors.single("version", "version " + v.getVersion() + " is waiting for approval: withdraw it to change it");
        return v;
    }

    /** The version lists show: the approved one, else the open draft. */
    private CanonicalVersion shownVersion(Canonical c) {
        Integer n = c.getCurrentVersion() != null ? c.getCurrentVersion() : c.getOpenVersion();
        return n == null ? null : versions.findBySubjectIdAndVersion(c.getId(), n).orElse(null);
    }

    private boolean matches(Canonical c, String q, UUID domainId, String status) {
        if (domainId != null && !domainId.equals(c.getDomainId())) return false;
        if (status != null && !status.isBlank()) {
            boolean ok = switch (status) {
                case "APPROVED" -> c.getCurrentVersion() != null;
                case "DRAFT" -> c.getCurrentVersion() == null;
                case "PENDING" -> c.getOpenVersion() != null;
                default -> true;
            };
            if (!ok) return false;
        }
        return q == null || q.isBlank() || c.getName().toLowerCase(Locale.ROOT).contains(q.trim().toLowerCase(Locale.ROOT));
    }

    private Map<UUID, String> domainNames() {
        Map<UUID, String> m = new HashMap<>();
        domains.findAll().forEach(d -> m.put(d.getId(), d.getName()));
        return m;
    }

    private List<VersionSummary> versionSummaries(UUID subjectId) {
        Map<UUID, String> domainNames = domainNames();
        return versions.findBySubjectIdOrderByVersionDesc(subjectId).stream().map(v -> summary(v, domainNames)).toList();
    }

    private VersionSummary summary(CanonicalVersion v, Map<UUID, String> domainNames) {
        Canonical c = subject(v.getSubjectType().name(), v.getSubjectId());
        long proposed = v.getStatus() == Status.SUBMITTED ? (v.getSubjectType() == SubjectType.FIELD ? fieldMappings.findByCanonicalId(c.getId())
                : objectMappings.findByCanonicalId(c.getId())).stream().filter(m -> m.getStatus() == Mapping.Status.PROPOSED).count() : 0;
        return new VersionSummary(v.getId(), v.getSubjectType().name(), v.getSubjectId(), v.getName(), domainNames.get(c.getDomainId()),
                v.getVersion(), v.getStatus().name(), v.getChangeNote(), v.getCreatedBy(), v.getCreatedAt(), v.getSubmittedBy(),
                v.getSubmittedAt(), v.getDecidedBy(), v.getDecidedAt(), proposed);
    }

    VersionView versionView(CanonicalVersion v) {
        List<MemberView> ms = new ArrayList<>();
        List<RelationshipView> rs = new ArrayList<>();
        Object def;
        if (v.getSubjectType() == SubjectType.FIELD) def = Definitions.field(v);
        else {
            def = Definitions.object(v);
            for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) {
                CanonicalField f = canonicalField(m.getCanonicalFieldId());
                Integer shown = m.getFieldVersion() != null ? m.getFieldVersion() : f.getCurrentVersion() != null ? f.getCurrentVersion() : f.getOpenVersion();
                FieldDef fd = shown == null ? null : Definitions.field(version(f.getId(), shown));
                ms.add(new MemberView(f.getId(), f.getName(), m.getPropertyName(), m.isRequired(), m.getDescription(), m.getFieldVersion(),
                        f.getCurrentVersion(), f.getStatus().name(), fd,
                        m.getFieldVersion() != null && f.getCurrentVersion() != null && f.getCurrentVersion() > m.getFieldVersion()));
            }
            for (CanonicalObjectRelationship x : relationships.findByObjectVersionIdOrderByPosition(v.getId())) {
                CanonicalObject o = canonicalObject(x.getTargetObjectId());
                rs.add(new RelationshipView(o.getId(), o.getName(), x.getTargetVersion(), o.getCurrentVersion(), x.getType().name(), x.getPropertyName(),
                        x.getCardinality(), x.isRequired(), x.getDescription(),
                        x.getTargetVersion() != null && o.getCurrentVersion() != null && o.getCurrentVersion() > x.getTargetVersion()));
            }
        }
        boolean canEdit = v.getStatus().editable() && access.can(Feature.CANONICAL_EDIT);
        String blocked = v.getStatus() == Status.SUBMITTED ? approveBlockedBy(v) : null;
        boolean canApprove = v.getStatus() == Status.SUBMITTED && access.can(Feature.CANONICAL_APPROVE);
        return new VersionView(v.getId(), v.getSubjectType().name(), v.getSubjectId(), v.getName(), v.getVersion(), v.getStatus().name(), def, ms, rs,
                v.getChangeNote(), v.getCreatedBy(), v.getCreatedAt(), v.getUpdatedAt(), v.getSubmittedBy(), v.getSubmittedAt(), v.getDecidedBy(),
                v.getDecidedAt(), v.getDecisionComment(), canEdit, canApprove, blocked);
    }

    static String label(CanonicalVersion v) {
        return (v.getSubjectType() == SubjectType.FIELD ? "Canonical field " : "Canonical object ") + v.getName() + " v" + v.getVersion();
    }

    private static String note(String s) {
        String n = ValidationErrors.trimToNull(s);
        if (n != null && n.length() > 2000) throw ValidationErrors.single("changeNote", "is longer than 2000 characters");
        return n;
    }

    private static String comment(DecisionRequest r) {
        String c = r == null ? null : ValidationErrors.trimToNull(r.comment());
        if (c != null && c.length() > 2000) throw ValidationErrors.single("comment", "is longer than 2000 characters");
        return c;
    }
}
