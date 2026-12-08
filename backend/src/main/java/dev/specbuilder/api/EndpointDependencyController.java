package dev.specbuilder.api;

import dev.specbuilder.service.EndpointDependencyService;
import dev.specbuilder.service.EndpointDependencyService.DependenciesView;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What an endpoint depends on, its bundle (the endpoint with everything it needs), and adding the responses it lacks. */
@RestController
public class EndpointDependencyController {

    private final EndpointDependencyService dependencies;

    public EndpointDependencyController(EndpointDependencyService dependencies) {
        this.dependencies = dependencies;
    }

    @GetMapping("/api/projects/{projectId}/endpoints/{endpointId}/dependencies")
    public DependenciesView get(@PathVariable UUID projectId, @PathVariable UUID endpointId) {
        return dependencies.dependencies(projectId, endpointId);
    }

    /** Adds a response for each status the endpoint's error codes answer with that it does not list yet. */
    @PostMapping("/api/projects/{projectId}/endpoints/{endpointId}/dependencies/error-responses")
    public Map<String, List<String>> addErrorResponses(@PathVariable UUID projectId, @PathVariable UUID endpointId) {
        return Map.of("added", dependencies.addErrorResponses(projectId, endpointId));
    }

    /** The endpoint's spec, schemas, dependency list and (with code=true) its own Maven project, as a zip. */
    @GetMapping("/api/projects/{projectId}/generate/endpoints/{endpointId}/bundle.zip")
    public ResponseEntity<byte[]> bundle(@PathVariable UUID projectId, @PathVariable UUID endpointId,
                                         @RequestParam(defaultValue = "true") boolean code) {
        byte[] zip = dependencies.bundle(projectId, endpointId, code);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(dependencies.bundleName(projectId, endpointId)).build().toString())
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(zip);
    }
}
