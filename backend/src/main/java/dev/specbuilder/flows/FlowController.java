package dev.specbuilder.flows;

import dev.specbuilder.flows.FlowService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Flows: journeys across a project's APIs, each drawn as one sequence diagram. */
@RestController
@RequestMapping("/api/projects/{projectId}/flows")
public class FlowController {

    private final FlowService flows;

    public FlowController(FlowService flows) {
        this.flows = flows;
    }

    @GetMapping
    public List<FlowView> list(@PathVariable UUID projectId) {
        return flows.list(projectId);
    }

    @GetMapping("/{id}")
    public FlowView get(@PathVariable UUID projectId, @PathVariable UUID id) {
        return flows.get(projectId, id);
    }

    @PostMapping
    public ResponseEntity<FlowView> create(@PathVariable UUID projectId, @RequestBody FlowRequest request) {
        return ResponseEntity.status(201).body(flows.create(projectId, request));
    }

    /** A flow with every API linked to the capability or below it. */
    @PostMapping("/from-capability")
    public ResponseEntity<FlowView> fromCapability(@PathVariable UUID projectId, @RequestBody FromCapability request) {
        return ResponseEntity.status(201).body(flows.fromCapability(projectId, request));
    }

    @PutMapping("/{id}")
    public FlowView update(@PathVariable UUID projectId, @PathVariable UUID id, @RequestBody FlowRequest request) {
        return flows.update(projectId, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID projectId, @PathVariable UUID id) {
        flows.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }
}
