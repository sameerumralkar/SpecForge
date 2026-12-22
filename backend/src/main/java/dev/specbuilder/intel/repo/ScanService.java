package dev.specbuilder.intel.repo;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.intel.inventory.InventoryReconciler;
import dev.specbuilder.intel.inventory.InventoryResolver;
import dev.specbuilder.intel.scan.*;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * Scans repositories, in the background. A scan prepares the files (the folder, or a clone of the Git branch), reads
 * every file that isn't excluded, detects its technologies, has the scanners for them extract objects, fields and
 * relationships, and brings the discovered inventory in line ({@link InventoryReconciler}); then links names to objects
 * ({@link InventoryResolver}). A full scan reads every file; an incremental scan only files whose content changed. The semantic
 * analysis isn't run by a scan (unless {@code specforge.intel.analyse-after-scan} is set): its stored results stay until someone
 * runs it, and {@link dev.specbuilder.intel.analysis.AnalysisService#status()} says which scans it hasn't seen.
 * Files of technologies without a scanner are counted and reported, never silently passed over. A scan can be
 * cancelled; one runs per repository at a time.
 */
@Service
public class ScanService {

    private static final Logger log = LoggerFactory.getLogger(ScanService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<CodeRepository.Status> ACTIVE = List.of(CodeRepository.Status.QUEUED, CodeRepository.Status.RUNNING);
    private static final int PROGRESS_EVERY = 25;
    /** How often the log says how far a scan has got. */
    private static final long LOG_PROGRESS_NANOS = 15_000_000_000L;
    /** A file that takes longer than this to read is named in the log. */
    private static final long SLOW_FILE_MS = 2_000;

    private final CodeRepositories repositories;
    private final RepositoryScans scans;
    private final SourceArtifacts artifacts;
    private final ScanRecorder recorder;
    private final WorkspaceService workspaces;
    private final ScannerRegistry registry;
    private final InventoryReconciler reconciler;
    private final InventoryResolver resolver;
    private final IntelProperties properties;
    private final TaskExecutor executor;
    /** Runs the semantic analysis after a scan that changed the inventory (set lazily: it reads what scans write). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private dev.specbuilder.intel.analysis.AnalysisService analysis;

    public ScanService(CodeRepositories repositories, RepositoryScans scans, SourceArtifacts artifacts, ScanRecorder recorder,
                       WorkspaceService workspaces, ScannerRegistry registry, InventoryReconciler reconciler, InventoryResolver resolver,
                       IntelProperties properties, @Qualifier("repositoryScanExecutor") TaskExecutor executor) {
        this.repositories = repositories;
        this.scans = scans;
        this.artifacts = artifacts;
        this.recorder = recorder;
        this.workspaces = workspaces;
        this.registry = registry;
        this.reconciler = reconciler;
        this.resolver = resolver;
        this.properties = properties;
        this.executor = executor;
    }

    /** Queues a scan; {@code token} (for a private Git repository) is used for this scan only and never stored. */
    public RepositoryScan request(UUID repositoryId, RepositoryScan.Type type, WorkspaceService.GitToken token, String requestedBy) {
        CodeRepository repo = repositories.findById(repositoryId).orElseThrow(() -> new NotFoundException("repository", repositoryId));
        RepositoryScan scan;
        synchronized (this) {
            if (scans.existsByRepositoryIdAndStatusIn(repositoryId, ACTIVE)) {
                throw ValidationErrors.single("repository", repo.getName() + " is being scanned already: wait for it, or cancel it");
            }
            scan = scans.save(new RepositoryScan(repositoryId, type == null ? RepositoryScan.Type.FULL : type, repo.getBranch(), requestedBy));
        }
        recorder.updateRepository(repositoryId, r -> r.setScanStatus(CodeRepository.Status.QUEUED));
        UUID scanId = scan.getId();
        String user = MDC.get("user");
        executor.execute(() -> {
            MDC.put("requestId", "scan-" + scanId.toString().substring(0, 8));
            if (user != null) MDC.put("user", user);
            try {
                run(scanId, token);
            } finally {
                MDC.clear();
            }
        });
        log.info("Scan {} of '{}' queued ({})", scanId, repo.getName(), scan.getType());
        return scan;
    }

    public RepositoryScan cancel(UUID scanId) {
        RepositoryScan scan = scans.findById(scanId).orElseThrow(() -> new NotFoundException("scan", scanId));
        if (!ACTIVE.contains(scan.getStatus())) throw ValidationErrors.single("scan", "is not running");
        recorder.update(scanId, s -> s.setCancelRequested(true));
        log.info("Scan {} cancel requested", scanId);
        return scans.findById(scanId).orElseThrow();
    }

    /** Scans that were running when the server stopped did not finish. */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        for (RepositoryScan s : scans.findByStatusIn(ACTIVE)) {
            recorder.finish(s.getId(), CodeRepository.Status.FAILED, "Interrupted: SpecForge restarted during the scan. Scan again.");
            recorder.updateRepository(s.getRepositoryId(), r -> r.setScanStatus(CodeRepository.Status.FAILED));
            log.warn("Scan {} was interrupted by a restart", s.getId());
        }
    }

    // ================================================================== the scan

    private static final class Tally {
        final InventoryReconciler.Counts counts = new InventoryReconciler.Counts();
        final Map<Technology, Integer> technologies = new EnumMap<>(Technology.class);
        final Map<Technology, Integer> unsupportedFiles = new EnumMap<>(Technology.class);
        final Map<String, Integer> unsupportedConstructs = new TreeMap<>();
        final Map<String, String> constructExamples = new TreeMap<>();
        final List<Map<String, Object>> errors = new ArrayList<>();
        int files, scanned, unchanged, unsupported, detected, failed, tooLarge;
    }

    void run(UUID scanId, WorkspaceService.GitToken token) {
        RepositoryScan scan = scans.findById(scanId).orElse(null);
        if (scan == null) return;
        CodeRepository repo = repositories.findById(scan.getRepositoryId()).orElse(null);
        if (repo == null) return;
        if (scan.isCancelRequested()) {
            recorder.finish(scanId, CodeRepository.Status.CANCELLED, "Cancelled before it started.");
            recorder.updateRepository(repo.getId(), r -> r.setScanStatus(CodeRepository.Status.CANCELLED));
            return;
        }
        long started = System.nanoTime();
        recorder.update(scanId, s -> {
            s.setStatus(CodeRepository.Status.RUNNING);
            s.setStartedAt(Instant.now());
            s.setPreviousCommitId(repo.getLastCommitId());
            s.setProgressMessage(repo.getType() == CodeRepository.Type.GIT ? "Fetching the repository" : "Reading the folder");
        });
        recorder.updateRepository(repo.getId(), r -> r.setScanStatus(CodeRepository.Status.RUNNING));
        log.info("Scan {} of '{}' started: {} scan of a {} repository at {}{}{}{}", scanId, repo.getName(), scan.getType(), repo.getType(),
                repo.getType() == CodeRepository.Type.GIT ? GitDiagnostics.redact(repo.getLocation()) : repo.getLocation(),
                repo.getBranch() == null ? "" : ", branch " + repo.getBranch(),
                repo.getIncludePaths() == null ? "" : ", only " + repo.getIncludePaths().replace('\n', ' '),
                repo.getExcludePaths() == null ? "" : ", leaving out " + repo.getExcludePaths().replace('\n', ' '));
        Tally tally = new Tally();
        CodeRepository.Status outcome;
        String message;
        WorkspaceService.Workspace ws = null;
        try {
            long t = System.nanoTime();
            ws = workspaces.prepare(repo, token);
            log.info("Scan {}: files ready at {} in {} ms (commit {}, branch {})", scanId, ws.root(), GitDiagnostics.ms(t),
                    ws.commitId() == null ? "-" : ws.commitId(), ws.branch() == null ? "-" : ws.branch());
            WorkspaceService.Workspace w = ws;
            recorder.update(scanId, s -> {
                s.setCommitId(w.commitId());
                if (w.branch() != null) s.setBranch(w.branch());
            });
            boolean finished = scanFiles(repo, scan, ws, tally);
            if (!finished) {
                outcome = CodeRepository.Status.CANCELLED;
                message = "Cancelled after " + tally.scanned + " of " + tally.files + " files; nothing after that was changed.";
            } else {
                long linking = System.nanoTime();
                resolver.resolve(repo.getId());
                log.info("Scan {}: linked names to objects in {} ms", scanId, GitDiagnostics.ms(linking));
                outcome = tally.failed > 0 ? CodeRepository.Status.PARTIAL : CodeRepository.Status.SUCCEEDED;
                message = String.format("%d files: %d read, %d unchanged, %d unsupported, %d with nothing to extract, %d failed", tally.files,
                        tally.scanned, tally.unchanged, tally.unsupported, tally.detected, tally.failed);
            }
        } catch (WorkspaceService.WorkspaceException e) {
            outcome = CodeRepository.Status.FAILED;
            message = e.getMessage();
            tally.errors.add(Map.of("path", repo.getLocation(), "message", e.getMessage()));
            log.warn("Scan {} of '{}' could not start: {}", scanId, repo.getName(), e.getMessage());
        } catch (RuntimeException | IOException e) {
            outcome = CodeRepository.Status.FAILED;
            message = "The scan stopped: " + e.getMessage();
            tally.errors.add(Map.of("path", "", "message", String.valueOf(e)));
            log.error("Scan {} of '{}' failed after {} of {} files: {}", scanId, repo.getName(), tally.scanned, tally.files, GitDiagnostics.causes(e), e);
        }
        CodeRepository.Status status = outcome;
        String commit = ws == null ? null : ws.commitId();
        recorder.update(scanId, s -> {
            s.setFilesTotal(tally.files);
            s.setFilesScanned(tally.scanned);
            s.setFilesUnchanged(tally.unchanged);
            s.setFilesUnsupported(tally.unsupported);
            s.setFilesFailed(tally.failed);
            s.setObjectsFound(tally.counts.objects);
            s.setFieldsFound(tally.counts.fields);
            s.setObjectsAdded(tally.counts.objectsAdded);
            s.setObjectsChanged(tally.counts.objectsChanged);
            s.setObjectsRemoved(tally.counts.objectsRemoved);
            s.setFieldsAdded(tally.counts.fieldsAdded);
            s.setFieldsChanged(tally.counts.fieldsChanged);
            s.setFieldsRemoved(tally.counts.fieldsRemoved);
            s.setTechnologies(JSON.writeValueAsString(technologies(tally)));
            s.setUnsupported(JSON.writeValueAsString(unsupported(tally)));
            s.setErrors(tally.errors.isEmpty() ? null : JSON.writeValueAsString(tally.errors));
        });
        Map<String, Object> techs = technologies(tally);
        recorder.finish(scanId, status, message, repo.getId(), r -> {
            r.setScanStatus(status);
            r.setLastScanId(scanId);
            r.setLastScanDate(Instant.now());
            if (commit != null) r.setLastCommitId(commit);
            if (status == CodeRepository.Status.SUCCEEDED || status == CodeRepository.Status.PARTIAL) {
                r.setDetectedTechnologies(JSON.writeValueAsString(techs));
            }
        });
        log.info("Scan {} of '{}' {} in {} ms: {}", scanId, repo.getName(), status.name().toLowerCase(Locale.ROOT), (System.nanoTime() - started) / 1_000_000, message);
        if (status == CodeRepository.Status.SUCCEEDED || status == CodeRepository.Status.PARTIAL) {
            InventoryReconciler.Counts k = tally.counts;
            log.info("Scan {}: technologies {}; {} objects and {} fields found (objects +{} ~{} -{}, fields +{} ~{} -{}); {} too large to read{}",
                    scanId, tally.technologies, k.objects, k.fields, k.objectsAdded, k.objectsChanged, k.objectsRemoved, k.fieldsAdded,
                    k.fieldsChanged, k.fieldsRemoved, tally.tooLarge, tally.unsupportedFiles.isEmpty() ? "" : "; no extractor for " + tally.unsupportedFiles);
        }
        InventoryReconciler.Counts c = tally.counts;
        boolean changed = c.objectsAdded + c.objectsChanged + c.objectsRemoved + c.fieldsAdded + c.fieldsChanged + c.fieldsRemoved > 0;
        if (changed && (status == CodeRepository.Status.SUCCEEDED || status == CodeRepository.Status.PARTIAL)) {
            if (analysis != null && properties.isAnalyseAfterScan()) analysis.request("scan of " + repo.getName());
            else log.info("Scan {}: the inventory changed; the stored analysis is kept until someone runs it again (Run analysis)", scanId);
        }
    }

    /** Reads the files; false when cancelled. */
    private boolean scanFiles(CodeRepository repo, RepositoryScan scan, WorkspaceService.Workspace ws, Tally tally) throws IOException {
        long listed = System.nanoTime();
        List<Path> files = list(ws.root(), repo);
        tally.files = files.size();
        log.info("Scan {}: {} files to read, listed in {} ms (folders always left out: {})", scan.getId(), files.size(),
                GitDiagnostics.ms(listed), properties.getDefaultExcludes());
        if (files.size() >= properties.getMaxFiles()) {
            log.warn("Scan {}: stopped listing at {} files (specforge.intel.max-files); files after that are not read. "
                    + "Narrow the repository with include paths, or raise the limit", scan.getId(), properties.getMaxFiles());
        }
        if (files.isEmpty()) {
            log.warn("Scan {}: no files to read in {}. Check the include and exclude paths, and that the folder or branch holds the code",
                    scan.getId(), ws.root());
        }
        Map<String, SourceArtifact> existing = new HashMap<>();
        for (SourceArtifact a : artifacts.findByRepositoryId(repo.getId())) existing.put(a.getPath(), a);
        InventoryReconciler.Context ctx = new InventoryReconciler.Context(repo.getId(), scan.getId(), ws.commitId(), repo.getBusinessDomain());
        Set<String> seen = new HashSet<>();
        List<UUID> unchanged = new ArrayList<>();
        int done = 0;
        long lastLog = System.nanoTime();
        for (Path file : files) {
            if (System.nanoTime() - lastLog > LOG_PROGRESS_NANOS) {
                lastLog = System.nanoTime();
                log.info("Scan {}: {} of {} files ({} read, {} unchanged, {} failed)", scan.getId(), done, tally.files, tally.scanned,
                        tally.unchanged, tally.failed);
            }
            if (done % PROGRESS_EVERY == 0) {
                if (recorder.cancelRequested(scan.getId())) {
                    log.info("Scan {}: cancelled after {} of {} files", scan.getId(), done, tally.files);
                    return false;
                }
                int d = done;
                recorder.update(scan.getId(), s -> {
                    s.setFilesTotal(tally.files);
                    s.setFilesScanned(tally.scanned);
                    s.setProgressMessage("Read " + d + " of " + tally.files + " files");
                });
            }
            done++;
            String rel = SourceFile.relative(ws.root(), file);
            byte[] bytes;
            try {
                if (Files.size(file) > properties.getMaxFileBytes()) {
                    tally.tooLarge++;
                    log.debug("Scan {}: {} is larger than {} bytes: not read", scan.getId(), rel, properties.getMaxFileBytes());
                    continue;
                }
                bytes = Files.readAllBytes(file);
            } catch (IOException e) {
                log.warn("Scan {}: {} can't be read: {}", scan.getId(), rel, e.toString());
                tally.failed++;
                tally.errors.add(Map.of("path", rel, "message", "can't be read: " + e.getMessage()));
                continue;
            }
            if (binary(bytes)) {
                log.debug("Scan {}: {} is binary: skipped", scan.getId(), rel);
                continue;
            }
            String content = new String(bytes, StandardCharsets.UTF_8);
            Set<Technology> techs = TechnologyDetector.detect(rel, content.substring(0, Math.min(8192, content.length())));
            if (techs.isEmpty()) continue; // a README, an image list, …: nothing to detect
            techs.forEach(t -> tally.technologies.merge(t, 1, Integer::sum));
            seen.add(rel);
            String hash = sha(bytes);
            SourceArtifact previous = existing.get(rel);
            boolean same = previous != null && hash.equals(previous.getContentHash()) && previous.getRemovedInScanId() == null
                    && previous.getStatus() != SourceArtifact.Status.FAILED;
            if (scan.getType() == RepositoryScan.Type.INCREMENTAL && same) {
                tally.unchanged++;
                unchanged.add(previous.getId());
                log.debug("Scan {}: {} unchanged", scan.getId(), rel);
                continue;
            }
            long t = System.nanoTime();
            readFile(repo, scan, ws, ctx, new SourceFile(rel, content, techs), hash, bytes.length, tally);
            long took = GitDiagnostics.ms(t);
            if (took > SLOW_FILE_MS) log.info("Scan {}: {} took {} ms ({} bytes)", scan.getId(), rel, took, bytes.length);
        }
        if (recorder.cancelRequested(scan.getId())) {
            log.info("Scan {}: cancelled after reading all {} files", scan.getId(), tally.files);
            return false;
        }
        recorder.touchArtifacts(unchanged, scan.getId());
        int gone = 0;
        // Files gone since the last scan (deleted, moved, or now excluded): their objects are removed.
        for (SourceArtifact a : existing.values()) {
            if (seen.contains(a.getPath()) || a.getRemovedInScanId() != null) continue;
            tally.counts.add(reconciler.reconcile(ctx, a.getId(), a.getPath(), List.of(), List.of()));
            recorder.saveArtifact(repo.getId(), a.getPath(), scan.getId(), x -> x.setRemovedInScanId(scan.getId()));
            gone++;
            log.debug("Scan {}: {} is gone since the last scan: its objects are removed", scan.getId(), a.getPath());
        }
        if (gone > 0) log.info("Scan {}: {} files gone since the last scan", scan.getId(), gone);
        if (tally.tooLarge > 0) {
            tally.unsupportedConstructs.merge("file larger than " + properties.getMaxFileBytes() / 1024 + " KB (not read)", tally.tooLarge, Integer::sum);
        }
        return true;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void readFile(CodeRepository repo, RepositoryScan scan, WorkspaceService.Workspace ws, InventoryReconciler.Context ctx,
                          SourceFile file, String hash, long size, Tally tally) {
        List<RepositoryScanner<?>> scanners = registry.forFile(file);
        String techText = String.join(",", file.technologies().stream().map(Enum::name).toList());
        if (scanners.isEmpty()) {
            List<Technology> missing = file.technologies().stream().filter(t -> t.definesObjects() && !registry.extracted(t)).toList();
            if (missing.isEmpty()) tally.detected++;
            else tally.unsupported++;
            missing.forEach(t -> tally.unsupportedFiles.merge(t, 1, Integer::sum));
            log.debug("Scan {}: {} ({}): {}", scan.getId(), file.path(), techText, missing.isEmpty() ? "nothing to extract" : "no extractor for " + missing);
            SourceArtifact a = recorder.saveArtifact(repo.getId(), file.path(), scan.getId(), x -> {
                x.setTechnologies(techText);
                x.setExtractor(null);
                x.setStatus(missing.isEmpty() ? SourceArtifact.Status.DETECTED : SourceArtifact.Status.UNSUPPORTED);
                x.setMessage(missing.isEmpty() ? "A data format or build file: nothing to extract"
                        : "No extractor for " + String.join(", ", missing.stream().map(Technology::label).toList()) + " yet");
                x.setContentHash(hash);
                x.setSizeBytes(size);
                x.setCommitId(ws.commitId());
                x.setRemovedInScanId(null);
            });
            // A file that used to be read (e.g. its OpenAPI header was removed) no longer holds objects.
            tally.counts.add(reconciler.reconcile(ctx, a.getId(), file.path(), List.of(), List.of()));
            return;
        }
        List<Extraction.ExtractedObject> objects = new ArrayList<>();
        List<Extraction.ExtractedRelationship> rels = new ArrayList<>();
        List<Extraction.Unsupported> notes = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        String failure = null;
        for (RepositoryScanner scanner : scanners) {
            ids.add(scanner.id());
            try {
                RepositoryScanner.Discovery d = scanner.discover(file);
                List<Extraction.ExtractedObject> found = scanner.extractObjects(d);
                List<Extraction.ExtractedObject> withFields = new ArrayList<>();
                for (Extraction.ExtractedObject o : found) {
                    List<Extraction.ExtractedField> fields = scanner.extractFields(d, o);
                    withFields.add(fields == o.fields() ? o : new Extraction.ExtractedObject(o.key(), o.name(), o.qualifiedName(), o.objectType(),
                            o.technology(), o.namespace(), o.description(), o.parentName(), o.enclosingName(), o.lineStart(), o.lineEnd(),
                            o.annotations(), o.metadata(), o.inferred(), o.definition(), fields));
                }
                objects.addAll(withFields);
                rels.addAll(scanner.extractRelationships(d));
                notes.addAll(d.unsupported());
            } catch (RepositoryScanner.ScanException e) {
                failure = scanner.id() + ": " + e.getMessage();
                log.warn("Scan {}: {} couldn't read {}: {}", scan.getId(), scanner.id(), file.path(), e.getMessage());
            } catch (RuntimeException e) {
                failure = scanner.id() + " failed: " + e;
                log.warn("Scanner {} failed on {}", scanner.id(), file.path(), e);
            }
        }
        for (Extraction.Unsupported u : notes) {
            tally.unsupportedConstructs.merge(u.construct(), 1, Integer::sum);
            tally.constructExamples.putIfAbsent(u.construct(), file.path() + (u.line() == null ? "" : ":" + u.line()) + " " + u.detail());
        }
        String noteText = notes.isEmpty() ? null : "Not extracted: " + String.join("; ",
                notes.stream().map(u -> u.construct() + (u.line() == null ? "" : " (line " + u.line() + ")") + ": " + u.detail()).distinct().limit(20).toList());
        if (failure != null) {
            tally.failed++;
            tally.errors.add(Map.of("path", file.path(), "message", failure));
            String f = failure;
            recorder.saveArtifact(repo.getId(), file.path(), scan.getId(), x -> {
                x.setTechnologies(techText);
                x.setExtractor(String.join(",", ids));
                x.setStatus(SourceArtifact.Status.FAILED);
                x.setMessage(f + " (what was found here before is kept)");
                x.setContentHash(hash);
                x.setSizeBytes(size);
                x.setCommitId(ws.commitId());
                x.setRemovedInScanId(null);
            });
            return;
        }
        tally.scanned++;
        if (log.isDebugEnabled()) {
            log.debug("Scan {}: {} ({}, read by {}): {} objects, {} fields, {} relationships{}", scan.getId(), file.path(), techText, ids,
                    objects.size(), objects.stream().mapToInt(o -> o.fields().size()).sum(), rels.size(),
                    notes.isEmpty() ? "" : ", " + notes.size() + " constructs not extracted");
        }
        SourceArtifact a = recorder.saveArtifact(repo.getId(), file.path(), scan.getId(), x -> {
            x.setTechnologies(techText);
            x.setExtractor(String.join(",", ids));
            x.setStatus(SourceArtifact.Status.EXTRACTED);
            x.setMessage(noteText);
            x.setContentHash(hash);
            x.setSizeBytes(size);
            x.setCommitId(ws.commitId());
            x.setRemovedInScanId(null);
        });
        tally.counts.add(reconciler.reconcile(ctx, a.getId(), file.path(), objects, rels));
    }

    private Map<String, Object> technologies(Tally tally) {
        Map<String, Object> out = new LinkedHashMap<>();
        tally.technologies.forEach((t, n) -> out.put(t.name(), Map.of("label", t.label(), "files", n, "extracted", registry.extracted(t))));
        return out;
    }

    private Map<String, Object> unsupported(Tally tally) {
        List<Map<String, Object>> techs = new ArrayList<>();
        tally.unsupportedFiles.forEach((t, n) -> techs.add(Map.of("technology", t.name(), "label", t.label(), "files", n,
                "reason", "detected, but SpecForge has no extractor for " + t.label() + " yet")));
        List<Map<String, Object>> constructs = new ArrayList<>();
        tally.unsupportedConstructs.forEach((c, n) -> constructs.add(Map.of("construct", c, "count", n,
                "example", tally.constructExamples.getOrDefault(c, ""))));
        return Map.of("technologies", techs, "constructs", constructs);
    }

    // ================================================================== files

    /** The files to read: not in excluded folders, matching the repository's include and exclude patterns; links are not followed. */
    List<Path> list(Path root, CodeRepository repo) throws IOException {
        List<String> defaults = properties.getDefaultExcludes();
        List<PathMatcher> includes = matchers(repo.getIncludePaths());
        List<PathMatcher> excludes = matchers(repo.getExcludePaths());
        List<Path> out = new ArrayList<>();
        Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (dir.equals(root)) return FileVisitResult.CONTINUE;
                String rel = SourceFile.relative(root, dir) + "/";
                for (String d : defaults) if (rel.equals(d) || rel.startsWith(d) || rel.contains("/" + d)) return FileVisitResult.SKIP_SUBTREE;
                for (PathMatcher m : excludes) if (m.matches(Path.of(rel))) return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!attrs.isRegularFile() || attrs.isSymbolicLink()) return FileVisitResult.CONTINUE;
                Path rel = Path.of(SourceFile.relative(root, file));
                if (!includes.isEmpty() && includes.stream().noneMatch(m -> m.matches(rel))) return FileVisitResult.CONTINUE;
                if (excludes.stream().anyMatch(m -> m.matches(rel))) return FileVisitResult.CONTINUE;
                out.add(file);
                return out.size() >= properties.getMaxFiles() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        out.sort(Comparator.naturalOrder());
        return out;
    }

    /** Glob patterns, one per line or comma: "src/main/**", "**&#47;generated/**". */
    static List<PathMatcher> matchers(String patterns) {
        List<PathMatcher> out = new ArrayList<>();
        if (patterns == null) return out;
        for (String p : patterns.split("[,\\n]")) {
            String t = p.trim();
            if (!t.isEmpty()) out.add(FileSystems.getDefault().getPathMatcher("glob:" + t));
        }
        return out;
    }

    private static boolean binary(byte[] bytes) {
        int n = Math.min(bytes.length, 8000);
        for (int i = 0; i < n; i++) if (bytes[i] == 0) return true;
        return false;
    }

    static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
