package dev.specbuilder.intel.registry;

import dev.specbuilder.intel.analysis.FieldMappingCandidates;
import dev.specbuilder.intel.analysis.NameTokens;
import dev.specbuilder.intel.analysis.ReviewService;
import dev.specbuilder.intel.analysis.ReviewService.FieldSide;
import dev.specbuilder.intel.analysis.ReviewService.ProposedField;
import dev.specbuilder.intel.inventory.*;
import dev.specbuilder.intel.registry.Definitions.FieldDef;
import dev.specbuilder.intel.registry.RegistryService.*;
import dev.specbuilder.security.Feature;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import dev.specbuilder.validation.ValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Drafts canonical definitions from what repositories define: a field from chosen discovered fields, an object from
 * the workbench's recommendation. The drafts copy the discovered definitions (which stay as they are), record where
 * they came from as proposed mappings, and say what didn't fit. Nothing is approved here.
 */
@Service
@Transactional
public class RegistryImport {

    public record FromFieldsRequest(List<UUID> discoveredFieldIds, UUID primaryFieldId, String name, UUID domainId) {
    }

    public record FromObjectRequest(UUID discoveredObjectId, String name, UUID domainId) {
    }

    /** The canonical field or object drafted (or found), and what the person should know. */
    public record Result(Detail detail, List<String> notes) {
    }

    private final RegistryService registry;
    private final ReviewService review;
    private final DiscoveredFields discoveredFields;
    private final DiscoveredObjects discoveredObjects;
    private final DiscoveredRelationships discoveredRelationships;
    private final FieldMappingCandidates candidates;
    private final CanonicalDomains domains;
    private final CanonicalFields fields;
    private final CanonicalObjects objects;
    private final ObjectMappings objectMappings;
    private final dev.specbuilder.security.Access access;

    public RegistryImport(RegistryService registry, ReviewService review, DiscoveredFields discoveredFields, DiscoveredObjects discoveredObjects,
                          DiscoveredRelationships discoveredRelationships, FieldMappingCandidates candidates, CanonicalDomains domains,
                          CanonicalFields fields, CanonicalObjects objects, ObjectMappings objectMappings, dev.specbuilder.security.Access access) {
        this.domains = domains;
        this.fields = fields;
        this.objects = objects;
        this.objectMappings = objectMappings;
        this.access = access;
        this.registry = registry;
        this.review = review;
        this.discoveredFields = discoveredFields;
        this.discoveredObjects = discoveredObjects;
        this.discoveredRelationships = discoveredRelationships;
        this.candidates = candidates;
    }

    /**
     * A canonical field from discovered fields: defined like the primary one (the first, unless chosen), named as the
     * analysis proposed (unless named), with every chosen field proposed as mapping to it. If the registry already has
     * a field of that name in the domain, they are mapped to that one instead.
     */
    public Result fromFields(FromFieldsRequest r) {
        access.require(Feature.INTEL_VIEW);
        List<UUID> ids = r == null || r.discoveredFieldIds() == null ? List.of() : r.discoveredFieldIds().stream().distinct().toList();
        if (ids.isEmpty()) throw ValidationErrors.single("discoveredFieldIds", "choose at least one discovered field");
        List<DiscoveredField> fs = new ArrayList<>();
        for (UUID id : ids) fs.add(discoveredFields.findById(id).orElseThrow(() -> new NotFoundException("discovered field", id)));
        DiscoveredField primary = r.primaryFieldId() == null ? fs.getFirst()
                : fs.stream().filter(f -> f.getId().equals(r.primaryFieldId())).findFirst()
                .orElseThrow(() -> ValidationErrors.single("primaryFieldId", "must be one of the chosen fields"));
        if (r.domainId() != null) registry.domain(r.domainId());
        String name = ValidationErrors.trimToNull(r.name());
        if (name == null) name = proposedName(primary);
        List<String> notes = new ArrayList<>();
        CanonicalField f = drafted(primary, fs, name, r.domainId(), notes);
        return new Result(registry.field(f.getId()), notes);
    }

