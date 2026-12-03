package dev.specbuilder.reference;

import dev.specbuilder.domain.ReferenceKind;
import dev.specbuilder.reference.ReferenceDataService.ReferenceData;
import dev.specbuilder.reference.ReferenceDataService.ValueRequest;
import dev.specbuilder.reference.ReferenceDataService.ValueView;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.UUID;

/** The channels, segments and entities that classify capabilities. Reading is open to everyone signed in; changing is for admins. */
@RestController
@RequestMapping("/api/reference-data")
public class ReferenceDataController {

    private final ReferenceDataService service;

    public ReferenceDataController(ReferenceDataService service) {
        this.service = service;
    }

    @GetMapping
    public ReferenceData all() {
        return service.all();
    }

    @PostMapping("/{kind}")
    public ResponseEntity<ValueView> create(@PathVariable String kind, @RequestBody ValueRequest request) {
        return ResponseEntity.status(201).body(service.create(kind(kind), request));
    }

    @PutMapping("/{kind}/{id}")
    public ValueView update(@PathVariable String kind, @PathVariable UUID id, @RequestBody ValueRequest request) {
        return service.update(kind(kind), id, request);
    }

    @DeleteMapping("/{kind}/{id}")
    public ResponseEntity<Void> delete(@PathVariable String kind, @PathVariable UUID id) {
        service.delete(kind(kind), id);
        return ResponseEntity.noContent().build();
    }

    /** "channel", "segment" or "entity" (or their plural). */
    static ReferenceKind kind(String path) {
        String k = path.toUpperCase(Locale.ROOT);
        if (k.endsWith("IES")) k = k.substring(0, k.length() - 3) + "Y";
        else if (k.endsWith("S")) k = k.substring(0, k.length() - 1);
        try {
            return ReferenceKind.valueOf(k);
        } catch (IllegalArgumentException e) {
            throw ValidationErrors.single("kind", "use channel, segment, entity, application or repository");
        }
    }
}
