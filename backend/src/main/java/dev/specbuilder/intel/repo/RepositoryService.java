package dev.specbuilder.intel.repo;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.intel.inventory.DiscoveredFields;
import dev.specbuilder.intel.inventory.DiscoveredObjects;
import dev.specbuilder.security.Access;
import dev.specbuilder.security.AuditService;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.*;

/** Registering, changing and removing repositories, and their scans (as views for the API). */
@Service
public class RepositoryService {

    private static final Logger log = LoggerFactory.getLogger(RepositoryService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record RepositoryRequest(String name, String location, CodeRepository.Type type, String branch, String credentialRef,
                                    String businessDomain, String description, String includePaths, String excludePaths) {
    }

    /**
     * {@code credentialConfigured}: the named server secret has a token (its value is never shown). {@code uploaded}: an
     * uploaded repository's files are on the server.
     */
    public record RepositoryView(UUID id, String name, String location, CodeRepository.Type type, String branch, String credentialRef,
                                 boolean credentialConfigured, String businessDomain, String description, String includePaths,
                                 String excludePaths, Map<String, Object> detectedTechnologies, String lastCommitId, UUID lastScanId,
                                 Instant lastScanDate, CodeRepository.Status scanStatus, long objects, long fields, String createdBy,
                                 Instant createdAt, ScanView activeScan, boolean uploaded) {
    }

    public record ScanView(UUID id, UUID repositoryId, String repositoryName, RepositoryScan.Type type, CodeRepository.Status status,
                           String branch, String commitId, String previousCommitId, String requestedBy, Instant requestedAt,
                           Instant startedAt, Instant finishedAt, int filesTotal, int filesScanned, int filesUnchanged,
                           int filesUnsupported, int filesFailed, int objectsFound, int fieldsFound, int objectsAdded,
                           int objectsChanged, int objectsRemoved, int fieldsAdded, int fieldsChanged, int fieldsRemoved,
                           Map<String, Object> technologies, Map<String, Object> unsupported, List<Map<String, Object>> errors,
                           String progressMessage, boolean cancelRequested) {
    }

    /** The server secrets a repository may name (names only). */
    public record CredentialOption(String name, boolean configured) {
    }

    /**
     * {@code token}: for a private Git repository, used for this scan only and never stored. {@code username}: the user
     * name it is sent with; left out, the signed-in user's (x-token-auth with sign-in off).
     */
    public record ScanRequest(RepositoryScan.Type type, String token, String username) {
        public ScanRequest(RepositoryScan.Type type, String token) {
            this(type, token, null);
        }

    }

    private final CodeRepositories repositories;
    private final RepositoryScans scans;
    private final DiscoveredObjects objects;
    private final DiscoveredFields fields;
    private final WorkspaceService workspaces;
    private final ScanService scanService;
    private final IntelProperties properties;
    private final AuditService audit;
    private final Access access;
    private final RepositoryUploads uploads;

    public RepositoryService(CodeRepositories repositories, RepositoryScans scans, DiscoveredObjects objects, DiscoveredFields fields,
                             WorkspaceService workspaces, ScanService scanService, IntelProperties properties, AuditService audit,
                             Access access, RepositoryUploads uploads) {
        this.repositories = repositories;
        this.scans = scans;
        this.objects = objects;
        this.fields = fields;
        this.workspaces = workspaces;
        this.scanService = scanService;
        this.properties = properties;
        this.audit = audit;
        this.access = access;
        this.uploads = uploads;
    }

    @Transactional(readOnly = true)
    public List<RepositoryView> list() {
        return repositories.findAllByOrderByNameAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public RepositoryView get(UUID id) {
        return view(require(id));
    }

    public List<CredentialOption> credentials() {
        return properties.getGitCredentials().entrySet().stream()
                .map(e -> new CredentialOption(e.getKey(), e.getValue().getToken() != null && !e.getValue().getToken().isBlank())).toList();
    }

    @Transactional
    public RepositoryView create(RepositoryRequest request) {
        CodeRepository r = new CodeRepository();
        apply(r, request);
        r.setCreatedBy(access.username());
        repositories.save(r);
        audit.record("REPOSITORY_ADDED", r.getName(), r.getType() + " " + r.getLocation() + (r.getBranch() == null ? "" : " (" + r.getBranch() + ")"));
        return view(r);
    }

    @Transactional
    public RepositoryView update(UUID id, RepositoryRequest request) {
        CodeRepository r = require(id);
        String before = r.getType() + " " + r.getLocation() + " " + r.getBranch();
        apply(r, request);
        r.touch();
        audit.record("REPOSITORY_CHANGED", r.getName(), before + " -> " + r.getType() + " " + r.getLocation() + " " + r.getBranch());
        return view(r);
    }

    @Transactional
    public void delete(UUID id) {
        CodeRepository r = require(id);
        if (scans.existsByRepositoryIdAndStatusIn(id, List.of(CodeRepository.Status.QUEUED, CodeRepository.Status.RUNNING))) {
            throw ValidationErrors.single("repository", "is being scanned: cancel the scan first");
        }
        repositories.delete(r);
        workspaces.delete(r);
        audit.record("REPOSITORY_REMOVED", r.getName(), "with its scans and discovered inventory");
        log.info("Repository '{}' removed with its inventory", r.getName());
    }

    /**
     * Stores an upload (a zip of the folder) as the repository's files, replacing the previous upload. Refused while
     * the repository is being scanned. Nothing in it is run; a scan reads it afterwards.
     */
    public RepositoryUploads.Result upload(UUID repositoryId, java.io.InputStream zip) {
        CodeRepository r = require(repositoryId);
        if (r.getType() != CodeRepository.Type.UPLOAD) throw ValidationErrors.single("file", r.getName() + " isn't an uploaded repository");
        if (scans.existsByRepositoryIdAndStatusIn(repositoryId, List.of(CodeRepository.Status.QUEUED, CodeRepository.Status.RUNNING))) {
            throw ValidationErrors.single("file", r.getName() + " is being scanned: wait for the scan, or cancel it, before uploading again");
        }
        RepositoryUploads.Result result = uploads.store(repositoryId, zip);
        audit.record("REPOSITORY_UPLOADED", r.getName(), result.files() + " files, " + result.bytes() + " bytes"
                + (result.skipped() > 0 ? ", " + result.skipped() + " left out" : ""));
        return result;
    }

    public ScanView scan(UUID repositoryId, ScanRequest request) {
        String user = request == null ? null : ValidationErrors.trimToNull(request.username());
        if (user == null && access.properties().isEnabled()) user = access.username();
        RepositoryScan s = scanService.request(repositoryId, request == null ? null : request.type(),
                request == null ? null : WorkspaceService.GitToken.of(user, request.token()), access.username());
        return scanView(scans.findById(s.getId()).orElse(s), require(repositoryId).getName());
    }

    public ScanView cancel(UUID scanId) {
        RepositoryScan s = scanService.cancel(scanId);
        return scanView(s, repositories.findById(s.getRepositoryId()).map(CodeRepository::getName).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<ScanView> scans(UUID repositoryId) {
        Map<UUID, String> names = names();
        List<RepositoryScan> list = repositoryId == null ? scans.findTop200ByOrderByRequestedAtDesc()
                : scans.findByRepositoryIdOrderByRequestedAtDesc(repositoryId);
        return list.stream().map(s -> scanView(s, names.get(s.getRepositoryId()))).toList();
    }

    @Transactional(readOnly = true)
    public ScanView scanDetail(UUID scanId) {
        RepositoryScan s = scans.findById(scanId).orElseThrow(() -> new NotFoundException("scan", scanId));
        return scanView(s, repositories.findById(s.getRepositoryId()).map(CodeRepository::getName).orElse(null));
    }

    // ------------------------------------------------------------------ helpers

    private void apply(CodeRepository r, RepositoryRequest q) {
        ValidationErrors errors = new ValidationErrors();
        if (q == null) throw ValidationErrors.single("name", "is required");
        String name = ValidationErrors.trimToNull(q.name());
        if (name == null) errors.add("name", "is required");
        else {
            errors.maxLength("name", name, 200);
            repositories.findByNameIgnoreCase(name).filter(o -> !o.getId().equals(r.getId()))
                    .ifPresent(o -> errors.add("name", "another repository is already called " + o.getName()));
        }
        String location = ValidationErrors.trimToNull(q.location());
        if (q.type() == null) errors.add("type", "choose LOCAL (a folder on the server), GIT (a URL) or UPLOAD (files from your computer)");
        if (location == null) errors.add("location", "is required");
        else if (q.type() == CodeRepository.Type.LOCAL) {
            String problem = workspaces.localFolderProblem(location);
            if (problem != null) errors.add("location", problem);
        } else if (q.type() == CodeRepository.Type.GIT) {
            String problem = workspaces.gitUrlProblem(location);
            if (problem != null) errors.add("location", problem);
        }
        else if (q.type() == CodeRepository.Type.UPLOAD) {
            // What was uploaded, for people to recognize it (the folder's or archive's name); the files are in the workspace.
            errors.maxLength("location", location, 1000);
            if (r.getType() != null && r.getType() != CodeRepository.Type.UPLOAD) {
                errors.add("type", "a repository can't become an upload: add a new repository for the uploaded files");
            }
        }
        if (r.getType() == CodeRepository.Type.UPLOAD && q.type() != null && q.type() != CodeRepository.Type.UPLOAD) {
            errors.add("type", "an uploaded repository stays one: add a new repository instead");
        }
        String branch = ValidationErrors.trimToNull(q.branch());
        if (branch != null && (branch.length() > 200 || !branch.matches("[A-Za-z0-9._/@+-]+"))) {
            errors.add("branch", "letters, digits and . _ / @ + - only");
        }
        if (branch != null && q.type() == CodeRepository.Type.LOCAL) errors.add("branch", "a local folder is scanned as it is: leave the branch empty");
        String credential = ValidationErrors.trimToNull(q.credentialRef());
        if (credential != null && !properties.getGitCredentials().containsKey(credential)) {
            errors.add("credentialRef", "is not a server secret here" + (properties.getGitCredentials().isEmpty() ? " (none are set up)"
                    : "; choose " + String.join(", ", properties.getGitCredentials().keySet())));
        }
        if (credential != null && q.type() != CodeRepository.Type.GIT) errors.add("credentialRef", "only Git repositories use a secret");
        if (branch != null && q.type() == CodeRepository.Type.UPLOAD) errors.add("branch", "uploaded files are scanned as they are: leave the branch empty");
        errors.maxLength("businessDomain", ValidationErrors.trimToNull(q.businessDomain()), 100);
        errors.maxLength("description", ValidationErrors.trimToNull(q.description()), 2000);
        errors.maxLength("includePaths", ValidationErrors.trimToNull(q.includePaths()), 2000);
        errors.maxLength("excludePaths", ValidationErrors.trimToNull(q.excludePaths()), 2000);
        for (String field : List.of("includePaths", "excludePaths")) {
            String patterns = field.equals("includePaths") ? q.includePaths() : q.excludePaths();
            try {
                ScanService.matchers(patterns);
            } catch (RuntimeException e) {
                errors.add(field, "has a pattern that isn't a valid glob: " + e.getMessage());
            }
        }
        errors.throwIfAny();
        r.setName(name);
        r.setType(q.type());
        r.setLocation(location);
        r.setBranch(branch);
        r.setCredentialRef(credential);
        r.setBusinessDomain(ValidationErrors.trimToNull(q.businessDomain()));
        r.setDescription(ValidationErrors.trimToNull(q.description()));
        r.setIncludePaths(ValidationErrors.trimToNull(q.includePaths()));
        r.setExcludePaths(ValidationErrors.trimToNull(q.excludePaths()));
    }

    private CodeRepository require(UUID id) {
        return repositories.findById(id).orElseThrow(() -> new NotFoundException("repository", id));
    }

    private Map<UUID, String> names() {
        Map<UUID, String> out = new HashMap<>();
        repositories.findAll().forEach(r -> out.put(r.getId(), r.getName()));
        return out;
    }

    @SuppressWarnings("unchecked")
    private RepositoryView view(CodeRepository r) {
        ScanView active = scans.findByRepositoryIdOrderByRequestedAtDesc(r.getId()).stream()
                .filter(s -> s.getStatus() == CodeRepository.Status.QUEUED || s.getStatus() == CodeRepository.Status.RUNNING)
                .findFirst().map(s -> scanView(s, r.getName())).orElse(null);
        IntelProperties.GitCredential c = r.getCredentialRef() == null ? null : properties.getGitCredentials().get(r.getCredentialRef());
        return new RepositoryView(r.getId(), r.getName(), r.getLocation(), r.getType(), r.getBranch(), r.getCredentialRef(),
                c != null && c.getToken() != null && !c.getToken().isBlank(), r.getBusinessDomain(), r.getDescription(), r.getIncludePaths(),
                r.getExcludePaths(), r.getDetectedTechnologies() == null ? Map.of() : JSON.readValue(r.getDetectedTechnologies(), Map.class),
                r.getLastCommitId(), r.getLastScanId(), r.getLastScanDate(), r.getScanStatus(),
                objects.countByRepositoryIdAndRemovedInScanIdIsNull(r.getId()), fields.countByRepositoryIdAndRemovedInScanIdIsNull(r.getId()),
                r.getCreatedBy(), r.getCreatedAt(), active, r.getType() == CodeRepository.Type.UPLOAD && uploads.has(r.getId()));
    }

    @SuppressWarnings("unchecked")
    static ScanView scanView(RepositoryScan s, String repositoryName) {
        return new ScanView(s.getId(), s.getRepositoryId(), repositoryName, s.getType(), s.getStatus(), s.getBranch(), s.getCommitId(),
                s.getPreviousCommitId(), s.getRequestedBy(), s.getRequestedAt(), s.getStartedAt(), s.getFinishedAt(), s.getFilesTotal(),
                s.getFilesScanned(), s.getFilesUnchanged(), s.getFilesUnsupported(), s.getFilesFailed(), s.getObjectsFound(), s.getFieldsFound(),
                s.getObjectsAdded(), s.getObjectsChanged(), s.getObjectsRemoved(), s.getFieldsAdded(), s.getFieldsChanged(), s.getFieldsRemoved(),
                s.getTechnologies() == null ? Map.of() : JSON.readValue(s.getTechnologies(), Map.class),
                s.getUnsupported() == null ? Map.of() : JSON.readValue(s.getUnsupported(), Map.class),
                s.getErrors() == null ? List.of() : JSON.readValue(s.getErrors(), List.class),
                s.getProgressMessage(), s.isCancelRequested());
    }
}
