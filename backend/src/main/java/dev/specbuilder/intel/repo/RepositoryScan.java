package dev.specbuilder.intel.repo;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One scan of a repository: what was asked, how far it got, what it found, changed and couldn't read. */
@Entity
@Table(name = "repository_scans")
public class RepositoryScan {

    /** FULL reads every file; INCREMENTAL only files whose content changed since the last scan. */
    public enum Type { FULL, INCREMENTAL }

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;
    @Enumerated(EnumType.STRING)
    @Column(name = "scan_type", nullable = false, length = 12)
    private Type type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CodeRepository.Status status = CodeRepository.Status.QUEUED;
    @Column(length = 200)
    private String branch;
    @Column(name = "commit_id", length = 64)
    private String commitId;
    @Column(name = "previous_commit_id", length = 64)
    private String previousCommitId;
    @Column(name = "requested_by", length = 100)
    private String requestedBy;
    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt = Instant.now();
    @Column(name = "started_at")
    private Instant startedAt;
    @Column(name = "finished_at")
    private Instant finishedAt;
    @Column(name = "files_total", nullable = false)
    private int filesTotal;
    @Column(name = "files_scanned", nullable = false)
    private int filesScanned;
    @Column(name = "files_unchanged", nullable = false)
    private int filesUnchanged;
    @Column(name = "files_unsupported", nullable = false)
    private int filesUnsupported;
    @Column(name = "files_failed", nullable = false)
    private int filesFailed;
    @Column(name = "objects_found", nullable = false)
    private int objectsFound;
    @Column(name = "fields_found", nullable = false)
    private int fieldsFound;
    @Column(name = "objects_added", nullable = false)
    private int objectsAdded;
    @Column(name = "objects_changed", nullable = false)
    private int objectsChanged;
    @Column(name = "objects_removed", nullable = false)
    private int objectsRemoved;
    @Column(name = "fields_added", nullable = false)
    private int fieldsAdded;
    @Column(name = "fields_changed", nullable = false)
    private int fieldsChanged;
    @Column(name = "fields_removed", nullable = false)
    private int fieldsRemoved;
    @Column(length = 4000)
    private String technologies;
    @Column(length = 20000)
    private String unsupported;
    @Column(length = 1000000)
    private String errors;
    @Column(name = "progress_message", length = 500)
    private String progressMessage;
    @Column(name = "cancel_requested", nullable = false)
    private boolean cancelRequested;

    protected RepositoryScan() {
    }

    public RepositoryScan(UUID repositoryId, Type type, String branch, String requestedBy) {
        this.repositoryId = repositoryId;
        this.type = type;
        this.branch = branch;
        this.requestedBy = requestedBy;
    }

    public UUID getId() { return id; }
    public UUID getRepositoryId() { return repositoryId; }
    public Type getType() { return type; }
    public CodeRepository.Status getStatus() { return status; }
    public void setStatus(CodeRepository.Status status) { this.status = status; }
    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }
    public String getCommitId() { return commitId; }
    public void setCommitId(String commitId) { this.commitId = commitId; }
    public String getPreviousCommitId() { return previousCommitId; }
    public void setPreviousCommitId(String previousCommitId) { this.previousCommitId = previousCommitId; }
    public String getRequestedBy() { return requestedBy; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public int getFilesTotal() { return filesTotal; }
    public void setFilesTotal(int filesTotal) { this.filesTotal = filesTotal; }
    public int getFilesScanned() { return filesScanned; }
    public void setFilesScanned(int filesScanned) { this.filesScanned = filesScanned; }
    public int getFilesUnchanged() { return filesUnchanged; }
    public void setFilesUnchanged(int filesUnchanged) { this.filesUnchanged = filesUnchanged; }
    public int getFilesUnsupported() { return filesUnsupported; }
    public void setFilesUnsupported(int filesUnsupported) { this.filesUnsupported = filesUnsupported; }
    public int getFilesFailed() { return filesFailed; }
    public void setFilesFailed(int filesFailed) { this.filesFailed = filesFailed; }
    public int getObjectsFound() { return objectsFound; }
    public void setObjectsFound(int objectsFound) { this.objectsFound = objectsFound; }
    public int getFieldsFound() { return fieldsFound; }
    public void setFieldsFound(int fieldsFound) { this.fieldsFound = fieldsFound; }
    public int getObjectsAdded() { return objectsAdded; }
    public void setObjectsAdded(int objectsAdded) { this.objectsAdded = objectsAdded; }
    public int getObjectsChanged() { return objectsChanged; }
    public void setObjectsChanged(int objectsChanged) { this.objectsChanged = objectsChanged; }
    public int getObjectsRemoved() { return objectsRemoved; }
    public void setObjectsRemoved(int objectsRemoved) { this.objectsRemoved = objectsRemoved; }
    public int getFieldsAdded() { return fieldsAdded; }
    public void setFieldsAdded(int fieldsAdded) { this.fieldsAdded = fieldsAdded; }
    public int getFieldsChanged() { return fieldsChanged; }
    public void setFieldsChanged(int fieldsChanged) { this.fieldsChanged = fieldsChanged; }
    public int getFieldsRemoved() { return fieldsRemoved; }
    public void setFieldsRemoved(int fieldsRemoved) { this.fieldsRemoved = fieldsRemoved; }
    public String getTechnologies() { return technologies; }
    public void setTechnologies(String technologies) { this.technologies = technologies; }
    public String getUnsupported() { return unsupported; }
    public void setUnsupported(String unsupported) { this.unsupported = unsupported; }
    public String getErrors() { return errors; }
    public void setErrors(String errors) { this.errors = errors; }
    public String getProgressMessage() { return progressMessage; }
    public void setProgressMessage(String progressMessage) { this.progressMessage = progressMessage == null || progressMessage.length() <= 500 ? progressMessage : progressMessage.substring(0, 500); }
    public boolean isCancelRequested() { return cancelRequested; }
    public void setCancelRequested(boolean cancelRequested) { this.cancelRequested = cancelRequested; }
}
