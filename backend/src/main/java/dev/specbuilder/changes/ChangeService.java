package dev.specbuilder.changes;

import dev.specbuilder.api.dto.ProjectView;
import dev.specbuilder.changes.ChangeRequest.Kind;
import dev.specbuilder.changes.ChangeRequest.Status;
import dev.specbuilder.domain.ErrorCode;
import dev.specbuilder.domain.FieldDefinition;
import dev.specbuilder.domain.Payload;
import dev.specbuilder.domain.Project;
import dev.specbuilder.importexport.ProjectExport;
import dev.specbuilder.importexport.ProjectImportExportService;
import dev.specbuilder.library.LibraryService;
import dev.specbuilder.repository.ErrorCodeRepository;
import dev.specbuilder.repository.FieldDefinitionRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.repository.ProjectRepository;
import dev.specbuilder.security.Access;
import dev.specbuilder.security.AuditService;
import dev.specbuilder.security.Feature;
import dev.specbuilder.service.ProjectService;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

/**
 * Four-eyes approval. A maker starts a change on a live project, which copies it into a working copy; they edit the copy
 * with the usual pages, and submit it. A checker (never the maker) sees what changes, item by item, and approves it,
 * which replaces the live project's content with the copy's (in place: the project keeps its id, links and snapshots),
 * or rejects it with a comment, after which the maker can rework and resubmit. A new project starts as a working copy
 * and goes live when approved; deleting a project is a change too. The shared library works the same way.
 */
@Service
@Transactional
public class ChangeService {

    private static final Set<String> OUTPUT_PATHS = new java.util.concurrent.CopyOnWriteArraySet<>(List.of("/generations"));

    /**
     * For editions: calls to {@code /api/projects/{id}<pathPrefix>...} produce output rather than change the design
     * (e.g. "/bitbucket"), so they are allowed on live projects without a change.
     */
    public static void allowOnLiveProjects(String pathPrefix) {
        OUTPUT_PATHS.add(pathPrefix);
    }

    public record ChangeView(UUID id, Kind kind, Status status, UUID projectId, UUID draftId, String projectName, boolean library,
                             String title, String description, String maker, Instant createdAt, Instant submittedAt, String checker,
                             Instant decidedAt, String decisionComment, boolean mine, boolean canEdit, boolean canApprove,
                             boolean stale, ProjectDiff.Summary summary, List<ProjectDiff.Item> items) {
    }

    public record StartRequest(UUID projectId, Kind kind, String title, String description) {
    }

    public record TextRequest(String title, String description, String comment) {
    }

    private final ChangeRequestRepository changes;
    private final ProjectRepository projects;
    private final ProjectService projectService;
    private final ProjectImportExportService importExport;
    private final LibraryService library;
    private final PayloadRepository payloads;
    private final FieldDefinitionRepository fields;
    private final ErrorCodeRepository codes;
    private final Access access;
    private final AuditService audit;
    private final EntityManager em;
    private dev.specbuilder.versions.VersionService versions;

    @org.springframework.beans.factory.annotation.Autowired
    void setVersions(@org.springframework.context.annotation.Lazy dev.specbuilder.versions.VersionService versions) {
        this.versions = versions;
    }

    public ChangeService(ChangeRequestRepository changes, ProjectRepository projects, ProjectService projectService,
                         ProjectImportExportService importExport, LibraryService library, PayloadRepository payloads,
                         FieldDefinitionRepository fields, ErrorCodeRepository codes, Access access, AuditService audit, EntityManager em) {
        this.changes = changes;
        this.projects = projects;
        this.projectService = projectService;
        this.importExport = importExport;
        this.library = library;
        this.payloads = payloads;
        this.fields = fields;
        this.codes = codes;
        this.access = access;
        this.audit = audit;
        this.em = em;
    }

    // ================================================================== reading

    @Transactional(readOnly = true)
    public List<ChangeView> list(String scope) {
        List<ChangeRequest> all = "all".equalsIgnoreCase(scope) ? changes.findAllByOrderByCreatedAtDesc()
                : changes.findByStatusInOrderByCreatedAtDesc(ChangeRequestRepository.OPEN);
        return all.stream().map(c -> view(c, false)).toList();
    }