    private CanonicalField drafted(DiscoveredField primary, List<DiscoveredField> sources, String name, UUID domainId, List<String> notes) {
        Optional<CanonicalField> existing = fields.findByScopeKey(CanonicalField.scopeKey(domainId, name));
        CanonicalField f;
        if (existing.isPresent()) {
            f = existing.get();
            notes.add(name + " is already in the registry: the fields are proposed as mapping to it");
        } else {
            FieldDef def;
            try {
                def = Definitions.fromDiscovered(primary);
            } catch (IllegalArgumentException e) {
                throw ValidationErrors.single("discoveredFieldIds", e.getMessage());
            }
            List<String> aliases = sources.stream().map(DiscoveredField::getName).filter(n -> !n.equals(name)).distinct().toList();
            def = new FieldDef(def.type(), def.itemType(), def.format(), def.description(), def.example(), def.minLength(), def.maxLength(),
                    def.minimum(), def.maximum(), def.pattern(), def.enumValues(), aliases);
            for (DiscoveredField other : sources) {
                if (other == primary) continue;
                try {
                    List<String> diff = Definitions.diff(factsOf(Definitions.fromDiscovered(other)), factsOf(def));
                    if (!diff.isEmpty()) notes.add(other.getName() + " differs (" + String.join("; ", diff) + "): " + primary.getName() + "'s definition was used");
                } catch (IllegalArgumentException e) {
                    notes.add(e.getMessage());
                }
            }
            Detail d = registry.createField(new FieldRequest(name, domainId, def, "Drafted from " + describe(sources)));
            f = registry.canonicalField(d.summary().id());
        }
        for (DiscoveredField s : sources) registry.proposeField(s.getId(), f.getId(), Mapping.Type.EQUIVALENT, null);
        return f;
    }

    /** Facts compared between sources: the definition aside from names and aliases. */
    private static Map<String, Object> factsOf(FieldDef d) {
        Map<String, Object> m = new LinkedHashMap<>(d.facts());
        m.remove("aliases");
        m.remove("description");
        m.remove("example");
        return m;
    }

    private String proposedName(DiscoveredField f) {
        // The name the analysis proposed with the most confidence: accepted first, then the strongest match; weak matches don't name.
        return candidates.findBySourceFieldIdInOrTargetFieldIdIn(List.of(f.getId()), List.of(f.getId())).stream()
                .filter(c -> c.getProposedCanonicalName() != null && !"LOW".equals(c.getConfidence())
                        && c.getStatus() != dev.specbuilder.intel.analysis.FieldMappingCandidate.Status.REJECTED)
                .sorted(Comparator.comparing((dev.specbuilder.intel.analysis.FieldMappingCandidate c) ->
                                c.getStatus() != dev.specbuilder.intel.analysis.FieldMappingCandidate.Status.ACCEPTED)
                        .thenComparing(c -> -c.getScore()))
                .map(dev.specbuilder.intel.analysis.FieldMappingCandidate::getProposedCanonicalName).findFirst()
                .orElseGet(() -> NameTokens.camel(NameTokens.expand(f.getName())));
    }

    private String describe(List<DiscoveredField> fs) {
        List<String> out = new ArrayList<>();
        for (DiscoveredField f : fs) {
            String obj = discoveredObjects.findById(f.getObjectId()).map(DiscoveredObject::getName).orElse("?");
            out.add(obj + "." + f.getName());
        }
        String s = String.join(", ", out);
        return s.length() > 1500 ? s.substring(0, 1497) + "..." : s;
    }

