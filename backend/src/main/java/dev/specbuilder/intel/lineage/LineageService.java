package dev.specbuilder.intel.lineage;

import dev.specbuilder.domain.Endpoint;
import dev.specbuilder.domain.Payload;
import dev.specbuilder.domain.PayloadField;
import dev.specbuilder.domain.ResponseDefinition;
import dev.specbuilder.intel.inventory.DiscoveredField;
import dev.specbuilder.intel.inventory.DiscoveredFields;
import dev.specbuilder.intel.inventory.DiscoveredObject;
import dev.specbuilder.intel.inventory.DiscoveredObjects;
import dev.specbuilder.intel.registry.*;
import dev.specbuilder.intel.repo.CodeRepositories;
import dev.specbuilder.intel.repo.CodeRepository;
import dev.specbuilder.intel.repo.SourceArtifact;
import dev.specbuilder.intel.repo.SourceArtifacts;
import dev.specbuilder.repository.EndpointRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * End-to-end lineage: repository → source file → discovered object → discovered field → canonical field → canonical
 * object → API specification object → endpoint. Every link is a stored fact: a scan recorded it, a mapping holds it
 * (approved, or proposed and marked as inferred), a canonical version lists it, a project keeps a copy, or an endpoint
 * uses it. Nothing is linked by a name looking alike. From where it starts the walk goes upstream (towards the
 * repositories) and downstream (towards the endpoints), never sideways, so it shows this thing's lineage, not everything
 * connected to its neighbours.
 */
@Service
@Transactional(readOnly = true)
public class LineageService {

    /** In lineage order: each type sits in its own column, upstream on the left. */
    public enum NodeType {
        REPOSITORY, SOURCE_FILE, DISCOVERED_OBJECT, DISCOVERED_FIELD, CANONICAL_FIELD, CANONICAL_OBJECT,
        /** An entry of a project's field inventory that is a copy of a canonical field version. */
        PROJECT_FIELD, SPEC_OBJECT, ENDPOINT
    }

    static final String PROJECT_FIELD_NOTE = "A project's field inventory entry is copied into its objects by value, and which objects took it "
            + "isn't recorded, so lineage stops at the entry rather than guessing from field names.";

    /**
     * How a link is known. SCANNED: read from the source; APPROVED: a person approved it; PROPOSED: inferred, waiting for
     * review; DRAFT: in a version not approved yet; RECORDED: stored by a project (a copy, an endpoint's use).
     */
    public enum Basis { SCANNED, APPROVED, PROPOSED, DRAFT, RECORDED }

    /** {@code projectId}: for project objects and endpoints, to open them. {@code removed}: no longer in the source. */
    public record Node(String key, NodeType type, UUID id, String name, String detail, String status, UUID projectId, UUID repositoryId,
                       boolean removed, List<String> facts) {
    }

    public record Edge(String from, String to, String relation, Basis basis, String detail) {
    }

    public record Lineage(String start, List<Node> nodes, List<Edge> edges, boolean truncated, Map<NodeType, Integer> counts, List<String> notes) {
    }

    static final int MAX_NODES = 300;

    private enum Way { UP, DOWN }

    private final DiscoveredObjects objects;
    private final DiscoveredFields fields;
    private final SourceArtifacts artifacts;
    private final CodeRepositories repositories;
    private final FieldMappings fieldMappings;
    private final ObjectMappings objectMappings;
    private final CanonicalFields canonicalFields;
    private final CanonicalObjects canonicalObjects;
    private final CanonicalVersions versions;
    private final CanonicalObjectFields members;
    private final CanonicalObjectRelationships relationships;
    private final SpecObjectReferences references;
    private final SpecReferenceService referenceService;
    private final PayloadRepository payloads;
    private final EndpointRepository endpoints;
    private final ApiUsage usage;
    private final dev.specbuilder.repository.FieldDefinitionRepository fieldDefinitions;
    private final dev.specbuilder.service.FieldDefinitionService fieldService;

