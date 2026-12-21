package dev.specbuilder.intel.registry;

import dev.specbuilder.api.dto.FieldDefinitionView;
import dev.specbuilder.intel.registry.SpecReferenceService.UpdateRequest;
import dev.specbuilder.intel.registry.SpecReferenceService.UseFieldsRequest;
import dev.specbuilder.intel.registry.SpecReferenceService.UseFieldsResult;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Canonical fields in a project's field inventory: copy approved ones in, move a copy to a newer approved version, or
 * unlink it. Changes go through the project's usual guard (four-eyes approval on live projects) and need
 * FIELD_INVENTORY_EDIT, like the project's other field inventory changes. The links show on the field inventory.
 */
@RestController
@RequestMapping("/api/projects/{projectId}/canonical-fields")
public class CanonicalFieldUseController {

    private final SpecReferenceService references;

    public CanonicalFieldUseController(SpecReferenceService references) {
        this.references = references;
    }

    @PostMapping
    public UseFieldsResult use(@PathVariable UUID projectId, @RequestBody UseFieldsRequest r) {
        return references.useFields(projectId, r);
    }

    @PostMapping("/{fieldDefinitionId}/update")
    public FieldDefinitionView update(@PathVariable UUID projectId, @PathVariable UUID fieldDefinitionId,
                                      @RequestBody(required = false) UpdateRequest r) {
        return references.updateField(projectId, fieldDefinitionId, r);
    }

    @DeleteMapping("/{fieldDefinitionId}")
    public ResponseEntity<Void> unlink(@PathVariable UUID projectId, @PathVariable UUID fieldDefinitionId) {
        references.unlinkField(projectId, fieldDefinitionId);
        return ResponseEntity.noContent().build();
    }
}
