package dev.specbuilder.library;

import dev.specbuilder.domain.Project;
import dev.specbuilder.library.Library.CopyResult;
import dev.specbuilder.repository.ProjectRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Makes the shared library on the first start that doesn't have one, and moves every project's inventories into
 * it: objects, field-inventory entries and error codes. The same item in several projects becomes one library
 * item; different items with the same name are kept apart under numbered names. Projects keep their own copies,
 * linked to the library items. What happened is written in the library's description.
 * Runs after the sample project is added.
 */
@Component
@Order(2)
public class LibraryInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LibraryInitializer.class);

    private final LibraryService library;
    private final ProjectRepository projects;

    public LibraryInitializer(LibraryService library, ProjectRepository projects) {
        this.library = library;
        this.projects = projects;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (library.exists()) {
            return;
        }
        library.library();
        List<String> lines = new ArrayList<>();
        int created = 0;
        int merged = 0;
        for (Project p : projects.findByLibraryFalseAndDraftFalseOrderByNameAsc()) {
            try {
                CopyResult r = library.publish(p.getId(), library.everything(p.getId()));
                created += r.created().size() + r.renamed().size();
                merged += r.reused().size();
                r.renamed().forEach(n -> lines.add(p.getName() + ": " + n));
            } catch (RuntimeException e) {
                lines.add(p.getName() + ": not moved (" + e.getMessage() + ")");
                log.warn("Could not move the inventories of '{}' into the shared library", p.getName(), e);
            }
        }
        String note = "Fields, objects and error codes shared by every project."
                + (created + merged == 0 ? "" : " Made from the projects' inventories: " + created + " items, "
                + merged + " found in more than one project and merged." + (lines.isEmpty() ? "" : " " + String.join("; ", lines) + "."));
        library.setNote(note.length() > 4000 ? note.substring(0, 3997) + "…" : note);
        log.info("Made the shared library: {}", note);
    }
}
