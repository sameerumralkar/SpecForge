package dev.specbuilder.api;

import dev.specbuilder.api.dto.ProjectRequest;
import dev.specbuilder.api.dto.ProjectView;
import dev.specbuilder.seed.SampleProjects;
import dev.specbuilder.service.ProjectService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projects;
    private final SampleProjects samples;

    private final dev.specbuilder.changes.ChangeService changes;

    private dev.specbuilder.versions.VersionService versions;

    @org.springframework.beans.factory.annotation.Autowired
    void setVersions(dev.specbuilder.versions.VersionService versions) {
        this.versions = versions;
    }

    /** A project that went live at once (no approval) starts at version 1 of everything. */
    private ProjectView versioned(ProjectView p) {
        if (!p.draft()) versions.baseline(p.id(), null);
        return p;
    }

    public ProjectController(ProjectService projects, SampleProjects samples, dev.specbuilder.changes.ChangeService changes) {
        this.changes = changes;
        this.projects = projects;
        this.samples = samples;
    }

    @GetMapping
    public List<ProjectView> list() {
        return projects.list();
    }

    @GetMapping("/{id}")
    public ProjectView get(@PathVariable UUID id) {
        return projects.get(id);
    }

    @PostMapping
    public ResponseEntity<ProjectView> create(@RequestBody ProjectRequest request) {
        ProjectView created = versioned(changes.adoptIfNeeded(projects.create(request)));
        return ResponseEntity.created(URI.create("/api/projects/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public ProjectView update(@PathVariable UUID id, @RequestBody ProjectRequest request) {
        return projects.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        projects.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** Creates a fresh copy of the "Order Service" sample project. */
    @PostMapping("/samples/order-service")
    public ResponseEntity<ProjectView> createSample() {
        ProjectView created = versioned(changes.adoptIfNeeded(samples.createOrderService()));
        return ResponseEntity.created(URI.create("/api/projects/" + created.id())).body(created);
    }
}