    @Transactional(readOnly = true)
    public ChangeView get(UUID id) {
        return view(require(id), true);
    }

    // ================================================================== the maker

    /** Starts a change on a live project: UPDATE (a working copy to edit) or DELETE (asks for the project to go). */
    public ChangeView start(StartRequest request) {
        if (request == null || request.projectId() == null) throw ValidationErrors.single("projectId", "is required");
        Project live = projectService.require(request.projectId());
        if (live.isDraft()) throw ValidationErrors.single("projectId", "this is already a working copy");
        Kind kind = request.kind() == null ? Kind.UPDATE : request.kind();
        if (kind == Kind.CREATE) throw ValidationErrors.single("kind", "a new project is made with New project or Import");
        if (kind == Kind.DELETE && live.isLibrary()) throw ValidationErrors.single("kind", "the shared library can't be deleted");
        changes.openFor(live.getId()).ifPresent(open -> {
            throw new ChangeConflict("CHANGE_OPEN", open.getMaker() + " already has a change open on " + live.getName()
                    + (open.getTitle() == null ? "" : " (\"" + open.getTitle() + "\")") + ": it must be approved or cancelled first.",
                    live.getId(), open.getId());
        });
        ChangeRequest c = new ChangeRequest();
        c.setKind(kind);
        c.setProjectId(live.getId());
        c.setProjectName(live.getName());
        c.setLibrary(live.isLibrary());
        c.setMaker(access.username());
        c.setTitle(text(request.title(), 200, "title"));
        c.setDescription(text(request.description(), 4000, "description"));
        ProjectExport liveData = importExport.export(live.getId());
        c.setBaseHash(hash(liveData));
        if (kind == Kind.UPDATE) {
            c.setDraftId(copyAsDraft(live, liveData));
        } else {
            if (c.getTitle() == null) c.setTitle("Delete " + live.getName());
            c.setStatus(Status.SUBMITTED);
            c.setSubmittedAt(Instant.now());
        }
        changes.save(c);
        audit.record(kind == Kind.DELETE ? "CHANGE_SUBMITTED" : "CHANGE_STARTED", live.getName(), kind + " " + c.getId());
        return view(c, false);
    }

    /** A project a maker just made (new, imported or the sample) becomes a working copy waiting for approval. */
    public ProjectView adoptIfNeeded(ProjectView created) {
        if (!access.needsApproval()) return created;
        Project p = projectService.require(created.id());
        p.setDraft(true);
        p.setDraftOf(null);
        ChangeRequest c = new ChangeRequest();
        c.setKind(Kind.CREATE);
        c.setDraftId(p.getId());
        c.setProjectName(p.getName());
        c.setMaker(access.username());
        c.setTitle("New project " + p.getName());
        changes.save(c);
        em.flush();
        audit.record("CHANGE_STARTED", p.getName(), "CREATE " + c.getId());
        return projectService.get(p.getId());
    }

    /**
     * Where items published to the shared library go: the library itself when changes needn't be approved, otherwise the
     * maker's own working copy of the library (started if they have none).
     */
    public UUID libraryTarget() {
        Project lib = library.library();
        if (!access.needsApproval()) return lib.getId();
        Optional<ChangeRequest> open = changes.openFor(lib.getId());
        if (open.isPresent()) {
            ChangeRequest c = open.get();
            if (!c.getMaker().equalsIgnoreCase(access.username())) {
                throw new ChangeConflict("CHANGE_OPEN", c.getMaker() + " has a change open on the shared library: it must be approved or "
                        + "cancelled before you can add to it.", lib.getId(), c.getId());
            }
            if (!c.getStatus().editable()) {
                throw new ChangeConflict("SUBMITTED", "Your change to the shared library is waiting for approval: withdraw it to add more.",
                        lib.getId(), c.getId());
            }
            return c.getDraftId();
        }
        return start(new StartRequest(lib.getId(), Kind.UPDATE, "Add items to the shared library", null)).draftId();
    }

