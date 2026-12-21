package dev.specbuilder.intel;

import dev.specbuilder.intel.inventory.InventoryService;
import dev.specbuilder.intel.inventory.InventoryService.*;
import dev.specbuilder.intel.repo.RepositoryService;
import dev.specbuilder.intel.repo.RepositoryService.*;
import dev.specbuilder.intel.scan.ScannerRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * Repository intelligence: repositories and their scans, and the discovered object and field inventories. Reading
 * needs INTEL_VIEW; registering repositories and scanning needs REPOSITORY_MANAGE (see AccessRules).
 */
@RestController
@RequestMapping("/api/intel")
public class IntelController {

    private final RepositoryService repositories;
    private final InventoryService inventory;
    private final ScannerRegistry registry;

    public IntelController(RepositoryService repositories, InventoryService inventory, ScannerRegistry registry) {
        this.repositories = repositories;
        this.inventory = inventory;
        this.registry = registry;
    }

    /** Which technologies are extracted, and which are only detected. */
    @GetMapping("/capabilities")
    public List<ScannerRegistry.Capability> capabilities() {
        return registry.capabilities();
    }

    @GetMapping("/credentials")
    public List<CredentialOption> credentials() {
        return repositories.credentials();
    }

    // ---- repositories

    @GetMapping("/repositories")
    public List<RepositoryView> list() {
        return repositories.list();
    }

    @GetMapping("/repositories/{id}")
    public RepositoryView get(@PathVariable UUID id) {
        return repositories.get(id);
    }

    @PostMapping("/repositories")
    public ResponseEntity<RepositoryView> create(@RequestBody RepositoryRequest request) {
        RepositoryView v = repositories.create(request);
        return ResponseEntity.created(URI.create("/api/intel/repositories/" + v.id())).body(v);
    }

    @PutMapping("/repositories/{id}")
    public RepositoryView update(@PathVariable UUID id, @RequestBody RepositoryRequest request) {
        return repositories.update(id, request);
    }

    @DeleteMapping("/repositories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        repositories.delete(id);
    }

    @GetMapping("/repositories/{id}/files")
    public List<ArtifactView> files(@PathVariable UUID id) {
        return inventory.artifacts(id);
    }

    // ---- scans

    /** Starts a scan in the background: 202 with the queued scan. The token is used for this scan only, never stored. */
    /**
     * The repository's files, as a zip in the request body (application/zip), replacing the previous upload. The
     * archive is read as a stream: no form upload, so its size is limited by specforge.intel.upload-max-bytes only.
     */
    @PostMapping(value = "/repositories/{id}/upload", consumes = {"application/zip", "application/octet-stream"})
    public dev.specbuilder.intel.repo.RepositoryUploads.Result upload(@PathVariable UUID id, jakarta.servlet.http.HttpServletRequest request)
            throws java.io.IOException {
        return repositories.upload(id, request.getInputStream());
    }

    @PostMapping("/repositories/{id}/scans")
    public ResponseEntity<ScanView> scan(@PathVariable UUID id, @RequestBody(required = false) ScanRequest request) {
        return ResponseEntity.accepted().body(repositories.scan(id, request));
    }

    @GetMapping("/repositories/{id}/scans")
    public List<ScanView> scans(@PathVariable UUID id) {
        return repositories.scans(id);
    }

    @GetMapping("/scans")
    public List<ScanView> allScans() {
        return repositories.scans(null);
    }

    @GetMapping("/scans/{scanId}")
    public ScanView scanDetail(@PathVariable UUID scanId) {
        return repositories.scanDetail(scanId);
    }

    @GetMapping("/scans/{scanId}/changes")
    public List<ChangeView> scanChanges(@PathVariable UUID scanId) {
        return inventory.scanChanges(scanId);
    }

    @PostMapping("/scans/{scanId}/cancel")
    public ScanView cancel(@PathVariable UUID scanId) {
        return repositories.cancel(scanId);
    }

    // ---- inventories

    @GetMapping("/objects")
    public PageView<ObjectRow> objects(@RequestParam(required = false) String q, @RequestParam(required = false) UUID repositoryId,
                                       @RequestParam(required = false) String technology, @RequestParam(required = false) String objectType,
                                       @RequestParam(required = false) String domain, @RequestParam(defaultValue = "false") boolean includeRemoved,
                                       @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
                                       @RequestParam(defaultValue = "name") String sort, @RequestParam(defaultValue = "false") boolean desc) {
        return inventory.objects(q, repositoryId, technology, objectType, domain, includeRemoved, page, size, sort, desc);
    }

    @GetMapping("/objects/{id}")
    public ObjectDetail object(@PathVariable UUID id) {
        return inventory.object(id);
    }

    @GetMapping("/objects/{id}/source")
    public SourceView source(@PathVariable UUID id) {
        return inventory.source(id);
    }

    @GetMapping("/fields")
    public PageView<FieldRow> fields(@RequestParam(required = false) String q, @RequestParam(required = false) UUID repositoryId,
                                     @RequestParam(required = false) UUID objectId, @RequestParam(required = false) String type,
                                     @RequestParam(required = false) Boolean required, @RequestParam(defaultValue = "false") boolean includeRemoved,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
                                     @RequestParam(defaultValue = "name") String sort, @RequestParam(defaultValue = "false") boolean desc) {
        return inventory.fields(q, repositoryId, objectId, type, required, includeRemoved, page, size, sort, desc);
    }

    @GetMapping("/fields/{id}")
    public FieldDetail field(@PathVariable UUID id) {
        return inventory.field(id);
    }
}
