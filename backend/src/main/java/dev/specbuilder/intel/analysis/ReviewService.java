package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.inventory.*;
import dev.specbuilder.intel.repo.CodeRepositories;
import dev.specbuilder.intel.repo.SourceArtifacts;
import dev.specbuilder.security.Access;
import dev.specbuilder.security.AuditService;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Reviewing what the analysis proposes: field and object candidates (accept, reject, reopen), fields merged by hand,
 * duplicate groups, and the workbench's view of one object. Every decision is kept, with the evidence it was taken on,
 * and audited.
 */
@Service
@Transactional(readOnly = true)
public class ReviewService {

    // ------------------------------------------------------------------ views

    /** One side of a candidate: a discovered field, with where it is. */
    public record FieldSide(UUID fieldId, String name, String dataType, String normalizedType, UUID objectId, String objectName,
                            UUID repositoryId, String repositoryName, String path, boolean removed) {
    }

    public record FieldCandidateRow(UUID id, FieldSide source, FieldSide target, String proposedCanonicalName, double score,
                                    String confidence, List<String> conflicts, String status, String statusNote, String decidedBy,
                                    Instant decidedAt) {
    }

    public record DecisionView(UUID id, String subjectType, String decision, String comment, String decidedBy, Instant decidedAt,
                               boolean evidenceChangedSince) {
    }

    public record FieldCandidateDetail(FieldCandidateRow candidate, InventoryService.FieldView sourceField,
                                       InventoryService.FieldView targetField, List<Map<String, Object>> evidence, List<DecisionView> decisions) {
    }

    public record ObjectSide(UUID objectId, String name, String objectType, String technology, UUID repositoryId, String repositoryName,
                             String path, String domain, int fields, boolean removed) {
    }

    public record ObjectCandidateRow(UUID id, ObjectSide source, ObjectSide target, String classification, double score, boolean consolidate,
                                     String recommendation, int matched, int onlySource, int onlyTarget, int conflicts, String status,
                                     String statusNote, String decidedBy, Instant decidedAt) {
    }

    public record ObjectCandidateDetail(ObjectCandidateRow candidate, List<Map<String, Object>> matched, List<String> onlySource,
                                        List<String> onlyTarget, List<String> conflicts, List<Map<String, Object>> evidence,
                                        List<DecisionView> decisions) {
    }

    /** Fields that look like one thing across objects and repositories, with the name they could share. */
    public record DuplicateGroup(String key, String proposedCanonicalName, List<FieldSide> members, int repositories, String weakestConfidence,
                                 int open, int accepted) {
    }

    /** A duplicate group without its members: one line of the tree, opened to see its repositories and fields. */
    public record DuplicateSummary(String key, String proposedCanonicalName, int fields, int repositories, String weakestConfidence,
                                   int open, int accepted) {
    }

    /** A group's fields, by repository. */
    public record DuplicateBranch(UUID repositoryId, String repositoryName, List<FieldSide> members) {
    }

    public record DuplicateDetail(DuplicateSummary group, List<DuplicateBranch> repositories) {
    }

    public record ProposedField(String proposedCanonicalName, String normalizedType, List<FieldSide> sources, List<String> conflicts) {
    }

    /** What the workbench recommends for an object: a canonical object built from it and what it matches. Not created until approved. */
    public record Proposal(String name, List<ObjectSide> basedOn, List<ProposedField> fields, List<String> notes) {
    }

    public record Workbench(ObjectSide object, List<InventoryService.FieldView> fields, Map<UUID, String> proposedNames,
                            List<ObjectCandidateRow> comparisons, Proposal proposal) {
    }

    public record DecisionRequest(String decision, String comment) {
    }

    public record MergeRequest(List<UUID> fieldIds, String comment) {
    }

    public record PageView<T>(List<T> items, long total, int page, int size) {
    }

    private final FieldMappingCandidates fieldCandidates;
    private final ObjectMappingCandidates objectCandidates;
    private final ReviewDecisions decisions;
    private final DiscoveredFields fields;
    private final DiscoveredObjects objects;
    private final CodeRepositories repositories;
    private final SourceArtifacts artifacts;
    private final AnalysisRuns runs;
    private final Access access;
    private final AuditService audit;
    private final dev.specbuilder.intel.repo.RepositoryScans scans;