    public ChangeView update(UUID id, TextRequest request) {
        ChangeRequest c = mine(require(id));
        if (!c.getStatus().open()) throw state("This change is closed.", c);
        c.setTitle(text(request.title(), 200, "title"));
        c.setDescription(text(request.description(), 4000, "description"));
        return view(c, false);
    }

    public ChangeView submit(UUID id, TextRequest request) {
        ChangeRequest c = mine(require(id));
        if (!c.getStatus().editable()) throw state("Only a change being worked on can be submitted.", c);
        if (request != null) {
            if (request.title() != null) c.setTitle(text(request.title(), 200, "title"));
            if (request.description() != null) c.setDescription(text(request.description(), 4000, "description"));
        }
        if (c.getKind() == Kind.UPDATE && diff(c).items().isEmpty()) {
            throw ValidationErrors.single("draft", "nothing has changed yet: edit the working copy first");
        }
        if (c.getTitle() == null) c.setTitle((c.getKind() == Kind.CREATE ? "New project " : "Change to ") + name(c));
        c.setProjectName(name(c));
        c.setStatus(Status.SUBMITTED);
        c.setSubmittedAt(Instant.now());
        audit.record("CHANGE_SUBMITTED", c.getProjectName(), c.getKind() + " " + c.getId() + ": " + c.getTitle());
        return view(c, false);
    }

    /** Takes a submitted change back, to keep working on it. */
    public ChangeView withdraw(UUID id) {
        ChangeRequest c = mine(require(id));
        if (c.getStatus() != Status.SUBMITTED || c.getKind() == Kind.DELETE) throw state("Only a submitted change can be withdrawn.", c);
        c.setStatus(Status.DRAFT);
        audit.record("CHANGE_WITHDRAWN", c.getProjectName(), c.getId().toString());
        return view(c, false);
    }

    /** Drops a change and its working copy. The maker can; so can someone who manages users (for people who left). */
    public ChangeView cancel(UUID id) {
        ChangeRequest c = require(id);
        if (!isMaker(c) && !access.can(Feature.USER_ADMIN)) throw notYours(c);
        if (!c.getStatus().open()) throw state("This change is already closed.", c);
        UUID draft = c.getDraftId();
        c.setStatus(Status.CANCELLED);
        c.setDecidedAt(Instant.now());
        c.setDraftId(null);
        changes.saveAndFlush(c);
        if (draft != null) discardDraft(draft);
        audit.record("CHANGE_CANCELLED", c.getProjectName(), c.getId().toString());
        return view(require(id), false);
    }

    // ================================================================== the checker

    public ChangeView approve(UUID id, TextRequest request) {
        ChangeRequest c = require(id);
        checkCanDecide(c);
        ProjectDiff.Diff diff;
        UUID liveId = c.getProjectId();
        switch (c.getKind()) {
            case CREATE -> {
                Project draft = projectService.require(c.getDraftId());
                if (projects.liveNameTaken(draft.getName(), List.of(draft.getId()))) {
                    throw new ChangeConflict("NAME_TAKEN", "Another project is now called " + draft.getName()
                            + ": the maker must rename the new project before it can be approved.", null, c.getId());
                }
                diff = ProjectDiff.between(null, importExport.export(draft.getId()));
                draft.setDraft(false);
                liveId = draft.getId();
            }
            case DELETE -> {
                checkNotStale(c);
                diff = ProjectDiff.between(importExport.export(liveId), null);
                projectService.delete(liveId);
            }
            default -> {
                checkNotStale(c);
                diff = applyUpdate(c);
            }
        }
        // The items it touched get their next version, credited to the maker.
        diff = new ProjectDiff.Diff(versions.annotate(c.getKind() == Kind.CREATE ? null : c.getProjectId(), diff.items()), diff.summary());
        if (c.getKind() != Kind.DELETE) {
            em.flush();
            versions.record(liveId, c.getMaker(), c.getId(), (c.getTitle() == null ? "" : c.getTitle()) + " (approved by " + access.username() + ")");
        }
        ChangeRequest done = require(id);
        done.setStatus(Status.APPROVED);
        done.setChecker(access.username());
        done.setDecidedAt(Instant.now());
        done.setDecisionComment(text(request == null ? null : request.comment(), 4000, "comment"));
        done.setProjectId(c.getKind() == Kind.DELETE ? null : liveId);
        done.setDraftId(null);
        done.setDiffJson(ProjectDiff.JSON.writeValueAsString(diff));
        audit.record("CHANGE_APPROVED", done.getProjectName(), done.getKind() + " " + done.getId() + " by " + done.getMaker()
                + " (" + diff.summary().added() + " added, " + diff.summary().changed() + " changed, " + diff.summary().removed() + " removed)");
        return view(done, true);
    }