    /**
     * A canonical object from the workbench's recommendation for a discovered object. Each of its fields becomes a
     * member: the canonical field of the proposed name if the registry has one, otherwise a draft made from it and
     * the fields it matches. A field holding another object becomes a relationship only when that object is already
     * mapped to a canonical object; nothing is guessed. The objects it was based on are proposed as mapping to it.
     */
    public Result fromWorkbench(FromObjectRequest r) {
        access.require(Feature.INTEL_VIEW);
        if (r == null || r.discoveredObjectId() == null) throw ValidationErrors.single("discoveredObjectId", "choose a discovered object");
        DiscoveredObject source = discoveredObjects.findById(r.discoveredObjectId())
                .orElseThrow(() -> new NotFoundException("discovered object", r.discoveredObjectId()));
        ReviewService.Workbench wb = review.workbench(source.getId());
        UUID domainId = r.domainId();
        if (domainId != null) registry.domain(domainId);
        else if (source.getBusinessDomain() != null) {
            domainId = domains.findByNameKey(source.getBusinessDomain().toLowerCase(Locale.ROOT)).map(CanonicalDomain::getId).orElse(null);
        }
        String name = ValidationErrors.trimToNull(r.name());
        if (name == null) name = wb.proposal().name();
        List<String> notes = new ArrayList<>();
        Optional<CanonicalObject> existing = objects.findByScopeKey(CanonicalObject.scopeKey(domainId, name));
        if (existing.isPresent()) {
            for (var o : wb.proposal().basedOn()) registry.proposeObject(o.objectId(), existing.get().getId(), Mapping.Type.EQUIVALENT, null);
            notes.add(name + " is already in the registry: the objects are proposed as mapping to it. Start a new version to change it.");
            return new Result(registry.object(existing.get().getId()), notes);
        }

        Map<String, DiscoveredRelationship> viaField = new HashMap<>();
        List<DiscoveredRelationship> inherits = new ArrayList<>();
        for (DiscoveredRelationship rel : discoveredRelationships.findByFromObjectIdAndRemovedInScanIdIsNull(source.getId())) {
            if ("INHERITS".equals(rel.getType())) inherits.add(rel);
            else if (rel.getViaFieldName() != null) viaField.put(rel.getViaFieldName(), rel);
        }
        List<MemberRequest> members = new ArrayList<>();
        List<RelationshipRequest> rels = new ArrayList<>();
        for (DiscoveredRelationship rel : inherits) {
            UUID target = mappedObject(rel.getToObjectId());
            if (target != null) rels.add(new RelationshipRequest(target, CanonicalObjectRelationship.Type.INHERITS, null, "1", false, null));
            else notes.add("It extends " + rel.getToName() + ", which has no canonical object yet: its fields aren't included");
        }
        List<ProposedField> proposed = wb.proposal().fields();
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < wb.fields().size(); i++) {
            var fv = wb.fields().get(i);
            DiscoveredField df = discoveredFields.findById(fv.id()).orElseThrow();
            boolean holdsObject = Set.of("OBJECT", "MAP").contains(df.getNormalizedType())
                    || ("ARRAY".equals(df.getNormalizedType()) && Set.of("OBJECT", "MAP").contains(String.valueOf(df.getItemType())));
            if (holdsObject) {
                DiscoveredRelationship rel = viaField.get(df.getName());
                UUID target = rel == null ? null : mappedObject(rel.getToObjectId());
                if (target == null) {
                    notes.add(df.getName() + " holds " + (df.getRefTypeName() == null ? "an object" : df.getRefTypeName())
                            + ", which has no canonical object yet: create one from it, then add the relationship");
                    continue;
                }
                boolean many = "ARRAY".equals(df.getNormalizedType());
                String card = many ? (df.isRequired() ? "1..*" : "0..*") : (df.isRequired() ? "1" : "0..1");
                if (!taken.add(df.getName().toLowerCase(Locale.ROOT))) continue;
                rels.add(new RelationshipRequest(target, CanonicalObjectRelationship.Type.COMPOSES, df.getName(), card, df.isRequired(), null));
                continue;
            }
            ProposedField pf = i < proposed.size() ? proposed.get(i) : null;
            String fieldName = pf == null ? NameTokens.camel(NameTokens.expand(df.getName())) : pf.proposedCanonicalName();
            if (!taken.add(fieldName.toLowerCase(Locale.ROOT))) {
                notes.add(df.getName() + " would be " + fieldName + " a second time: left out");
                continue;
            }
            List<DiscoveredField> sources = new ArrayList<>(List.of(df));
            if (pf != null) {
                for (FieldSide s : pf.sources()) {
                    if (!s.fieldId().equals(df.getId()) && !s.removed()) discoveredFields.findById(s.fieldId()).ifPresent(sources::add);
                }
            }
            try {
                CanonicalField cf = drafted(df, sources, fieldName, domainId, notes);
                members.add(new MemberRequest(cf.getId(), fieldName, df.isRequired(), null));
            } catch (ValidationException e) {
                notes.add(df.getName() + " left out: " + e.getMessage());
            }
        }
        Detail d = registry.createObject(new ObjectRequest(name, domainId, source.getDescription(), null,
                "Drafted from " + wb.object().repositoryName() + ": " + source.getName(), members, rels));
        for (var o : wb.proposal().basedOn()) registry.proposeObject(o.objectId(), d.summary().id(), Mapping.Type.EQUIVALENT, null);
        notes.addAll(wb.proposal().notes());
        return new Result(registry.object(d.summary().id()), notes);
    }

    /** The canonical object a discovered object is mapped to (approved first, then proposed), if any. */
    private UUID mappedObject(UUID discoveredObjectId) {
        if (discoveredObjectId == null) return null;
        List<ObjectMapping> ms = objectMappings.findByDiscoveredId(discoveredObjectId);
        return ms.stream().filter(m -> m.getStatus() == Mapping.Status.APPROVED).map(Mapping::getCanonicalId).findFirst()
                .or(() -> ms.stream().filter(m -> m.getStatus() == Mapping.Status.PROPOSED).map(Mapping::getCanonicalId).findFirst()).orElse(null);
    }
}
