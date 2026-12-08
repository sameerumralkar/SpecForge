package dev.specbuilder.api;

import dev.specbuilder.service.CodeLibraryService;
import dev.specbuilder.service.CodeLibraryService.LibrariesRequest;
import dev.specbuilder.service.CodeLibraryService.LibrariesView;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** The libraries of the generated code: what the design needs, and what the project adds. */
@RestController
@RequestMapping("/api/projects/{projectId}/code-libraries")
public class CodeLibraryController {

    private final CodeLibraryService libraries;

    public CodeLibraryController(CodeLibraryService libraries) {
        this.libraries = libraries;
    }

    @GetMapping
    public LibrariesView get(@PathVariable UUID projectId) {
        return libraries.view(projectId);
    }

    @PutMapping
    public LibrariesView set(@PathVariable UUID projectId, @RequestBody LibrariesRequest request) {
        return libraries.set(projectId, request);
    }
}