    public ChangeView reject(UUID id, TextRequest request) {
        ChangeRequest c = require(id);
        checkCanDecide(c);
        String comment = text(request == null ? null : request.comment(), 4000, "comment");
        if (comment == null) throw ValidationErrors.single("comment", "say why, so the maker knows what to change");
        c.setStatus(Status.REJECTED);
        c.setChecker(access.username());
        c.setDecidedAt(Instant.now());
        c.setDecisionComment(comment);
        audit.record("CHANGE_REJECTED", c.getProjectName(), c.getId() + ": " + comment);
        return view(c, false);
    }

    // ================================================================== guarding live projects

    /**
     * Called before any change to a project through the API. With approval on: a live project changes only through an
     * approved change (unless the person may edit directly); a working copy only by its maker, while it is being worked on.
     */
    @Transactional(readOnly = true)
    public void checkWrite(UUID projectId, String method, String rest) {
        if (!access.properties().approvalOn()) return;
        Project p = projects.findById(projectId).orElse(null);
        if (p == null) return;
        boolean deleting = "DELETE".equalsIgnoreCase(method) && (rest == null || rest.isEmpty() || rest.equals("/"));
        if (p.isDraft()) {
            ChangeRequest c = changes.openFor(p.getId()).orElseThrow(() ->
                    new ChangeConflict("STATE", "This working copy's change is closed.", p.getId(), null));
            if (deleting) throw state("To drop a working copy, cancel its change.", c);
            if (!isMaker(c)) throw notYours(c);
            if (!c.getStatus().editable()) {
                throw new ChangeConflict("SUBMITTED", "This change is waiting for approval: withdraw it to make more changes.",
                        c.getProjectId(), c.getId());
            }
            return;
        }
        // Output, not design (a saved snapshot, an edition's pushes): allowed on live projects.
        if (rest != null && OUTPUT_PATHS.stream().anyMatch(rest::startsWith)) return;
        if (access.can(Feature.DIRECT_EDIT)) return;
        UUID open = changes.openFor(p.getId()).map(ChangeRequest::getId).orElse(null);
        throw new ChangeConflict("LIVE_PROJECT", deleting
                ? p.getName() + " is live: deleting it needs approval. Ask for it to be deleted with a change."
                : p.getName() + " is live: changes to it need approval. Start a change to edit a working copy.", p.getId(), open);
    }

    // ================================================================== applying

    private ProjectDiff.Diff applyUpdate(ChangeRequest c) {
        Project live = projectService.require(c.getProjectId());
        Project draft = projectService.require(c.getDraftId());
        boolean lib = live.isLibrary();
        ProjectExport liveData = importExport.export(live.getId());
        ProjectExport draftData = importExport.export(draft.getId());
        if (!lib && projects.liveNameTaken(draftData.project().name(), List.of(live.getId()))) {
            throw new ChangeConflict("NAME_TAKEN", "Another project is now called " + draftData.project().name()
                    + ": the maker must choose another name.", live.getId(), c.getId());
        }
        ProjectDiff.Diff diff = ProjectDiff.between(liveData, draftData);
        UUID liveId = live.getId(), draftId = draft.getId();
        Items before = items(liveId), copy = items(draftId);
        Items copyLinks = libraryLinks(draftId);

        projectService.clearContent(liveId);
        importExport.loadInto(liveId, draftData, !lib);
        em.flush();
        Items after = items(liveId);

        // The live items keep the copy's links to the library ...
        setLinks(after, copyLinks);
        // ... and whatever pointed at the old live items, or at the copy's, now points at the new ones (the library's
        // items are what projects link to).
        remap("payload", before.payloads(), copy.payloads(), after.payloads());
        remap("field_definition", before.fields(), copy.fields(), after.fields());
        remap("error_code", before.codes(), copy.codes(), after.codes());
        em.flush();
        em.clear();
        discardDraft(draftId);
        projectService.require(liveId).touch();
        return diff;
    }

