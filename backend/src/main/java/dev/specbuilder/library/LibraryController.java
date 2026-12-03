package dev.specbuilder.library;

import dev.specbuilder.library.Library.CopyResult;
import dev.specbuilder.library.Library.LibraryView;
import dev.specbuilder.library.Library.Selection;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The shared library. Its items are read and edited with the usual project APIs, on the library's project id
 * ({@code GET /api/library} gives it); these add the library's uses and the copying in and out.
 */
@RestController
public class LibraryController {

    private final LibraryService library;
    private final dev.specbuilder.changes.ChangeService changes;

    public LibraryController(LibraryService library, dev.specbuilder.changes.ChangeService changes) {
        this.library = library;
        this.changes = changes;
    }

    @GetMapping("/api/library")
    public LibraryView view() {
        return library.view();
    }

    /** Copies library items into the project (an object brings the objects it holds and its error codes). */
    @PostMapping("/api/projects/{projectId}/library/use")
    public CopyResult use(@PathVariable UUID projectId, @RequestBody Selection selection) {
        return library.use(projectId, selection);
    }

    /** Adds the project's items to the library. */
    @PostMapping("/api/projects/{projectId}/library/publish")
    public CopyResult publish(@PathVariable UUID projectId, @RequestBody Selection selection) {
        // With approval, into the maker's working copy of the library.
        return library.publish(projectId, selection, changes.libraryTarget());
    }
}