    public ReviewService(FieldMappingCandidates fieldCandidates, ObjectMappingCandidates objectCandidates, ReviewDecisions decisions,
                         DiscoveredFields fields, DiscoveredObjects objects, CodeRepositories repositories, SourceArtifacts artifacts,
                         AnalysisRuns runs, Access access, AuditService audit, dev.specbuilder.intel.repo.RepositoryScans scans) {
        this.scans = scans;
        this.fieldCandidates = fieldCandidates;
        this.objectCandidates = objectCandidates;
        this.decisions = decisions;
        this.fields = fields;
        this.objects = objects;
        this.repositories = repositories;
        this.artifacts = artifacts;
        this.runs = runs;
        this.access = access;
        this.audit = audit;
    }

    public List<AnalysisRun> runs() {
        return runs.findTop50ByOrderByRequestedAtDesc();
    }

    // ------------------------------------------------------------------ field candidates

    public PageView<FieldCandidateRow> fieldCandidates(String q, String confidence, String status, UUID repositoryId, boolean includeRemoved,
                                                       int page, int size) {
        Specification<FieldMappingCandidate> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.isNotNull(root.get("targetFieldId")));
            if (confidence != null && !confidence.isBlank()) p.add(cb.equal(root.get("confidence"), confidence));
            if (status != null && !status.isBlank()) p.add(cb.equal(root.get("status"), FieldMappingCandidate.Status.valueOf(status)));
            return cb.and(p.toArray(Predicate[]::new));
        };
        List<FieldMappingCandidate> all = fieldCandidates.findAll(spec, Sort.by(Sort.Direction.DESC, "score").and(Sort.by("id")));
        Lookup lookup = lookup(all.stream().flatMap(c -> java.util.stream.Stream.of(c.getSourceFieldId(), c.getTargetFieldId())).collect(Collectors.toSet()));
        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        List<FieldCandidateRow> rows = new ArrayList<>();
        for (FieldMappingCandidate c : all) {
            FieldCandidateRow row = row(c, lookup);
            if (row.source() == null || row.target() == null) continue;
            if (!includeRemoved && (row.source().removed() || row.target().removed())) continue;
            if (repositoryId != null && !repositoryId.equals(row.source().repositoryId()) && !repositoryId.equals(row.target().repositoryId())) continue;
            if (needle != null && !(matches(row.source(), needle) || matches(row.target(), needle)
                    || (row.proposedCanonicalName() != null && row.proposedCanonicalName().toLowerCase(Locale.ROOT).contains(needle)))) continue;
            rows.add(row);
        }
        return page(rows, page, size);
    }

    public FieldCandidateDetail fieldCandidate(UUID id) {
        FieldMappingCandidate c = fieldCandidates.findById(id).orElseThrow(() -> new NotFoundException("field candidate", id));
        Lookup lookup = lookup(Set.of(c.getSourceFieldId(), c.getTargetFieldId()));
        return new FieldCandidateDetail(row(c, lookup), view(lookup.fields.get(c.getSourceFieldId())), view(lookup.fields.get(c.getTargetFieldId())),
                list(c.getEvidence()), decisionViews(c.getId(), c.getEvidenceHash()));
    }

    @Transactional
    public FieldCandidateDetail decideField(UUID id, DecisionRequest request) {
        FieldMappingCandidate c = fieldCandidates.findById(id).orElseThrow(() -> new NotFoundException("field candidate", id));
        FieldMappingCandidate.Status to = target(request);
        c.setStatus(to);
        c.setStatusNote(null);
        c.setDecidedBy(access.username());
        c.setDecidedAt(Instant.now());
        c.touch();
        String comment = comment(request);
        decisions.save(new ReviewDecision("FIELD_CANDIDATE", c.getId(), request.decision().toUpperCase(Locale.ROOT), c.getEvidenceHash(), comment,
                AnalysisService.JSON.writeValueAsString(Map.of("score", c.getScore(), "confidence", c.getConfidence(),
                        "proposedCanonicalName", String.valueOf(c.getProposedCanonicalName()))), access.username()));
        Lookup lookup = lookup(Set.of(c.getSourceFieldId(), c.getTargetFieldId()));
        audit.record("FIELD_MAPPING_" + decisionWord(to), describe(lookup, c.getSourceFieldId()) + " = " + describe(lookup, c.getTargetFieldId()),
                comment);
        return fieldCandidate(id);
    }

    /** A reviewer states that these fields are the same thing: every pair becomes an accepted candidate, marked as manual. */
    @Transactional
    public List<FieldCandidateRow> merge(MergeRequest request) {
        List<UUID> ids = request == null || request.fieldIds() == null ? List.of() : request.fieldIds().stream().distinct().toList();
        if (ids.size() < 2) throw ValidationErrors.single("fieldIds", "choose at least two fields to merge");
        Lookup lookup = lookup(new HashSet<>(ids));
        for (UUID id : ids) if (!lookup.fields.containsKey(id)) throw ValidationErrors.single("fieldIds", "a field no longer exists");
        Map<String, FieldMappingCandidate> existing = new HashMap<>();
        for (FieldMappingCandidate c : fieldCandidates.findBySourceFieldIdInOrTargetFieldIdIn(ids, ids)) existing.put(c.getPairKey(), c);
        String name = AnalysisService.canonicalName(ids.stream().map(id -> new Profiles.FieldProfile(id, lookup.fields.get(id).getName(), null,
                lookup.fields.get(id).getNormalizedType(), null, null, null, null, null, null, false, null, Map.of(), List.of(), null, null, null, null,
                null, Set.of(), "")).toList());
        String comment = comment(new DecisionRequest("ACCEPT", request.comment()));
        List<FieldCandidateRow> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            for (int j = i + 1; j < ids.size(); j++) {
                String pair = AnalysisService.pairKey(ids.get(i), ids.get(j));
                FieldMappingCandidate c = existing.get(pair);
                if (c == null) {
                    UUID a = ids.get(i).compareTo(ids.get(j)) < 0 ? ids.get(i) : ids.get(j), b = a.equals(ids.get(i)) ? ids.get(j) : ids.get(i);
                    c = new FieldMappingCandidate(pair, a, b);
                    c.setScore(1);
                    c.setConfidence("MANUAL");
                    c.setEvidence(AnalysisService.JSON.writeValueAsString(List.of(Map.of("factor", "reviewer", "weight", 0,
                            "detail", "Merged by " + access.username() + (comment == null ? "" : ": " + comment)))));
                    c.setEvidenceHash(AnalysisService.sha(lookup.fields.get(a).getContentHash() + "||" + lookup.fields.get(b).getContentHash()));
                }
                c.setStatus(FieldMappingCandidate.Status.ACCEPTED);
                c.setStatusNote(null);
                c.setProposedCanonicalName(name);
                c.setDecidedBy(access.username());
                c.setDecidedAt(Instant.now());
                c.touch();
                c = fieldCandidates.save(c);
                out.add(row(c, lookup));
            }
        }
        decisions.save(new ReviewDecision("FIELD_MERGE", ids.getFirst(), "MERGED", null, comment,
                AnalysisService.JSON.writeValueAsString(Map.of("fields", ids, "proposedCanonicalName", name)), access.username()));
        audit.record("FIELDS_MERGED", name, ids.stream().map(id -> describe(lookup, id)).collect(Collectors.joining(", ")));
        return out;
    }

    // ------------------------------------------------------------------ object candidates

    public PageView<ObjectCandidateRow> objectCandidates(String q, String classification, String status, UUID repositoryId,
                                                         boolean includeRemoved, int page, int size) {
        Specification<ObjectMappingCandidate> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.isNotNull(root.get("targetObjectId")));
            if (classification != null && !classification.isBlank()) p.add(cb.equal(root.get("classification"), classification));
            if (status != null && !status.isBlank()) p.add(cb.equal(root.get("status"), FieldMappingCandidate.Status.valueOf(status)));
            return cb.and(p.toArray(Predicate[]::new));
        };
        List<ObjectMappingCandidate> all = objectCandidates.findAll(spec, Sort.by(Sort.Direction.DESC, "score").and(Sort.by("id")));
        Map<UUID, ObjectSide> sides = objectSides(all.stream().flatMap(c -> java.util.stream.Stream.of(c.getSourceObjectId(), c.getTargetObjectId()))
                .collect(Collectors.toSet()));
        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        List<ObjectCandidateRow> rows = new ArrayList<>();
        for (ObjectMappingCandidate c : all) {
            ObjectCandidateRow row = row(c, sides);
            if (row.source() == null || row.target() == null) continue;
            if (!includeRemoved && (row.source().removed() || row.target().removed())) continue;
            if (repositoryId != null && !repositoryId.equals(row.source().repositoryId()) && !repositoryId.equals(row.target().repositoryId())) continue;
            if (needle != null && !(row.source().name().toLowerCase(Locale.ROOT).contains(needle) || row.target().name().toLowerCase(Locale.ROOT).contains(needle))) continue;
            rows.add(row);
        }
        return page(rows, page, size);
    }

    @SuppressWarnings("unchecked")
    public ObjectCandidateDetail objectCandidate(UUID id) {
        ObjectMappingCandidate c = objectCandidates.findById(id).orElseThrow(() -> new NotFoundException("object candidate", id));
        Map<UUID, ObjectSide> sides = objectSides(Set.of(c.getSourceObjectId(), c.getTargetObjectId()));
        Map<String, Object> m = AnalysisService.JSON.readValue(c.getFieldMatches(), Map.class);
        return new ObjectCandidateDetail(row(c, sides), (List<Map<String, Object>>) m.getOrDefault("matched", List.of()),
                (List<String>) m.getOrDefault("onlySource", List.of()), (List<String>) m.getOrDefault("onlyTarget", List.of()),
                c.getConflicts() == null ? List.of() : AnalysisService.JSON.readValue(c.getConflicts(), List.class), list(c.getEvidence()),
                decisionViews(c.getId(), c.getEvidenceHash()));
    }

    @Transactional
    public ObjectCandidateDetail decideObject(UUID id, DecisionRequest request) {
        ObjectMappingCandidate c = objectCandidates.findById(id).orElseThrow(() -> new NotFoundException("object candidate", id));
        FieldMappingCandidate.Status to = target(request);
        c.setStatus(to);
        c.setStatusNote(null);
        c.setDecidedBy(access.username());
        c.setDecidedAt(Instant.now());
        c.touch();
        String comment = comment(request);
        decisions.save(new ReviewDecision("OBJECT_CANDIDATE", c.getId(), request.decision().toUpperCase(Locale.ROOT), c.getEvidenceHash(), comment,
                AnalysisService.JSON.writeValueAsString(Map.of("classification", c.getClassification(), "score", c.getScore())), access.username()));
        Map<UUID, ObjectSide> sides = objectSides(Set.of(c.getSourceObjectId(), c.getTargetObjectId()));
        audit.record("OBJECT_MAPPING_" + decisionWord(to), name(sides.get(c.getSourceObjectId())) + " / " + name(sides.get(c.getTargetObjectId()))
                + " (" + c.getClassification().toLowerCase(Locale.ROOT).replace('_', ' ') + ")", comment);
        return objectCandidate(id);
    }

    // ------------------------------------------------------------------ duplicates and the workbench

    /** The groups, worked out once and kept until candidates, decisions, analyses, scans or repositories change. */
    private record Cached(String stamp, List<DuplicateGroup> groups) {
    }

    private volatile Cached duplicates;

    private String stamp() {
        return fieldCandidates.count() + "|" + fieldCandidates.lastUpdated() + "|" + runs.lastFinished() + "|" + scans.lastFinished()
                + "|" + repositories.count() + "|" + decisions.count();
    }

    private List<DuplicateGroup> allDuplicates() {
        String stamp = stamp();
        Cached c = duplicates;
        if (c != null && c.stamp().equals(stamp)) return c.groups();
        List<DuplicateGroup> groups = List.copyOf(computeDuplicates());
        duplicates = new Cached(stamp, groups);
        return groups;
    }

    /** Groups of fields linked by accepted or open medium/high candidates (never by rejected ones), largest first. */
    public List<DuplicateGroup> duplicates(UUID repositoryId) {
        return allDuplicates().stream().filter(g -> repositoryId == null || g.members().stream().anyMatch(m -> repositoryId.equals(m.repositoryId())))
                .toList();
    }

    /** One page of the groups, without their members (the tree's top level). */
    public PageView<DuplicateSummary> duplicateSummaries(UUID repositoryId, boolean crossRepository, String q, int page, int size) {
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<DuplicateSummary> all = duplicates(repositoryId).stream()
                .filter(g -> !crossRepository || g.repositories() > 1)
                .filter(g -> needle.isEmpty() || g.proposedCanonicalName().toLowerCase(Locale.ROOT).contains(needle)
                        || g.members().stream().anyMatch(m -> m.name().toLowerCase(Locale.ROOT).contains(needle)
                        || String.valueOf(m.objectName()).toLowerCase(Locale.ROOT).contains(needle)))
                .map(ReviewService::summary).toList();
        int s = Math.max(1, Math.min(size, 200));
        int from = Math.min(Math.max(page, 0) * s, all.size());
        return new PageView<>(all.subList(from, Math.min(from + s, all.size())), all.size(), Math.max(page, 0), s);
    }

    /** One group's fields, by repository (the tree opened). */
    public DuplicateDetail duplicate(String key) {
        DuplicateGroup g = allDuplicates().stream().filter(x -> x.key().equals(key)).findFirst()
                .orElseThrow(() -> new NotFoundException("Duplicate group not found: the analysis may have changed it. Reload the list."));
        Map<UUID, List<FieldSide>> byRepo = new LinkedHashMap<>();
        for (FieldSide m : g.members()) byRepo.computeIfAbsent(m.repositoryId(), k -> new ArrayList<>()).add(m);
        List<DuplicateBranch> branches = byRepo.entrySet().stream()
                .map(e -> new DuplicateBranch(e.getKey(), e.getValue().getFirst().repositoryName(), e.getValue()))
                .sorted(Comparator.comparing(DuplicateBranch::repositoryName, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        return new DuplicateDetail(summary(g), branches);
    }

    private static DuplicateSummary summary(DuplicateGroup g) {
        return new DuplicateSummary(g.key(), g.proposedCanonicalName(), g.members().size(), g.repositories(), g.weakestConfidence(), g.open(), g.accepted());
    }

    private List<DuplicateGroup> computeDuplicates() {
        UUID repositoryId = null;
        List<FieldMappingCandidate> links = fieldCandidates.findAll().stream()
                .filter(c -> c.getTargetFieldId() != null && c.getStatus() != FieldMappingCandidate.Status.REJECTED
                        && !"LOW".equals(c.getConfidence())).toList();
        Lookup lookup = lookup(links.stream().flatMap(c -> java.util.stream.Stream.of(c.getSourceFieldId(), c.getTargetFieldId())).collect(Collectors.toSet()));
        // Linked fields form a group only within the same proposed name: the analysis already kept apart fields known
        // to differ when it chose the names, so chains such as line1 - street - line2 do not join here either.
        Map<String, Map<UUID, UUID>> parents = new HashMap<>();
        for (FieldMappingCandidate c : links) {
            if (!lookup.live(c.getSourceFieldId()) || !lookup.live(c.getTargetFieldId()) || c.getProposedCanonicalName() == null) continue;
            union(parents.computeIfAbsent(String.valueOf(c.getProposedCanonicalName()), k -> new HashMap<>()), c.getSourceFieldId(), c.getTargetFieldId());
        }
        Map<UUID, List<UUID>> groups = new HashMap<>();
        Map<UUID, List<FieldMappingCandidate>> byRoot = new HashMap<>();
        Map<String, UUID> rootKey = new HashMap<>();
        for (Map.Entry<String, Map<UUID, UUID>> e : parents.entrySet()) {
            Map<UUID, UUID> parent = e.getValue();
            for (UUID id : new ArrayList<>(parent.keySet())) {
                UUID root = find(parent, id);
                UUID key = rootKey.computeIfAbsent(e.getKey() + "|" + root, k -> UUID.randomUUID());
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(id);
            }
        }
        for (FieldMappingCandidate c : links) {
            Map<UUID, UUID> parent = parents.get(String.valueOf(c.getProposedCanonicalName()));
            if (parent == null || !parent.containsKey(c.getSourceFieldId())) continue;
            UUID key = rootKey.get(c.getProposedCanonicalName() + "|" + find(parent, c.getSourceFieldId()));
            byRoot.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
        }
        List<DuplicateGroup> out = new ArrayList<>();
        for (Map.Entry<UUID, List<UUID>> g : groups.entrySet()) {
            List<FieldSide> members = g.getValue().stream().map(id -> side(lookup, id)).filter(Objects::nonNull)
                    .sorted(Comparator.comparing(FieldSide::repositoryName, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(FieldSide::objectName))
                    .toList();
            if (repositoryId != null && members.stream().noneMatch(m -> repositoryId.equals(m.repositoryId()))) continue;
            List<FieldMappingCandidate> cs = byRoot.getOrDefault(g.getKey(), List.of());
            String weakest = cs.stream().map(FieldMappingCandidate::getConfidence).min(Comparator.comparingInt(ReviewService::rank)).orElse("MEDIUM");
            String name = cs.stream().map(FieldMappingCandidate::getProposedCanonicalName).filter(Objects::nonNull).findFirst()
                    .orElse(members.getFirst().name());
            String key = UUID.nameUUIDFromBytes((name + "|" + members.stream().map(m -> m.fieldId().toString()).sorted()
                    .collect(Collectors.joining(","))).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            out.add(new DuplicateGroup(key, name, members, (int) members.stream().map(FieldSide::repositoryId).distinct().count(), weakest,
                    (int) cs.stream().filter(c -> c.getStatus() == FieldMappingCandidate.Status.OPEN).count(),
                    (int) cs.stream().filter(c -> c.getStatus() == FieldMappingCandidate.Status.ACCEPTED).count()));
        }
        out.sort(Comparator.comparingInt((DuplicateGroup d) -> -d.repositories()).thenComparingInt(d -> -d.members().size())
                .thenComparing(DuplicateGroup::proposedCanonicalName));
        return out;
    }

    /** One object in the workbench: its fields with their proposed canonical names, its comparisons, and a proposal. */
    public Workbench workbench(UUID objectId) {
        DiscoveredObject o = objects.findById(objectId).orElseThrow(() -> new NotFoundException("discovered object", objectId));
        List<DiscoveredField> own = fields.findByObjectIdOrderByPosition(objectId).stream().filter(f -> f.getRemovedInScanId() == null).toList();
        List<ObjectMappingCandidate> cands = objectCandidates.findBySourceObjectIdOrTargetObjectId(objectId, objectId).stream()
                .filter(c -> c.getTargetObjectId() != null && c.getStatus() != FieldMappingCandidate.Status.REJECTED).toList();
        Set<UUID> objectIds = new HashSet<>(Set.of(objectId));
        cands.forEach(c -> { objectIds.add(c.getSourceObjectId()); objectIds.add(c.getTargetObjectId()); });
        Map<UUID, ObjectSide> sides = objectSides(objectIds);
        List<ObjectCandidateRow> comparisons = cands.stream().map(c -> row(c, sides))
                .sorted(Comparator.comparingDouble((ObjectCandidateRow r) -> -r.score())).toList();

        // Field candidates of this object's fields: their proposed names and the fields they match.
        Set<UUID> ownIds = own.stream().map(DiscoveredField::getId).collect(Collectors.toSet());
        List<FieldMappingCandidate> fcs = ownIds.isEmpty() ? List.of() : fieldCandidates.findBySourceFieldIdInOrTargetFieldIdIn(ownIds, ownIds).stream()
                .filter(c -> c.getTargetFieldId() != null && c.getStatus() != FieldMappingCandidate.Status.REJECTED && !"LOW".equals(c.getConfidence())).toList();
        Lookup lookup = lookup(fcs.stream().flatMap(c -> java.util.stream.Stream.of(c.getSourceFieldId(), c.getTargetFieldId())).collect(Collectors.toSet()));
        own.forEach(f -> lookup.fields.put(f.getId(), f));
        Map<UUID, String> proposed = new LinkedHashMap<>();
        Map<UUID, List<FieldSide>> matchedSources = new LinkedHashMap<>();
        Map<UUID, List<String>> conflicts = new LinkedHashMap<>();
        for (DiscoveredField f : own) {
            List<FieldSide> sources = new ArrayList<>();
            sources.add(side(lookup, f.getId()));
            List<String> cf = new ArrayList<>();
            String name = null;
            for (FieldMappingCandidate c : fcs) {
                UUID other = f.getId().equals(c.getSourceFieldId()) ? c.getTargetFieldId() : f.getId().equals(c.getTargetFieldId()) ? c.getSourceFieldId() : null;
                if (other == null) continue;
                FieldSide s = side(lookup, other);
                if (s != null && !s.removed()) sources.add(s);
                if (name == null) name = c.getProposedCanonicalName();
                if (c.getConflicts() != null) for (Object x : AnalysisService.JSON.readValue(c.getConflicts(), List.class)) cf.add(String.valueOf(x));
            }
            proposed.put(f.getId(), name == null ? NameTokens.camel(NameTokens.expand(f.getName())) : name);
            matchedSources.put(f.getId(), sources);
            conflicts.put(f.getId(), cf.stream().distinct().toList());
        }
        List<ObjectSide> basedOn = new ArrayList<>();
        basedOn.add(sides.get(objectId));
        List<String> notes = new ArrayList<>();
        for (ObjectCandidateRow r : comparisons) {
            if (r.classification().equals("EXACT_DUPLICATE") || r.classification().equals("SEMANTICALLY_EQUIVALENT")) {
                ObjectSide other = r.source().objectId().equals(objectId) ? r.target() : r.source();
                basedOn.add(other);
                if (r.conflicts() > 0) notes.add(other.name() + ": " + r.conflicts() + " conflict(s) to settle first");
            }
        }
        if (basedOn.size() == 1) notes.add("No equivalent object found yet: the proposal is this object's fields with standard names.");
        List<ProposedField> pfs = own.stream().map(f -> new ProposedField(proposed.get(f.getId()), f.getNormalizedType(),
                matchedSources.get(f.getId()), conflicts.get(f.getId()))).toList();
        String name = NameTokens.camel(NameTokens.expand(o.getName()));
        name = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        return new Workbench(sides.get(objectId), own.stream().map(InventoryService::field).toList(), proposed, comparisons,
                new Proposal(name, basedOn, pfs, notes));
    }

    // ------------------------------------------------------------------ helpers

    private FieldMappingCandidate.Status target(DecisionRequest request) {
        String d = request == null || request.decision() == null ? "" : request.decision().toUpperCase(Locale.ROOT);
        return switch (d) {
            case "ACCEPT" -> FieldMappingCandidate.Status.ACCEPTED;
            case "REJECT" -> FieldMappingCandidate.Status.REJECTED;
            case "REOPEN" -> FieldMappingCandidate.Status.OPEN;
            default -> throw ValidationErrors.single("decision", "choose ACCEPT, REJECT or REOPEN");
        };
    }

    private static String comment(DecisionRequest request) {
        String c = request == null ? null : ValidationErrors.trimToNull(request.comment());
        if (c != null && c.length() > 4000) throw ValidationErrors.single("comment", "is longer than 4000 characters");
        return c;
    }

    private static String decisionWord(FieldMappingCandidate.Status s) {
        return switch (s) {
            case ACCEPTED -> "ACCEPTED";
            case REJECTED -> "REJECTED";
            case OPEN -> "REOPENED";
        };
    }

    private static int rank(String confidence) {
        return switch (confidence) {
            case "LOW" -> 0;
            case "MEDIUM" -> 1;
            case "HIGH" -> 2;
            default -> 3;
        };
    }

    private List<DecisionView> decisionViews(UUID subjectId, String currentHash) {
        return decisions.findBySubjectIdOrderByDecidedAtDesc(subjectId).stream()
                .map(d -> new DecisionView(d.getId(), d.getSubjectType(), d.getDecision(), d.getComment(), d.getDecidedBy(), d.getDecidedAt(),
                        d.getEvidenceHash() != null && !d.getEvidenceHash().equals(currentHash))).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(String json) {
        return json == null ? List.of() : AnalysisService.JSON.readValue(json, List.class);
    }

    private static boolean matches(FieldSide s, String needle) {
        return s.name().toLowerCase(Locale.ROOT).contains(needle) || (s.objectName() != null && s.objectName().toLowerCase(Locale.ROOT).contains(needle));
    }

    private static <T> PageView<T> page(List<T> rows, int page, int size) {
        int sz = Math.max(1, Math.min(size <= 0 ? 50 : size, 500));
        int from = Math.min(rows.size(), Math.max(0, page) * sz);
        return new PageView<>(rows.subList(from, Math.min(rows.size(), from + sz)), rows.size(), Math.max(0, page), sz);
    }

    /** Fields, their objects, repositories and files, loaded once for a set of field ids. */
    private final class Lookup {
        final Map<UUID, DiscoveredField> fields = new HashMap<>();
        final Map<UUID, DiscoveredObject> objects = new HashMap<>();
        final Map<UUID, String> repoNames = new HashMap<>();
        final Map<UUID, String> paths = new HashMap<>();

        boolean live(UUID fieldId) {
            DiscoveredField f = fields.get(fieldId);
            DiscoveredObject o = f == null ? null : objects.get(f.getObjectId());
            return f != null && f.getRemovedInScanId() == null && o != null && o.getRemovedInScanId() == null;
        }
    }

    private Lookup lookup(Set<UUID> fieldIds) {
        Lookup l = new Lookup();
        if (fieldIds.isEmpty()) return l;
        fields.findAllById(fieldIds).forEach(f -> l.fields.put(f.getId(), f));
        objects.findAllById(l.fields.values().stream().map(DiscoveredField::getObjectId).collect(Collectors.toSet())).forEach(o -> l.objects.put(o.getId(), o));
        repositories.findAll().forEach(r -> l.repoNames.put(r.getId(), r.getName()));
        artifacts.findAllById(l.objects.values().stream().map(DiscoveredObject::getArtifactId).collect(Collectors.toSet()))
                .forEach(a -> l.paths.put(a.getId(), a.getPath()));
        return l;
    }

    private FieldSide side(Lookup l, UUID fieldId) {
        DiscoveredField f = l.fields.get(fieldId);
        if (f == null) return null;
        DiscoveredObject o = l.objects.get(f.getObjectId());
        return new FieldSide(f.getId(), f.getName(), f.getDataType(), f.getNormalizedType(), f.getObjectId(), o == null ? null : o.getName(),
                f.getRepositoryId(), l.repoNames.get(f.getRepositoryId()), o == null ? null : l.paths.get(o.getArtifactId()),
                f.getRemovedInScanId() != null || o == null || o.getRemovedInScanId() != null);
    }

    private String describe(Lookup l, UUID fieldId) {
        FieldSide s = side(l, fieldId);
        return s == null ? String.valueOf(fieldId) : s.repositoryName() + ":" + s.objectName() + "." + s.name();
    }

    @SuppressWarnings("unchecked")
    private FieldCandidateRow row(FieldMappingCandidate c, Lookup l) {
        return new FieldCandidateRow(c.getId(), side(l, c.getSourceFieldId()), side(l, c.getTargetFieldId()), c.getProposedCanonicalName(),
                c.getScore(), c.getConfidence(), c.getConflicts() == null ? List.of() : AnalysisService.JSON.readValue(c.getConflicts(), List.class),
                c.getStatus().name(), c.getStatusNote(), c.getDecidedBy(), c.getDecidedAt());
    }

    private Map<UUID, ObjectSide> objectSides(Set<UUID> ids) {
        Map<UUID, ObjectSide> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        List<DiscoveredObject> os = objects.findAllById(ids);
        Map<UUID, String> repoNames = new HashMap<>();
        repositories.findAll().forEach(r -> repoNames.put(r.getId(), r.getName()));
        Map<UUID, String> paths = new HashMap<>();
        artifacts.findAllById(os.stream().map(DiscoveredObject::getArtifactId).collect(Collectors.toSet())).forEach(a -> paths.put(a.getId(), a.getPath()));
        Map<UUID, Integer> counts = new HashMap<>();
        for (DiscoveredField f : fields.findByObjectIdIn(ids)) if (f.getRemovedInScanId() == null) counts.merge(f.getObjectId(), 1, Integer::sum);
        for (DiscoveredObject o : os) {
            out.put(o.getId(), new ObjectSide(o.getId(), o.getName(), o.getObjectType(), o.getTechnology(), o.getRepositoryId(),
                    repoNames.get(o.getRepositoryId()), paths.get(o.getArtifactId()), o.getBusinessDomain(), counts.getOrDefault(o.getId(), 0),
                    o.getRemovedInScanId() != null));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private ObjectCandidateRow row(ObjectMappingCandidate c, Map<UUID, ObjectSide> sides) {
        Map<String, Object> m = AnalysisService.JSON.readValue(c.getFieldMatches(), Map.class);
        int matched = ((List<Object>) m.getOrDefault("matched", List.of())).size();
        int onlyS = ((List<Object>) m.getOrDefault("onlySource", List.of())).size();
        int onlyT = ((List<Object>) m.getOrDefault("onlyTarget", List.of())).size();
        int conflicts = c.getConflicts() == null ? 0 : AnalysisService.JSON.readValue(c.getConflicts(), List.class).size();
        return new ObjectCandidateRow(c.getId(), sides.get(c.getSourceObjectId()), sides.get(c.getTargetObjectId()), c.getClassification(),
                c.getScore(), c.isConsolidate(), c.getRecommendation(), matched, onlyS, onlyT, conflicts, c.getStatus().name(), c.getStatusNote(),
                c.getDecidedBy(), c.getDecidedAt());
    }

    private static String name(ObjectSide s) {
        return s == null ? "?" : s.repositoryName() + ":" + s.name();
    }

    private static InventoryService.FieldView view(DiscoveredField f) {
        return f == null ? null : InventoryService.field(f);
    }

    private static void union(Map<UUID, UUID> parent, UUID a, UUID b) {
        parent.putIfAbsent(a, a);
        parent.putIfAbsent(b, b);
        UUID ra = find(parent, a), rb = find(parent, b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }

    private static UUID find(Map<UUID, UUID> parent, UUID x) {
        UUID r = x;
        while (!parent.get(r).equals(r)) r = parent.get(r);
        parent.put(x, r);
        return r;
    }
}
