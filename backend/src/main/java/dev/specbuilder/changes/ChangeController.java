package dev.specbuilder.changes;

import dev.specbuilder.changes.ChangeService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Four-eyes approval: changes, their working copies and decisions. */
@RestController
@RequestMapping("/api/changes")
public class ChangeController {

    private final ChangeService changes;

    public ChangeController(ChangeService changes) {
        this.changes = changes;
    }

    /** {@code scope}: open (default: being worked on or waiting for approval) or all. */
    @GetMapping
    public List<ChangeView> list(@RequestParam(defaultValue = "open") String scope) {
        return changes.list(scope);
    }

    /** One change, with what it changes item by item. */
    @GetMapping("/{id}")
    public ChangeView get(@PathVariable UUID id) {
        return changes.get(id);
    }

    @PostMapping
    public ResponseEntity<ChangeView> start(@RequestBody StartRequest request) {
        return ResponseEntity.status(201).body(changes.start(request));
    }

    @PutMapping("/{id}")
    public ChangeView update(@PathVariable UUID id, @RequestBody TextRequest request) {
        return changes.update(id, request);
    }

    @PostMapping("/{id}/submit")
    public ChangeView submit(@PathVariable UUID id, @RequestBody(required = false) TextRequest request) {
        return changes.submit(id, request);
    }

    @PostMapping("/{id}/withdraw")
    public ChangeView withdraw(@PathVariable UUID id) {
        return changes.withdraw(id);
    }

    @PostMapping("/{id}/cancel")
    public ChangeView cancel(@PathVariable UUID id) {
        return changes.cancel(id);
    }

    @PostMapping("/{id}/approve")
    public ChangeView approve(@PathVariable UUID id, @RequestBody(required = false) TextRequest request) {
        return changes.approve(id, request);
    }

    @PostMapping("/{id}/reject")
    public ChangeView reject(@PathVariable UUID id, @RequestBody TextRequest request) {
        return changes.reject(id, request);
    }
}