    /** Items of a project by name (payloads and fields) or code, ignoring case. */
    private record Items(Map<String, UUID> payloads, Map<String, UUID> fields, Map<String, UUID> codes) {
    }

    private Items items(UUID projectId) {
        return new Items(byName(payloads.findByProjectId(projectId), Payload::getName, Payload::getId),
                byName(fields.findByProjectId(projectId), d -> d.getField().getName(), FieldDefinition::getId),
                byName(codes.findByProjectId(projectId), ErrorCode::getCode, ErrorCode::getId));
    }

    /** The library items a project's items are copies of, by item name. */
    private Items libraryLinks(UUID projectId) {
        return new Items(byName(payloads.findByProjectId(projectId), Payload::getName, Payload::getLibraryId),
                byName(fields.findByProjectId(projectId), d -> d.getField().getName(), FieldDefinition::getLibraryId),
                byName(codes.findByProjectId(projectId), ErrorCode::getCode, ErrorCode::getLibraryId));
    }

    private static <T> Map<String, UUID> byName(List<T> list, Function<T, String> name, Function<T, UUID> value) {
        Map<String, UUID> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (T t : list) {
            UUID v = value.apply(t);
            if (v != null) out.put(name.apply(t), v);
        }
        return out;
    }

    private void setLinks(Items target, Items links) {
        setLinks("payload", target.payloads(), links.payloads());
        setLinks("field_definition", target.fields(), links.fields());
        setLinks("error_code", target.codes(), links.codes());
    }

    private void setLinks(String table, Map<String, UUID> target, Map<String, UUID> links) {
        links.forEach((name, libraryId) -> {
            UUID id = target.get(name);
            if (id != null) {
                em.createNativeQuery("update " + table + " set library_id = :lib where id = :id")
                        .setParameter("lib", libraryId).setParameter("id", id).executeUpdate();
            }
        });
    }

    /** Links to an old item (or the working copy's) move to the new item of the same name; links to removed items go. */
    private void remap(String table, Map<String, UUID> before, Map<String, UUID> copy, Map<String, UUID> after) {
        Map<UUID, UUID> moves = new HashMap<>();
        before.forEach((name, id) -> moves.put(id, after.get(name)));
        copy.forEach((name, id) -> moves.put(id, after.get(name)));
        moves.forEach((from, to) -> {
            if (from.equals(to)) return;
            em.createNativeQuery("update " + table + " set library_id = :to where library_id = :from")
                    .setParameter("to", to).setParameter("from", from).executeUpdate();
        });
    }

    /** Deletes a working copy; links to its items (from projects that used a library copy's items) are dropped. */
    private void discardDraft(UUID draftId) {
        em.flush();
        Items items = items(draftId);
        unlink("payload", items.payloads().values());
        unlink("field_definition", items.fields().values());
        unlink("error_code", items.codes().values());
        projectService.delete(draftId);
    }

    private void unlink(String table, Collection<UUID> ids) {
        if (ids.isEmpty()) return;
        em.createNativeQuery("update " + table + " set library_id = null where library_id in (:ids)")
                .setParameter("ids", ids).executeUpdate();
    }

    /** A copy of a live project, as a working copy: same name, same content, same links to the library. */
    private UUID copyAsDraft(Project live, ProjectExport liveData) {
        String temporary = "~working copy " + UUID.randomUUID();
        UUID draftId = importExport.importProject(liveData, temporary).id();
        Project draft = projectService.require(draftId);
        draft.setDraft(true);
        draft.setDraftOf(live.getId());
        draft.setName(live.getName());
        em.flush();
        setLinks(items(draftId), libraryLinks(live.getId()));
        return draftId;
    }

    // ================================================================== checks and views