    public LineageService(DiscoveredObjects objects, DiscoveredFields fields, SourceArtifacts artifacts, CodeRepositories repositories,
                          FieldMappings fieldMappings, ObjectMappings objectMappings, CanonicalFields canonicalFields,
                          CanonicalObjects canonicalObjects, CanonicalVersions versions, CanonicalObjectFields members,
                          CanonicalObjectRelationships relationships, SpecObjectReferences references, SpecReferenceService referenceService,
                          PayloadRepository payloads, EndpointRepository endpoints, ApiUsage usage,
                          dev.specbuilder.repository.FieldDefinitionRepository fieldDefinitions,
                          dev.specbuilder.service.FieldDefinitionService fieldService) {
        this.objects = objects;
        this.fields = fields;
        this.artifacts = artifacts;
        this.repositories = repositories;
        this.fieldMappings = fieldMappings;
        this.objectMappings = objectMappings;
        this.canonicalFields = canonicalFields;
        this.canonicalObjects = canonicalObjects;
        this.versions = versions;
        this.members = members;
        this.relationships = relationships;
        this.references = references;
        this.referenceService = referenceService;
        this.payloads = payloads;
        this.endpoints = endpoints;
        this.usage = usage;
        this.fieldDefinitions = fieldDefinitions;
        this.fieldService = fieldService;
    }

