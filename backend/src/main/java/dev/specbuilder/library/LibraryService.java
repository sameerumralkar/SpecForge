package dev.specbuilder.library;

import dev.specbuilder.api.dto.ErrorCodeRequest;
import dev.specbuilder.api.dto.FieldDto;
import dev.specbuilder.api.dto.PayloadRequest;
import dev.specbuilder.domain.ErrorCode;
import dev.specbuilder.domain.FieldDefinition;
import dev.specbuilder.domain.ImplementationStyle;
import dev.specbuilder.domain.Payload;
import dev.specbuilder.domain.PayloadField;
import dev.specbuilder.domain.PayloadRole;
import dev.specbuilder.domain.Project;
import dev.specbuilder.library.Library.CopyResult;
import dev.specbuilder.library.Library.LibraryView;
import dev.specbuilder.library.Library.ProjectRef;
import dev.specbuilder.library.Library.Selection;
import dev.specbuilder.library.Library.Usage;
import dev.specbuilder.repository.ErrorCodeRepository;
import dev.specbuilder.repository.FieldDefinitionRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.repository.ProjectRepository;
import dev.specbuilder.service.ErrorCodeService;
import dev.specbuilder.service.FieldDefinitionService;
import dev.specbuilder.service.PayloadService;
import dev.specbuilder.service.ProjectService;
import dev.specbuilder.validation.Duplicates;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The shared library: one hidden project holding the field inventory, object inventory and error codes every
 * project can use. Projects use an item by copying it in ({@link #use}); an object brings the objects it holds
 * and the error codes its fields fail with. A project's own item can be added to the library ({@link #publish}).
 * Every copy remembers its library item, so the library can show where each item is used. Copying never changes
 * the item it copies from: a project's specs and code only change when the project itself does.
 */
@Service
@Transactional
public class LibraryService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LibraryService.class);

    public static final String NAME = "Shared library";

    private final ProjectRepository projects;
    private final ProjectService projectService;
    private final PayloadRepository payloads;
    private final FieldDefinitionRepository fieldDefinitions;
    private final ErrorCodeRepository errorCodes;
    private final PayloadService payloadService;
    private final FieldDefinitionService fieldService;
    private final ErrorCodeService codeService;

    public LibraryService(ProjectRepository projects, ProjectService projectService, PayloadRepository payloads,
                          FieldDefinitionRepository fieldDefinitions, ErrorCodeRepository errorCodes, PayloadService payloadService,
                          FieldDefinitionService fieldService, ErrorCodeService codeService) {
        this.projects = projects;
        this.projectService = projectService;
        this.payloads = payloads;
        this.fieldDefinitions = fieldDefinitions;
        this.errorCodes = errorCodes;
        this.payloadService = payloadService;
        this.fieldService = fieldService;
        this.codeService = codeService;
    }

    /** The library project, made on first use. */
    public Project library() {
        return projects.findFirstByLibraryTrue().orElseGet(() -> {
            Project p = new Project();
            p.setName(NAME);
            p.setBasePackage("com.example.library");
            p.setVersion("1.0.0");
            p.setDescription("Fields, objects and error codes shared by every project.");
            p.setDefaultImplementationStyle(ImplementationStyle.IMPLEMENTATION_CLASS);
            p.setAllowCircularReferences(true);
            p.setLibrary(true);
            return projects.save(p);
        });
    }

    public boolean exists() {
        return projects.findFirstByLibraryTrue().isPresent();
    }

    public LibraryView view() {
        Project lib = library();
        List<Payload> objects = payloads.findByProjectId(lib.getId());
        List<FieldDefinition> fields = fieldDefinitions.findByProjectId(lib.getId());
        List<ErrorCode> codes = errorCodes.findByProjectId(lib.getId());
        Set<UUID> ids = new HashSet<>();
        objects.forEach(o -> ids.add(o.getId()));
        fields.forEach(f -> ids.add(f.getId()));
        codes.forEach(c -> ids.add(c.getId()));

        Map<UUID, Map<UUID, ProjectRef>> usage = new HashMap<>();
        Stream.of(
                payloads.findByLibraryIdIn(ids).stream().map(p -> Map.entry(p.getLibraryId(), p.getProject())),
                fieldDefinitions.findByLibraryIdIn(ids).stream().map(d -> Map.entry(d.getLibraryId(), d.getProject())),
                errorCodes.findByLibraryIdIn(ids).stream().map(c -> Map.entry(c.getLibraryId(), c.getProject())))
                .flatMap(Function.identity())
                .filter(e -> !e.getValue().isLibrary() && !e.getValue().isDraft())
                .forEach(e -> usage.computeIfAbsent(e.getKey(), k -> new LinkedHashMap<>())
                        .putIfAbsent(e.getValue().getId(), new ProjectRef(e.getValue().getId(), e.getValue().getName())));
        List<Usage> uses = usage.entrySet().stream()
                .map(e -> new Usage(e.getKey(), e.getValue().values().stream()
                        .sorted(Comparator.comparing(ProjectRef::name, String.CASE_INSENSITIVE_ORDER)).toList()))
                .sorted(Comparator.comparing(u -> u.libraryId().toString()))
                .toList();
        return new LibraryView(lib.getId(), lib.getName(), objects.size(), fields.size(), codes.size(), uses, lib.getDescription());
    }

    /** Copies library items into a project; the copies remember their library item. */
    public CopyResult use(UUID projectId, Selection selection) {
        Project project = projectService.require(projectId);
        if (project.isLibrary()) {
            throw ValidationErrors.single("projectId", "choose a project to copy library items into");
        }
        return logged("Library items copied into '" + project.getName() + "'", copy(library(), project, selection, true));
    }

    /** Adds a project's own items to the library; the project's items are then linked to their library item. */
    public CopyResult publish(UUID projectId, Selection selection) {
        Project project = projectService.require(projectId);
        if (project.isLibrary()) {
            throw ValidationErrors.single("projectId", "these items are already in the library");
        }
        return logged("Items of '" + project.getName() + "' added to the library", copy(project, library(), selection, false));
    }

    /** Adds a project's items to {@code targetId}: the library, or (with four-eyes approval) a working copy of it. */
    public CopyResult publish(UUID projectId, Selection selection, UUID targetId) {
        Project project = projectService.require(projectId);
        Project target = projectService.require(targetId);
        if (project.isLibrary() || project.getId().equals(targetId)) {
            throw ValidationErrors.single("projectId", "these items are already in the library");
        }
        if (!target.isLibrary() && !projectService.isLibraryDraft(target)) {
            throw ValidationErrors.single("projectId", "items can only be added to the shared library");
        }
        return logged("Items of '" + project.getName() + "' added to the library", copy(project, target, selection, false));
    }

    private static CopyResult logged(String what, CopyResult r) {
        log.info("{}: {} created, {} reused, {} renamed", what, r.created().size(), r.reused().size(), r.renamed().size());
        return r;
    }

    /** Everything a project has in its inventories: its objects, its field inventory and its error codes. */
    public Selection everything(UUID projectId) {
        return new Selection(
                payloads.findByProjectId(projectId).stream().filter(p -> p.getRole() == PayloadRole.OBJECT).map(Payload::getId).toList(),
                fieldDefinitions.findByProjectId(projectId).stream().map(FieldDefinition::getId).toList(),
                errorCodes.findByProjectId(projectId).stream().map(ErrorCode::getId).toList());
    }

    public void setNote(String note) {
        library().setDescription(note);
    }

    // ---- Copying ----

    /**
     * Copies the selected items from one project to another. Error codes first (fields refer to them), then the
     * objects and every object they hold (created empty, then filled in, so objects can refer to each other in
     * any order), then the field-inventory entries. An item the target already has, with the same name (letter
     * case and separators aside) and the same content, is reused; a different one with that name makes the copy
     * take a numbered name. {@code linkCopies}: the copies point at the originals (using library items); otherwise
     * the originals point at the copies (adding to the library).
     */
    private CopyResult copy(Project from, Project to, Selection selection, boolean linkCopies) {
        List<String> created = new ArrayList<>();
        List<String> reused = new ArrayList<>();
        List<String> renamed = new ArrayList<>();

        Map<UUID, Payload> sourcePayloads = payloads.findByProjectId(from.getId()).stream()
                .collect(Collectors.toMap(Payload::getId, Function.identity()));
        Map<UUID, FieldDefinition> sourceFields = fieldDefinitions.findByProjectId(from.getId()).stream()
                .collect(Collectors.toMap(FieldDefinition::getId, Function.identity()));
        Map<UUID, ErrorCode> sourceCodes = errorCodes.findByProjectId(from.getId()).stream()
                .collect(Collectors.toMap(ErrorCode::getId, Function.identity()));

        // The objects, with every object they hold.
        LinkedHashSet<Payload> objects = new LinkedHashSet<>();
        Deque<UUID> todo = new ArrayDeque<>(selection.objects());
        while (!todo.isEmpty()) {
            Payload p = sourcePayloads.get(todo.poll());
            if (p == null) throw ValidationErrors.single("objectIds", "has an object that isn't in " + from.getName());
            if (objects.add(p)) {
                p.getFields().stream().map(PayloadField::getRefPayload).filter(Objects::nonNull).map(Payload::getId).forEach(todo::add);
            }
        }
        List<FieldDefinition> fields = new ArrayList<>();
        for (UUID id : selection.fields()) {
            FieldDefinition d = sourceFields.get(id);
            if (d == null) throw ValidationErrors.single("fieldIds", "has a field that isn't in " + from.getName());
            fields.add(d);
        }
        // The error codes: chosen ones, and every code the fields above fail with.
        LinkedHashSet<UUID> codeIds = new LinkedHashSet<>(selection.codes());
        objects.forEach(p -> p.getFields().forEach(f -> { codeIds.addAll(f.getErrorCodeIds()); codeIds.addAll(f.getConstraintErrorCodeIds().values()); }));
        fields.forEach(d -> { codeIds.addAll(d.getField().getErrorCodeIds()); codeIds.addAll(d.getField().getConstraintErrorCodeIds().values()); });

        // 1. Error codes
        Map<UUID, UUID> codeMap = new HashMap<>();
        List<ErrorCode> targetCodes = new ArrayList<>(errorCodes.findByProjectId(to.getId()));
        for (UUID id : codeIds) {
            ErrorCode c = sourceCodes.get(id);
            if (c == null) {
                if (selection.codes().contains(id)) throw ValidationErrors.single("errorCodeIds", "has a code that isn't in " + from.getName());
                continue;
            }
            ErrorCode match = targetCodes.stream().filter(t -> Duplicates.key(t.getCode()).equals(Duplicates.key(c.getCode()))).findFirst().orElse(null);
            if (match != null) {
                codeMap.put(c.getId(), match.getId());
                reused.add(c.getCode() + (Duplicates.text(match.getMessage()).equals(Duplicates.text(c.getMessage()))
                        ? "" : " (kept the " + match.getCode() + " already there, whose message differs)"));
                link(c, match, linkCopies);
                continue;
            }
            UUID copyId = codeService.create(to.getId(), new ErrorCodeRequest(c.getCode(), c.getMessage(), c.getHttpStatus(),
                    c.getCategory(), c.getDescription(), c.getTranslations()), true).id();
            ErrorCode copy = errorCodes.findById(copyId).orElseThrow();
            targetCodes.add(copy);
            codeMap.put(c.getId(), copyId);
            created.add(c.getCode());
            link(c, copy, linkCopies);
        }

        // 2. Objects: match or create (empty), then fill in the new ones.
        Map<UUID, UUID> payloadMap = new HashMap<>();
        List<Payload> targetPayloads = new ArrayList<>(payloads.findByProjectId(to.getId()));
        Set<String> taken = targetPayloads.stream().map(p -> p.getName().toLowerCase(java.util.Locale.ROOT)).collect(Collectors.toCollection(HashSet::new));
        List<Payload> toFill = new ArrayList<>();
        Map<UUID, String> newNames = new HashMap<>();
        for (Payload p : objects) {
            Payload match = targetPayloads.stream().filter(t -> Duplicates.key(t.getName()).equals(Duplicates.key(p.getName()))).findFirst().orElse(null);
            if (match != null && shape(match).equals(shape(p))) {
                payloadMap.put(p.getId(), match.getId());
                reused.add(p.getName());
                link(p, match, linkCopies);
                continue;
            }
            String name = match == null ? p.getName() : uniqueName(p.getName(), taken);
            if (!name.equals(p.getName())) {
                renamed.add(p.getName() + " → " + name + " (differs from the " + match.getName() + " already there)");
            } else {
                created.add(p.getName());
            }
            taken.add(name.toLowerCase(java.util.Locale.ROOT));
            UUID copyId = payloadService.create(to.getId(), new PayloadRequest(name, p.getDescription(), p.getExample(), List.of(),
                    to.isLibrary() ? PayloadRole.OBJECT : p.getRole()), true).id();
            payloadMap.put(p.getId(), copyId);
            newNames.put(copyId, name);
            toFill.add(p);
        }
        for (Payload p : toFill) {
            UUID copyId = payloadMap.get(p.getId());
            List<FieldDto> mapped = p.getFields().stream().map(f -> field(f, payloadMap, codeMap)).toList();
            payloadService.update(to.getId(), copyId, new PayloadRequest(newNames.get(copyId), p.getDescription(), p.getExample(), mapped,
                    to.isLibrary() ? PayloadRole.OBJECT : p.getRole()), true);
            link(p, payloads.findById(copyId).orElseThrow(), linkCopies);
        }

        // 3. Field-inventory entries
        List<FieldDefinition> targetFields = new ArrayList<>(fieldDefinitions.findByProjectId(to.getId()));
        Set<String> takenFields = targetFields.stream().map(d -> d.getField().getName().toLowerCase(java.util.Locale.ROOT)).collect(Collectors.toCollection(HashSet::new));
        for (FieldDefinition d : fields) {
            String fieldName = d.getField().getName();
            FieldDefinition match = targetFields.stream()
                    .filter(t -> Duplicates.key(t.getField().getName()).equals(Duplicates.key(fieldName))).findFirst().orElse(null);
            if (match != null && checks(match.getField()).equals(checks(d.getField()))) {
                reused.add(fieldName);
                link(d, match, linkCopies);
                continue;
            }
            String name = match == null ? fieldName : uniqueName(fieldName, takenFields);
            if (!name.equals(fieldName)) {
                renamed.add(fieldName + " → " + name + " (differs from the " + match.getField().getName() + " already there)");
            } else {
                created.add(fieldName);
            }
            takenFields.add(name.toLowerCase(java.util.Locale.ROOT));
            FieldDto dto = field(d.getField(), Map.of(), codeMap);
            dto = new FieldDto(name, dto.type(), dto.itemType(), null, null, dto.required(), dto.format(), dto.description(), dto.example(),
                    dto.minLength(), dto.maxLength(), dto.minimum(), dto.maximum(), dto.pattern(), dto.enumValues(), dto.errorCodeIds(),
                    dto.constraintErrorCodeIds(), dto.label(), dto.translations());
            UUID copyId = fieldService.create(to.getId(), dto, true).id();
            FieldDefinition copy = fieldDefinitions.findById(copyId).orElseThrow();
            targetFields.add(copy);
            link(d, copy, linkCopies);
        }
        to.touch();
        return new CopyResult(created, reused, renamed);
    }

    private static FieldDto field(PayloadField f, Map<UUID, UUID> payloadMap, Map<UUID, UUID> codeMap) {
        UUID ref = f.getRefPayload() == null ? null : payloadMap.get(f.getRefPayload().getId());
        return new FieldDto(f.getName(), f.getType(), f.getItemType(), ref, null, f.isRequired(), f.getFormat(), f.getDescription(),
                f.getExample(), f.getMinLength(), f.getMaxLength(), f.getMinimum(), f.getMaximum(), f.getPattern(),
                List.copyOf(f.getEnumValues()), f.getErrorCodeIds().stream().map(codeMap::get).filter(Objects::nonNull).toList(),
                mapped(f.getConstraintErrorCodeIds(), codeMap), f.getLabel(), f.getTranslations());
    }

    private static Map<dev.specbuilder.domain.FieldConstraint, UUID> mapped(Map<dev.specbuilder.domain.FieldConstraint, UUID> ids, Map<UUID, UUID> codeMap) {
        Map<dev.specbuilder.domain.FieldConstraint, UUID> out = new java.util.EnumMap<>(dev.specbuilder.domain.FieldConstraint.class);
        ids.forEach((k, v) -> { if (codeMap.get(v) != null) out.put(k, codeMap.get(v)); });
        return out;
    }

    /** An object's fields, by name: what makes two objects in different projects the same object. */
    private static String shape(Payload p) {
        return p.getFields().stream()
                .map(f -> Duplicates.key(f.getName()) + ":" + f.getType() + ":" + f.getItemType() + ":"
                        + (f.getRefPayload() == null ? "" : Duplicates.key(f.getRefPayload().getName())) + ":" + checks(f))
                .sorted().collect(Collectors.joining(","));
    }

    private static String checks(PayloadField f) {
        return String.join("|", String.valueOf(f.getType()), String.valueOf(f.getItemType()), String.valueOf(f.getFormat()),
                String.valueOf(f.getMinLength()), String.valueOf(f.getMaxLength()), String.valueOf(f.getMinimum()),
                String.valueOf(f.getMaximum()), String.valueOf(f.getPattern()), String.valueOf(f.isRequired()),
                f.getEnumValues().stream().sorted().collect(Collectors.joining(",")));
    }

    private static String uniqueName(String base, Set<String> takenLowerCase) {
        String candidate = base;
        for (int n = 2; takenLowerCase.contains(candidate.toLowerCase(java.util.Locale.ROOT)); n++) {
            candidate = base + n;
        }
        return candidate;
    }

    private static void link(Payload source, Payload copy, boolean linkCopies) {
        if (linkCopies) copy.setLibraryId(source.getId()); else source.setLibraryId(copy.getId());
    }

    private static void link(FieldDefinition source, FieldDefinition copy, boolean linkCopies) {
        if (linkCopies) copy.setLibraryId(source.getId()); else source.setLibraryId(copy.getId());
    }

    private static void link(ErrorCode source, ErrorCode copy, boolean linkCopies) {
        if (linkCopies) copy.setLibraryId(source.getId()); else source.setLibraryId(copy.getId());
    }
}
