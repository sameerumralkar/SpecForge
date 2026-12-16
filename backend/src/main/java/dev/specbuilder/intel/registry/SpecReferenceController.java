package dev.specbuilder.intel.registry;

import dev.specbuilder.intel.registry.SpecReferenceService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * A project's canonical objects. Changes go through the project's usual guard (four-eyes approval on live projects)
 * and need OBJECT_EDIT, like the project's other objects.
 */
@RestController
@RequestMapping("/api/projects/{projectId}/canonical-objects")
public class SpecReferenceController {

    private final SpecReferenceService references;

    public SpecReferenceController(SpecReferenceService references) {
        this.references = references;
    }

    @GetMapping
    public List<ReferenceView> list(@PathVariable UUID projectId) {
        return references.list(projectId);
    }

    @PostMapping
    public UseResult use(@PathVariable UUID projectId, @RequestBody UseRequest r) {
        return references.use(projectId, r);
    }

    @PostMapping("/{referenceId}/update")
    public UseResult update(@PathVariable UUID projectId, @PathVariable UUID referenceId, @RequestBody(required = false) UpdateRequest r) {
        return references.update(projectId, referenceId, r);
    }

    @DeleteMapping("/{referenceId}")
    public ResponseEntity<Void> unlink(@PathVariable UUID projectId, @PathVariable UUID referenceId) {
        references.unlink(projectId, referenceId);
        return ResponseEntity.noContent().build();
    }
}