    /** The lineage of one thing, upstream and downstream. */
    public Lineage of(NodeType type, UUID id) {
        if (type == NodeType.REPOSITORY || type == NodeType.SOURCE_FILE) {
            throw ValidationErrors.single("type", "start from an object, a field, a project object or an endpoint");
        }
        Walk w = new Walk();
        Node start = node(w, type, id);
        if (start == null) throw new NotFoundException(label(type) + " " + id + " not found");
        Deque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{start, Way.UP});
        queue.add(new Object[]{start, Way.DOWN});
        while (!queue.isEmpty()) {
            Object[] q = queue.poll();
            Node n = (Node) q[0];
            Way way = (Way) q[1];
            if (!w.expanded.add(n.key() + "|" + way)) continue;
            for (Node next : (way == Way.UP ? up(w, n) : down(w, n))) queue.add(new Object[]{next, way});
        }
        List<Node> nodes = new ArrayList<>(w.nodes.values());
        nodes.sort(Comparator.comparing(Node::type).thenComparing(Node::name, String.CASE_INSENSITIVE_ORDER));
        Map<NodeType, Integer> counts = new EnumMap<>(NodeType.class);
        for (Node n : nodes) counts.merge(n.type(), 1, Integer::sum);
        List<String> notes = new ArrayList<>();
        long proposed = w.edges.values().stream().filter(e -> e.basis() == Basis.PROPOSED).count();
        if (proposed > 0) notes.add(proposed + " link(s) are proposed mappings: inferred by analysis, not yet approved by a reviewer.");
        long draft = w.edges.values().stream().filter(e -> e.basis() == Basis.DRAFT).count();
        if (draft > 0) notes.add(draft + " link(s) are in canonical versions that aren't approved yet.");
        if (w.truncated) notes.add("Only the first " + MAX_NODES + " items are shown: start from something narrower to see the rest.");
        notes.addAll(w.notes);
        return new Lineage(start.key(), nodes, new ArrayList<>(w.edges.values()), w.truncated, counts, notes);
    }

    // ------------------------------------------------------------------ walking

    private final class Walk {
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final Map<String, Edge> edges = new LinkedHashMap<>();
        final Set<String> expanded = new HashSet<>();
        final Map<UUID, Map<UUID, Boolean>> modified = new HashMap<>();
        final Set<String> notes = new LinkedHashSet<>();
        boolean truncated;

        Node add(Node n) {
            Node have = nodes.get(n.key());
            if (have != null) return have;
            if (nodes.size() >= MAX_NODES) {
                truncated = true;
                return null;
            }
            nodes.put(n.key(), n);
            return n;
        }

        /** Links run upstream to downstream. */
        void link(Node from, Node to, String relation, Basis basis, String detail) {
            if (from == null || to == null) return;
            edges.putIfAbsent(from.key() + ">" + to.key() + ">" + relation, new Edge(from.key(), to.key(), relation, basis, detail));
        }

        /** Whether the project changed its copy of a canonical object since it was made. */
        boolean modified(UUID projectId, UUID payloadId) {
            return modified.computeIfAbsent(projectId, p -> {
                Map<UUID, Boolean> m = new HashMap<>();
                for (SpecReferenceService.ReferenceView r : referenceService.list(p)) m.put(r.payloadId(), r.modified());
                return m;
            }).getOrDefault(payloadId, false);
        }
    }

    private List<Node> up(Walk w, Node n) {
        List<Node> out = new ArrayList<>();
        switch (n.type()) {
            case SOURCE_FILE -> repositories.findById(n.repositoryId()).ifPresent(r -> {
                Node rn = w.add(repository(r));
                w.link(rn, n, "contains", Basis.SCANNED, null);
                if (rn != null) out.add(rn);
            });
            case DISCOVERED_OBJECT -> objects.findById(n.id()).flatMap(o -> artifacts.findById(o.getArtifactId())).ifPresent(a -> {
                Node fn = w.add(file(a));
                w.link(fn, n, "defines", Basis.SCANNED, lines(objects.findById(n.id()).orElseThrow()));
                if (fn != null) out.add(fn);
            });
            case DISCOVERED_FIELD -> fields.findById(n.id()).flatMap(f -> objects.findById(f.getObjectId())).ifPresent(o -> {
                Node on = w.add(discoveredObject(o));
                w.link(on, n, "has field", Basis.SCANNED, null);
                if (on != null) out.add(on);
            });
            case CANONICAL_FIELD -> {
                for (FieldMapping m : fieldMappings.findByCanonicalId(n.id())) {
                    if (m.getStatus() == Mapping.Status.REJECTED) continue;
                    fields.findById(m.getDiscoveredId()).ifPresent(f -> {
                        Node fn = w.add(discoveredField(f));
                        w.link(fn, n, "mapped to", basis(m), mappingDetail(m));
                        if (fn != null) out.add(fn);
                    });
                }
            }
            case CANONICAL_OBJECT -> {
                CanonicalVersion v = effective(n.id());
                if (v != null) {
                    for (CanonicalObjectField m : members.findByObjectVersionIdOrderByPosition(v.getId())) {
                        canonicalFields.findById(m.getCanonicalFieldId()).ifPresent(f -> {
                            Node fn = w.add(canonicalField(f));
                            w.link(fn, n, "member of", membershipBasis(v), "as " + m.getPropertyName() + (m.isRequired() ? " (required)" : "")
                                    + " in v" + v.getVersion() + (m.getFieldVersion() == null ? "" : ", field pinned at v" + m.getFieldVersion()));
                            if (fn != null) out.add(fn);
                        });
                    }
                    for (CanonicalObjectRelationship r : relationships.findByObjectVersionIdOrderByPosition(v.getId())) {
                        canonicalObjects.findById(r.getTargetObjectId()).ifPresent(t -> {
                            Node tn = w.add(canonicalObject(t));
                            w.link(tn, n, relation(r), membershipBasis(v), relationDetail(r, v));
                            if (tn != null) out.add(tn);
                        });
                    }
                }
                for (ObjectMapping m : objectMappings.findByCanonicalId(n.id())) {
                    if (m.getStatus() == Mapping.Status.REJECTED) continue;
                    objects.findById(m.getDiscoveredId()).ifPresent(o -> {
                        Node on = w.add(discoveredObject(o));
                        w.link(on, n, "mapped to", basis(m), mappingDetail(m));
                        if (on != null) out.add(on);
                    });
                }
            }
            case PROJECT_FIELD -> fieldDefinitions.findById(n.id()).filter(d -> d.getCanonicalFieldId() != null)
                    .ifPresent(d -> canonicalFields.findById(d.getCanonicalFieldId()).ifPresent(c -> {
                        Node cn = w.add(canonicalField(c));
                        w.link(cn, n, "copied into", Basis.RECORDED, fieldCopyDetail(d));
                        if (cn != null) out.add(cn);
                    }));
            case SPEC_OBJECT -> references.findByPayloadId(n.id()).ifPresent(r -> canonicalObjects.findById(r.getCanonicalObjectId()).ifPresent(c -> {
                Node cn = w.add(canonicalObject(c));
                w.link(cn, n, "copied into", Basis.RECORDED, copyDetail(w, r));
                if (cn != null) out.add(cn);
            }));
            case ENDPOINT -> endpoints.findById(n.id()).ifPresent(e -> {
                for (Object[] used : payloadsOf(e)) {
                    Payload p = (Payload) used[0];
                    Node pn = w.add(specObject(p));
                    w.link(pn, n, "used by", Basis.RECORDED, used[1] + (used[2] == null ? "" : " via " + used[2]));
                    if (pn != null) out.add(pn);
                }
            });
            default -> {
            }
        }
        return out;
    }

    private List<Node> down(Walk w, Node n) {
        List<Node> out = new ArrayList<>();
        switch (n.type()) {
            case DISCOVERED_OBJECT -> {
                for (DiscoveredField f : fields.findByObjectIdOrderByPosition(n.id())) {
                    Node fn = w.add(discoveredField(f));
                    w.link(n, fn, "has field", Basis.SCANNED, null);
                    if (fn != null) out.add(fn);
                }
                for (ObjectMapping m : objectMappings.findByDiscoveredId(n.id())) {
                    if (m.getStatus() == Mapping.Status.REJECTED) continue;
                    canonicalObjects.findById(m.getCanonicalId()).ifPresent(c -> {
                        Node cn = w.add(canonicalObject(c));
                        w.link(n, cn, "mapped to", basis(m), mappingDetail(m));
                        if (cn != null) out.add(cn);
                    });
                }
            }
            case DISCOVERED_FIELD -> {
                for (FieldMapping m : fieldMappings.findByDiscoveredId(n.id())) {
                    if (m.getStatus() == Mapping.Status.REJECTED) continue;
                    canonicalFields.findById(m.getCanonicalId()).ifPresent(c -> {
                        Node cn = w.add(canonicalField(c));
                        w.link(n, cn, "mapped to", basis(m), mappingDetail(m));
                        if (cn != null) out.add(cn);
                    });
                }
            }
            case CANONICAL_FIELD -> {
                for (CanonicalObjectField m : members.findByCanonicalFieldId(n.id())) {
                    CanonicalVersion v = versions.findById(m.getObjectVersionId()).orElse(null);
                    if (v == null || !isEffective(v)) continue;
                    canonicalObjects.findById(v.getSubjectId()).ifPresent(o -> {
                        Node on = w.add(canonicalObject(o));
                        w.link(n, on, "member of", membershipBasis(v), "as " + m.getPropertyName() + (m.isRequired() ? " (required)" : "")
                                + " in v" + v.getVersion() + (m.getFieldVersion() == null ? "" : ", field pinned at v" + m.getFieldVersion()));
                        if (on != null) out.add(on);
                    });
                }
                for (dev.specbuilder.domain.FieldDefinition d : fieldDefinitions.findByCanonicalFieldId(n.id())) {
                    Node dn = w.add(projectField(d));
                    w.link(n, dn, "copied into", Basis.RECORDED, fieldCopyDetail(d));
                    if (dn != null) out.add(dn);
                }
            }
            case PROJECT_FIELD -> w.notes.add(PROJECT_FIELD_NOTE);
            case CANONICAL_OBJECT -> {
                for (CanonicalObjectRelationship r : relationships.findByTargetObjectId(n.id())) {
                    CanonicalVersion v = versions.findById(r.getObjectVersionId()).orElse(null);
                    if (v == null || !isEffective(v)) continue;
                    canonicalObjects.findById(v.getSubjectId()).ifPresent(o -> {
                        Node on = w.add(canonicalObject(o));
                        w.link(n, on, relation(r), membershipBasis(v), relationDetail(r, v));
                        if (on != null) out.add(on);
                    });
                }
                for (SpecObjectReference r : references.findByCanonicalObjectId(n.id())) {
                    payloads.findById(r.getPayloadId()).ifPresent(p -> {
                        Node pn = w.add(specObject(p));
                        w.link(n, pn, "copied into", Basis.RECORDED, copyDetail(w, r));
                        if (pn != null) out.add(pn);
                    });
                }
            }
            case SPEC_OBJECT -> {
                for (ApiUsage.Use u : usage.of(n.id())) {
                    Node en = endpoints.findById(u.endpointId()).map(e -> w.add(endpoint(e))).orElse(null);
                    w.link(n, en, "used by", Basis.RECORDED, u.place() + " (" + u.direction().name().toLowerCase(Locale.ROOT) + ")"
                            + (u.via() == null ? "" : " via " + u.via()));
                    if (en != null) out.add(en);
                }
            }
            default -> {
            }
        }
        return out;
    }

    /** An endpoint's objects: its own, then the objects they hold, as [payload, place, via]. */
    private List<Object[]> payloadsOf(Endpoint e) {
        List<Object[]> out = new ArrayList<>();
        Deque<Object[]> queue = new ArrayDeque<>();
        if (e.getRequestPayload() != null) queue.add(new Object[]{e.getRequestPayload(), "request body", null});
        if (e.getMessagePayload() != null) queue.add(new Object[]{e.getMessagePayload(), "message", null});
        for (ResponseDefinition r : e.getResponses()) if (r.getPayload() != null) queue.add(new Object[]{r.getPayload(), "response " + r.getStatusCode(), null});
        Set<UUID> seen = new HashSet<>();
        while (!queue.isEmpty() && out.size() < MAX_NODES) {
            Object[] q = queue.poll();
            Payload p = (Payload) q[0];
            if (!seen.add(p.getId())) continue;
            out.add(q);
            for (PayloadField f : p.getFields()) {
                if (f.getRefPayload() == null) continue;
                String step = p.getName() + "." + f.getName();
                queue.add(new Object[]{f.getRefPayload(), q[1], q[2] == null ? step : q[2] + " → " + step});
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ canonical versions

    /** The version that stands for the object now: the approved one, or the draft if none is approved yet. */
    private CanonicalVersion effective(UUID subjectId) {
        Canonical c = canonicalObjects.findById(subjectId).map(o -> (Canonical) o).or(() -> canonicalFields.findById(subjectId).map(f -> f)).orElse(null);
        if (c == null) return null;
        Integer v = c.getCurrentVersion() != null ? c.getCurrentVersion() : c.getOpenVersion();
        return v == null ? null : versions.findBySubjectIdAndVersion(subjectId, v).orElse(null);
    }

    private boolean isEffective(CanonicalVersion v) {
        CanonicalVersion e = effective(v.getSubjectId());
        return e != null && e.getId().equals(v.getId());
    }

    private static Basis membershipBasis(CanonicalVersion v) {
        return v.getStatus() == CanonicalVersion.Status.APPROVED || v.getStatus() == CanonicalVersion.Status.SUPERSEDED ? Basis.APPROVED : Basis.DRAFT;
    }

    private static String relation(CanonicalObjectRelationship r) {
        return switch (r.getType()) {
            case COMPOSES -> "part of";
            case REFERENCES -> "referred to by";
            case INHERITS -> "extended by";
        };
    }

    private static String relationDetail(CanonicalObjectRelationship r, CanonicalVersion v) {
        return (r.getPropertyName() == null ? "" : "as " + r.getPropertyName() + " ") + "(" + r.getCardinality() + ") in v" + v.getVersion()
                + (r.getTargetVersion() == null ? "" : ", pinned at v" + r.getTargetVersion());
    }

    private static Basis basis(Mapping m) {
        return m.getStatus() == Mapping.Status.APPROVED ? Basis.APPROVED : Basis.PROPOSED;
    }

    private static String mappingDetail(Mapping m) {
        String type = m.getMappingType().name().toLowerCase(Locale.ROOT);
        if (m.getStatus() == Mapping.Status.APPROVED) {
            return type + ", approved by " + m.getDecidedBy() + " on " + day(m.getDecidedAt()) + (m.getTransformation() == null ? "" : "; " + m.getTransformation());
        }
        return type + ", proposed by " + m.getCreatedBy() + " on " + day(m.getCreatedAt()) + ", not yet reviewed";
    }

    private String copyDetail(Walk w, SpecObjectReference r) {
        return "v" + r.getCanonicalVersion() + (w.modified(r.getProjectId(), r.getPayloadId()) ? ", changed in the project since it was copied" : "");
    }

    // ------------------------------------------------------------------ nodes

    private Node node(Walk w, NodeType type, UUID id) {
        Node n = switch (type) {
            case DISCOVERED_OBJECT -> objects.findById(id).map(this::discoveredObject).orElse(null);
            case DISCOVERED_FIELD -> fields.findById(id).map(this::discoveredField).orElse(null);
            case CANONICAL_FIELD -> canonicalFields.findById(id).map(this::canonicalField).orElse(null);
            case CANONICAL_OBJECT -> canonicalObjects.findById(id).map(this::canonicalObject).orElse(null);
            case PROJECT_FIELD -> fieldDefinitions.findById(id).map(this::projectField).orElse(null);
            case SPEC_OBJECT -> payloads.findById(id).map(this::specObject).orElse(null);
            case ENDPOINT -> endpoints.findById(id).map(this::endpoint).orElse(null);
            default -> null;
        };
        return n == null ? null : w.add(n);
    }

    static String key(NodeType t, UUID id) {
        return t.name() + ":" + id;
    }

    private Node repository(CodeRepository r) {
        String commit = r.getLastCommitId() == null ? null : "commit " + r.getLastCommitId().substring(0, Math.min(10, r.getLastCommitId().length()));
        return new Node(key(NodeType.REPOSITORY, r.getId()), NodeType.REPOSITORY, r.getId(), r.getName(),
                join(r.getBranch() == null ? null : "branch " + r.getBranch(), commit), null, null, r.getId(), false, List.of());
    }

    private Node file(SourceArtifact a) {
        String commit = a.getCommitId() == null ? null : "commit " + a.getCommitId().substring(0, Math.min(10, a.getCommitId().length()));
        return new Node(key(NodeType.SOURCE_FILE, a.getId()), NodeType.SOURCE_FILE, a.getId(), a.getPath(), join(a.getExtractor(), commit),
                a.getRemovedInScanId() != null ? "removed" : null, null, a.getRepositoryId(), a.getRemovedInScanId() != null, List.of());
    }

    private Node discoveredObject(DiscoveredObject o) {
        return new Node(key(NodeType.DISCOVERED_OBJECT, o.getId()), NodeType.DISCOVERED_OBJECT, o.getId(), o.getName(),
                join(o.getObjectType().toLowerCase(Locale.ROOT).replace('_', ' '), o.getTechnology()), o.getRemovedInScanId() != null ? "removed" : null,
                null, o.getRepositoryId(), o.getRemovedInScanId() != null, List.of(o.getQualifiedName()));
    }

    private Node discoveredField(DiscoveredField f) {
        String owner = objects.findById(f.getObjectId()).map(DiscoveredObject::getName).orElse("?");
        return new Node(key(NodeType.DISCOVERED_FIELD, f.getId()), NodeType.DISCOVERED_FIELD, f.getId(), owner + "." + f.getName(), f.getDataType(),
                f.getRemovedInScanId() != null ? "removed" : null, null, f.getRepositoryId(), f.getRemovedInScanId() != null, List.of());
    }

    private Node canonicalField(CanonicalField f) {
        return canonical(NodeType.CANONICAL_FIELD, f);
    }

    private Node canonicalObject(CanonicalObject o) {
        return canonical(NodeType.CANONICAL_OBJECT, o);
    }

    /** With its approval decisions, newest first. */
    private Node canonical(NodeType type, Canonical c) {
        List<String> facts = new ArrayList<>();
        for (CanonicalVersion v : versions.findBySubjectIdOrderByVersionDesc(c.getId())) {
            if (v.getDecidedBy() == null) continue;
            String what = switch (v.getStatus()) {
                case APPROVED, SUPERSEDED -> "approved";
                case REJECTED -> "rejected";
                default -> v.getStatus().name().toLowerCase(Locale.ROOT);
            };
            facts.add("v" + v.getVersion() + " " + what + " by " + v.getDecidedBy() + " on " + day(v.getDecidedAt())
                    + (v.getStatus() == CanonicalVersion.Status.SUPERSEDED ? " (since superseded)" : "")
                    + (v.getDecisionComment() == null ? "" : ": " + v.getDecisionComment()));
        }
        String status = c.getCurrentVersion() != null ? "v" + c.getCurrentVersion() + " approved" : "not approved yet";
        if (c.getOpenVersion() != null) status += " · v" + c.getOpenVersion() + " open";
        return new Node(key(type, c.getId()), type, c.getId(), c.getName(), null, status, null, null, false, facts);
    }

    private Node projectField(dev.specbuilder.domain.FieldDefinition d) {
        dev.specbuilder.domain.Project p = d.getProject();
        return new Node(key(NodeType.PROJECT_FIELD, d.getId()), NodeType.PROJECT_FIELD, d.getId(), d.getField().getName(),
                "field inventory of " + p.getName(), p.isDraft() ? "working copy of a change" : null, p.getId(), null, false, List.of());
    }

    /** "v2", or "v2, changed in the project since it was copied". */
    private String fieldCopyDetail(dev.specbuilder.domain.FieldDefinition d) {
        var link = fieldService.get(d.getProject().getId(), d.getId()).canonical();
        return "v" + d.getCanonicalVersion() + (link != null && link.modified() ? ", changed in the project since it was copied" : "");
    }

    private Node specObject(Payload p) {
        return new Node(key(NodeType.SPEC_OBJECT, p.getId()), NodeType.SPEC_OBJECT, p.getId(), p.getName(), "in " + p.getProject().getName(),
                p.getProject().isDraft() ? "working copy of a change" : null, p.getProject().getId(), null, false, List.of());
    }

    private Node endpoint(Endpoint e) {
        return new Node(key(NodeType.ENDPOINT, e.getId()), NodeType.ENDPOINT, e.getId(), e.getName(), ApiUsage.route(e) + " · " + e.getProject().getName(),
                e.getProject().isDraft() ? "working copy of a change" : null, e.getProject().getId(), null, false, List.of());
    }

    private static String lines(DiscoveredObject o) {
        return o.getLineStart() == null ? null : "lines " + o.getLineStart() + (o.getLineEnd() == null ? "" : "–" + o.getLineEnd());
    }

    static String label(NodeType t) {
        return t.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String join(String a, String b) {
        if (a == null) return b;
        return b == null ? a : a + " · " + b;
    }

    static String day(Instant i) {
        return i == null ? "?" : i.toString().substring(0, 10);
    }
}
