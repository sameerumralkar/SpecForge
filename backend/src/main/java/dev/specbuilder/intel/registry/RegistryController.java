package dev.specbuilder.intel.registry;

import dev.specbuilder.intel.registry.RegistryService.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * The canonical registry. Reading needs PROJECT_VIEW (approved definitions are standards); mappings to repositories
 * also need INTEL_VIEW; changing needs CANONICAL_EDIT; approving and rejecting need CANONICAL_APPROVE (see AccessRules).
 */
@RestController
@RequestMapping("/api/canonical")
public class RegistryController {

    private final RegistryService registry;
    private final RegistryImport imports;
    private final Resolver resolver;

    public RegistryController(RegistryService registry, RegistryImport imports, Resolver resolver) {
        this.registry = registry;
        this.imports = imports;
        this.resolver = resolver;
    }

    // ---- domains

    @GetMapping("/domains")
    public List<DomainView> domains() {
        return registry.domains();
    }

    @PostMapping("/domains")
    public ResponseEntity<DomainView> createDomain(@RequestBody DomainRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(registry.createDomain(r));
    }

    @PutMapping("/domains/{id}")
    public DomainView updateDomain(@PathVariable UUID id, @RequestBody DomainRequest r) {
        return registry.updateDomain(id, r);
    }

    @DeleteMapping("/domains/{id}")
    public ResponseEntity<Void> deleteDomain(@PathVariable UUID id) {
        registry.deleteDomain(id);
        return ResponseEntity.noContent().build();
    }

    // ---- fields

    @GetMapping("/fields")
    public List<Summary> fields(@RequestParam(required = false) String q, @RequestParam(required = false) UUID domainId,
                                @RequestParam(required = false) String status) {
        return registry.fieldList(q, domainId, status);
    }

    @GetMapping("/fields/{id}")
    public Detail field(@PathVariable UUID id) {
        return registry.field(id);
    }

    @PostMapping("/fields")
    public ResponseEntity<Detail> createField(@RequestBody FieldRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(registry.createField(r));
    }

    @PutMapping("/fields/{id}/draft")
    public Detail updateField(@PathVariable UUID id, @RequestBody FieldRequest r) {
        return registry.updateField(id, r);
    }

    @PostMapping("/fields/from-discovered")
    public RegistryImport.Result fieldFromDiscovered(@RequestBody RegistryImport.FromFieldsRequest r) {
        return imports.fromFields(r);
    }

    // ---- objects

    @GetMapping("/objects")
    public List<Summary> objects(@RequestParam(required = false) String q, @RequestParam(required = false) UUID domainId,
                                 @RequestParam(required = false) String status) {
        return registry.objectList(q, domainId, status);
    }

    @GetMapping("/objects/{id}")
    public Detail object(@PathVariable UUID id) {
        return registry.object(id);
    }

    @PostMapping("/objects")
    public ResponseEntity<Detail> createObject(@RequestBody ObjectRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(registry.createObject(r));
    }

    @PutMapping("/objects/{id}/draft")
    public Detail updateObject(@PathVariable UUID id, @RequestBody ObjectRequest r) {
        return registry.updateObject(id, r);
    }

    @PostMapping("/objects/from-workbench")
    public RegistryImport.Result objectFromWorkbench(@RequestBody RegistryImport.FromObjectRequest r) {
        return imports.fromWorkbench(r);
    }

    /** An approved version as standalone OpenAPI components (the approved one, unless a version is given). */
    @GetMapping("/objects/{id}/openapi")
    public Resolver.OpenApiView openApi(@PathVariable UUID id, @RequestParam(required = false) Integer version) {
        Integer v = version != null ? version : registry.canonicalObject(id).getCurrentVersion();
        if (v == null) throw dev.specbuilder.validation.ValidationErrors.single("version", "no approved version yet");
        return resolver.openApi(id, v);
    }

    // ---- versions (kind: FIELD or OBJECT)

    @PostMapping("/{kind}/{id}/versions")
    public VersionView newVersion(@PathVariable String kind, @PathVariable UUID id) {
        return registry.newVersion(kind(kind), id);
    }

    @DeleteMapping("/{kind}/{id}/draft")
    public ResponseEntity<Void> discard(@PathVariable String kind, @PathVariable UUID id) {
        registry.discard(kind(kind), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/versions")
    public List<VersionSummary> versions(@RequestParam(required = false) String status, @RequestParam(required = false) String kind) {
        return registry.versionList(status, kind);
    }

    @GetMapping("/versions/{id}")
    public VersionView version(@PathVariable UUID id) {
        return registry.versionDetail(id);
    }

    @GetMapping("/versions/{id}/diff")
    public VersionDiff diff(@PathVariable UUID id, @RequestParam(required = false) Integer against) {
        return registry.diff(id, against);
    }

    @PostMapping("/versions/{id}/submit")
    public VersionView submit(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest r) {
        return registry.submit(id, r);
    }

    @PostMapping("/versions/{id}/withdraw")
    public VersionView withdraw(@PathVariable UUID id) {
        return registry.withdraw(id);
    }

    @PostMapping("/versions/{id}/approve")
    public VersionView approve(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest r) {
        return registry.approve(id, r);
    }

    @PostMapping("/versions/{id}/reject")
    public VersionView reject(@PathVariable UUID id, @RequestBody(required = false) DecisionRequest r) {
        return registry.reject(id, r);
    }

    @GetMapping("/queue")
    public Queue queue() {
        return registry.queue();
    }

    // ---- mappings

    @PostMapping("/mappings")
    public List<MappingView> propose(@RequestBody MappingRequest r) {
        return registry.propose(r);
    }

    @PostMapping("/mappings/{kind}/{id}/approve")
    public MappingView approveMapping(@PathVariable String kind, @PathVariable UUID id, @RequestBody(required = false) DecisionRequest r) {
        return registry.decideMapping(kind(kind), id, true, r);
    }

    @PostMapping("/mappings/{kind}/{id}/reject")
    public MappingView rejectMapping(@PathVariable String kind, @PathVariable UUID id, @RequestBody(required = false) DecisionRequest r) {
        return registry.decideMapping(kind(kind), id, false, r);
    }

    @DeleteMapping("/mappings/{kind}/{id}")
    public ResponseEntity<Void> removeMapping(@PathVariable String kind, @PathVariable UUID id) {
        registry.removeMapping(kind(kind), id);
        return ResponseEntity.noContent().build();
    }

    /** The canonical objects or fields something discovered is mapped to (repository content: needs INTEL_VIEW). */
    @GetMapping("/discovered/{kind}/{id}/mappings")
    public List<MappingView> mappingsOfDiscovered(@PathVariable String kind, @PathVariable UUID id) {
        return registry.mappingsOfDiscovered(kind(kind), id);
    }

    /** "fields" / "objects" / "FIELD" / "OBJECT" → FIELD or OBJECT. */
    private static String kind(String k) {
        return switch (k.toLowerCase(java.util.Locale.ROOT)) {
            case "field", "fields" -> "FIELD";
            case "object", "objects" -> "OBJECT";
            default -> throw dev.specbuilder.validation.ValidationErrors.single("kind", "fields or objects");
        };
    }
}
