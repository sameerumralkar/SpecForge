package dev.specbuilder.api;

import dev.specbuilder.api.dto.ErrorCodeRequest;
import dev.specbuilder.api.dto.ErrorCodeView;
import dev.specbuilder.api.dto.ErrorLinksRequest;
import dev.specbuilder.service.ErrorCodeService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/** The error-code inventory: codes, messages and statuses, and the fields and rules each one is linked to. */
@RestController
@RequestMapping("/api/projects/{projectId}/error-codes")
public class ErrorCodeController {

    private final ErrorCodeService codes;
    private final dev.specbuilder.service.ErrorCodeNomenclatureService nomenclature;

    public ErrorCodeController(ErrorCodeService codes, dev.specbuilder.service.ErrorCodeNomenclatureService nomenclature) {
        this.codes = codes;
        this.nomenclature = nomenclature;
    }

    /** The error code mapping: each API with the full codes (Application + Repository + Error code) it answers with, and why. */
    @GetMapping("/mapping")
    public dev.specbuilder.service.ErrorCodeNomenclatureService.Mapping mapping(@PathVariable UUID projectId) {
        return nomenclature.mapping(projectId);
    }

    /** Codes for a field's basic validation rules that have none: existing codes with the same message are reused. */
    @PostMapping("/propose")
    public dev.specbuilder.service.ErrorCodeNomenclatureService.Proposal propose(@PathVariable UUID projectId,
                                                                               @RequestBody dev.specbuilder.api.dto.FieldDto field) {
        return nomenclature.propose(projectId, field);
    }

    @GetMapping
    public List<ErrorCodeView> list(@PathVariable UUID projectId) {
        return codes.list(projectId);
    }

    @GetMapping("/{id}")
    public ErrorCodeView get(@PathVariable UUID projectId, @PathVariable UUID id) {
        return codes.get(projectId, id);
    }

    @PostMapping
    public ResponseEntity<ErrorCodeView> create(@PathVariable UUID projectId, @RequestBody ErrorCodeRequest request, @RequestParam(defaultValue = "false") boolean allowDuplicate) {
        ErrorCodeView view = codes.create(projectId, request, allowDuplicate);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/error-codes/" + view.id())).body(view);
    }

    @PutMapping("/{id}")
    public ErrorCodeView update(@PathVariable UUID projectId, @PathVariable UUID id, @RequestBody ErrorCodeRequest request, @RequestParam(defaultValue = "false") boolean allowDuplicate) {
        return codes.update(projectId, id, request, allowDuplicate);
    }

    /** Also unlinks the code from every field, rule and check. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID projectId, @PathVariable UUID id) {
        codes.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }

    /** Replaces the fields and rules the code is linked to. */
    @PutMapping("/{id}/links")
    public ErrorCodeView setLinks(@PathVariable UUID projectId, @PathVariable UUID id, @RequestBody ErrorLinksRequest request) {
        return codes.setLinks(projectId, id, request);
    }
}
