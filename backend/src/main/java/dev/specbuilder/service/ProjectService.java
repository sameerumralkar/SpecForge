package dev.specbuilder.service;

import dev.specbuilder.domain.DtoStyle;

import dev.specbuilder.api.dto.ProjectRequest;
import dev.specbuilder.api.dto.ProjectView;
import dev.specbuilder.domain.ImplementationStyle;
import dev.specbuilder.domain.Payload;
import dev.specbuilder.domain.Project;
import dev.specbuilder.repository.EndpointRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.repository.ProjectRepository;
import dev.specbuilder.validation.*;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@Transactional
public class ProjectService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ProjectService.class);

    private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z][0-9A-Za-z.+_-]*");

    private final ProjectRepository projects;
    private final PayloadRepository payloads;
    private final EndpointRepository endpoints;
    private final EntityManager em;
    private final dev.specbuilder.changes.ChangeRequestRepository changes;

    public ProjectService(ProjectRepository projects, PayloadRepository payloads, EndpointRepository endpoints, EntityManager em,
                          dev.specbuilder.changes.ChangeRequestRepository changes) {
        this.changes = changes;
        this.projects = projects;
        this.payloads = payloads;
        this.endpoints = endpoints;
        this.em = em;
    }

    @Transactional(readOnly = true)
    public List<ProjectView> list() {
        return projects.findByLibraryFalseAndDraftFalseOrderByNameAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public ProjectView get(UUID id) {
        return view(require(id));
    }

    public ProjectView create(ProjectRequest request) {
        Project project = new Project();
        apply(project, request, true);
        projects.save(project);
        log.info("Project '{}' created ({})", project.getName(), project.getId());
        return view(project);
    }

    public ProjectView update(UUID id, ProjectRequest request) {
        Project project = require(id);
        if (project.isLibrary() || isLibraryDraft(project)) {
            throw ValidationErrors.single("name", "the shared library's settings can't be changed");
        }
        apply(project, request, false);
        project.touch();
        return view(project);
    }

    /** Deletes the project and everything in it. */
    public void delete(UUID id) {
        Project doomed = require(id);
        if (doomed.isLibrary()) {
            throw ValidationErrors.single("id", "the shared library can't be deleted; delete its items instead");
        }
        log.info("Project '{}' ({}) deleted{}", doomed.getName(), id, doomed.isDraft() ? " (a working copy)" : "");
        em.flush();
        // Clear payload-to-payload references first so the cascading delete never trips over them.
        String inProject = "(select id from payload where project_id = :id)";
        em.createNativeQuery("update payload_field set ref_payload_id = null where payload_id in " + inProject)
                .setParameter("id", id).executeUpdate();
        em.createNativeQuery("update endpoint_response set payload_id = null where endpoint_id in (select id from endpoint where project_id = :id)")
                .setParameter("id", id).executeUpdate();
        em.createNativeQuery("update endpoint set request_payload_id = null, message_payload_id = null where project_id = :id")
                .setParameter("id", id).executeUpdate();
        em.createNativeQuery("delete from project where id = :id").setParameter("id", id).executeUpdate();
        em.clear();
    }

    /**
     * Empties a project, keeping the project itself (its id, settings and saved snapshots): its payloads, endpoints and
     * their rules, error codes, field inventory, capabilities and capability imports. Used to replace a live project's
     * content with an approved working copy.
     */
    public void clearContent(UUID id) {
        em.flush();
        String inProject = "(select id from payload where project_id = :id)";
        em.createNativeQuery("update payload_field set ref_payload_id = null where payload_id in " + inProject)
                .setParameter("id", id).executeUpdate();
        em.createNativeQuery("update endpoint_response set payload_id = null where endpoint_id in (select id from endpoint where project_id = :id)")
                .setParameter("id", id).executeUpdate();
        em.createNativeQuery("update endpoint set request_payload_id = null, message_payload_id = null where project_id = :id")
                .setParameter("id", id).executeUpdate();
        em.createNativeQuery("update field_definition set ref_payload_id = null where project_id = :id").setParameter("id", id).executeUpdate();
        for (String table : java.util.List.of("capability_import", "capability", "flow", "db_view", "db_table", "endpoint", "field_definition", "payload", "error_code")) {
            em.createNativeQuery("delete from " + table + " where project_id = :id").setParameter("id", id).executeUpdate();
        }
        em.createNativeQuery("update project set capability_levels = null where id = :id").setParameter("id", id).executeUpdate();
        em.clear();
    }

    /** A working copy of the shared library. */
    public boolean isLibraryDraft(Project project) {
        return project.isDraft() && project.getDraftOf() != null
                && projects.findById(project.getDraftOf()).map(Project::isLibrary).orElse(false);
    }

    public Project require(UUID id) {
        return projects.findById(id).orElseThrow(() -> new NotFoundException("Project", id));
    }

    private void apply(Project project, ProjectRequest request, boolean isNew) {
        ValidationErrors errors = new ValidationErrors();
        String name = ValidationErrors.trimToNull(request.name());
        if (name == null) {
            errors.add("name", "is required");
        } else {
            errors.maxLength("name", name, 100);
            // Names are unique among live projects; a working copy may keep (or take back) its own project's name.
            List<UUID> except = new java.util.ArrayList<>(List.of(new UUID(0, 0)));
            if (!isNew) except.add(project.getId());
            if (project.getDraftOf() != null) except.add(project.getDraftOf());
            boolean taken = projects.liveNameTaken(name, except);
            if (taken) {
                errors.add("name", "another project is already called '" + name + "'");
            }
        }
        String basePackage = ValidationErrors.trimToNull(request.basePackage());
        String packageError = IdentifierRules.checkPackageName(basePackage);
        if (packageError != null) {
            errors.add("basePackage", packageError);
        } else {
            errors.maxLength("basePackage", basePackage, 255);
        }
        String version = ValidationErrors.trimToNull(request.version());
        if (version == null) {
            errors.add("version", "is required");
        } else if (!VERSION.matcher(version).matches()) {
            errors.add("version", "use a Maven version such as 1.0.0 or 1.0.0-SNAPSHOT");
        } else {
            errors.maxLength("version", version, 50);
        }
        errors.maxLength("description", request.description(), 4000);

        // The generated value classes. Left out on a change, they stay as they are.
        boolean keep = !isNew;
        String dtoSuffix = request.dtoSuffix() == null && keep ? project.getDtoSuffix() : ValidationErrors.trimToNull(request.dtoSuffix());
        if (dtoSuffix != null && !DTO_SUFFIX.matcher(dtoSuffix).matches()) {
            errors.add("dtoSuffix", "use letters and digits, starting with a letter, at most 30 (e.g. VO or Dto)");
        }
        String dtoPackage = request.dtoPackage() == null && keep ? project.getDtoPackage() : ValidationErrors.trimToNull(request.dtoPackage());
        if (dtoPackage != null) {
            String problem = IdentifierRules.checkPackageName(dtoPackage);
            if (problem != null) {
                errors.add("dtoPackage", problem);
            } else {
                errors.maxLength("dtoPackage", dtoPackage, 60);
            }
        }

        boolean allowCycles = Boolean.TRUE.equals(request.allowCircularReferences());
        if (!isNew && !allowCycles && project.isAllowCircularReferences()) {
            List<Payload> all = payloads.findByProjectId(project.getId());
            new PayloadGraph(PayloadGraphs.edges(all)).anyCycle().ifPresent(cycle -> {
                Map<UUID, String> names = all.stream().collect(Collectors.toMap(Payload::getId, Payload::getName));
                errors.add("allowCircularReferences", "these payloads still refer to each other in a circle: "
                        + PayloadGraphs.describe(cycle, names) + ". Remove the cycle first.");
            });
        }
        errors.throwIfAny();

        project.setName(name);
        project.setBasePackage(basePackage);
        project.setVersion(version);
        project.setDescription(ValidationErrors.trimToNull(request.description()));
        project.setDefaultImplementationStyle(request.defaultImplementationStyle() == null
                ? ImplementationStyle.IMPLEMENTATION_CLASS : request.defaultImplementationStyle());
        project.setAllowCircularReferences(allowCycles);
        project.setDtoSuffix(dtoSuffix);
        project.setDtoPackage(dtoPackage == null || dtoPackage.equals("dto") ? null : dtoPackage);
        if (request.dtoStyle() != null || isNew) {
            project.setDtoStyle(request.dtoStyle() == null ? DtoStyle.CLASS : request.dtoStyle());
        }
    }

    /** A class-name suffix: letters and digits, starting with a letter. */
    private static final java.util.regex.Pattern DTO_SUFFIX = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z0-9]{0,29}");

    private ProjectView view(Project p) {
        ProjectView view = Views.project(p, payloads.countByProjectId(p.getId()), endpoints.countByProjectId(p.getId()));
        var open = changes.openFor(p.getId()).map(c -> new ProjectView.OpenChange(c.getId(), c.getKind().name(), c.getStatus().name(),
                c.getMaker(), c.getTitle(), c.getDraftId(), c.getProjectId(), c.isLibrary())).orElse(null);
        return view.withChange(p.isDraft(), p.getDraftOf(), open);
    }
}