    private void checkCanDecide(ChangeRequest c) {
        if (c.getStatus() != Status.SUBMITTED) throw state("Only a submitted change can be approved or rejected.", c);
        if (isMaker(c)) {
            throw new ChangeConflict("OWN_CHANGE", "You made this change: someone else must approve or reject it.", c.getProjectId(), c.getId());
        }
    }

    private void checkNotStale(ChangeRequest c) {
        if (stale(c)) {
            throw new ChangeConflict("STALE", c.getProjectName() + " was changed after this change started, so approving it would undo "
                    + "those changes. The maker should cancel it and start again.", c.getProjectId(), c.getId());
        }
    }

    private boolean stale(ChangeRequest c) {
        if (c.getKind() == Kind.CREATE || c.getBaseHash() == null || !c.getStatus().open() || c.getProjectId() == null) return false;
        return projects.findById(c.getProjectId()).map(p -> !hash(importExport.export(p.getId())).equals(c.getBaseHash())).orElse(true);
    }

    private ProjectDiff.Diff diff(ChangeRequest c) {
        if (c.getStatus() == Status.APPROVED && c.getDiffJson() != null) {
            return ProjectDiff.JSON.readValue(c.getDiffJson(), ProjectDiff.Diff.class);
        }
        if (!c.getStatus().open()) return ProjectDiff.Diff.of(List.of());
        ProjectExport before = c.getProjectId() == null || projects.findById(c.getProjectId()).isEmpty() ? null : importExport.export(c.getProjectId());
        ProjectExport after = c.getKind() == Kind.DELETE || c.getDraftId() == null ? null : importExport.export(c.getDraftId());
        ProjectDiff.Diff diff = ProjectDiff.between(before, after);
        return new ProjectDiff.Diff(versions.annotate(before == null ? null : c.getProjectId(), diff.items()), diff.summary());
    }

    private ChangeView view(ChangeRequest c, boolean withDiff) {
        boolean mine = isMaker(c);
        ProjectDiff.Diff diff = withDiff ? diff(c) : null;
        return new ChangeView(c.getId(), c.getKind(), c.getStatus(), c.getProjectId(), c.getDraftId(), name(c), c.isLibrary(), c.getTitle(),
                c.getDescription(), c.getMaker(), c.getCreatedAt(), c.getSubmittedAt(), c.getChecker(), c.getDecidedAt(), c.getDecisionComment(),
                mine, mine && c.getStatus().editable() && c.getKind() != Kind.DELETE,
                !mine && c.getStatus() == Status.SUBMITTED && access.can(Feature.CHANGE_APPROVE),
                withDiff && stale(c), diff == null ? null : diff.summary(), diff == null ? null : diff.items());
    }

    /** The project's name now (a maker may rename it in the working copy). */
    private String name(ChangeRequest c) {
        if (c.getStatus().open() && c.getDraftId() != null) {
            return projects.findById(c.getDraftId()).map(Project::getName).orElse(c.getProjectName());
        }
        return c.getProjectName();
    }

    private boolean isMaker(ChangeRequest c) {
        String me = access.username();
        return me != null && me.equalsIgnoreCase(c.getMaker());
    }

    private ChangeRequest mine(ChangeRequest c) {
        if (!isMaker(c)) throw notYours(c);
        return c;
    }

    private static ChangeConflict notYours(ChangeRequest c) {
        return new ChangeConflict("NOT_YOURS", "This is " + c.getMaker() + "'s change: only they can work on it.", c.getProjectId(), c.getId());
    }

    private static ChangeConflict state(String message, ChangeRequest c) {
        return new ChangeConflict("STATE", message, c.getProjectId(), c.getId());
    }

    private ChangeRequest require(UUID id) {
        return changes.findById(id).orElseThrow(() -> new NotFoundException("Change", id));
    }

    private static String text(String value, int max, String field) {
        String v = ValidationErrors.trimToNull(value);
        if (v != null && v.length() > max) throw ValidationErrors.single(field, "use at most " + max + " characters");
        return v;
    }

    static String hash(ProjectExport data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(ProjectDiff.JSON.writeValueAsString(data).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
