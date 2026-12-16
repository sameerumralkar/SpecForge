package dev.specbuilder.intel.repo;

import jakarta.persistence.*;

import java.util.UUID;

/** A file of a repository that a scan looked at: its technologies, which scanner read it (if any), and how that went. */
@Entity
@Table(name = "source_artifacts")
public class SourceArtifact {

    /**
     * EXTRACTED: a scanner read it. UNSUPPORTED: its technology defines objects, but there is no scanner for it yet.
     * DETECTED: a data format or build file with nothing to extract. FAILED: a scanner could not read it.
     */
    public enum Status { EXTRACTED, UNSUPPORTED, DETECTED, FAILED }

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;
    @Column(nullable = false, length = 1000)
    private String path;
    @Column(length = 500)
    private String technologies;
    @Column(length = 40)
    private String extractor;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(length = 4000)
    private String message;
    @Column(name = "content_hash", length = 64)
    private String contentHash;
    @Column(name = "size_bytes")
    private Long sizeBytes;
    @Column(name = "commit_id", length = 64)
    private String commitId;
    @Column(name = "first_scan_id", nullable = false)
    private UUID firstScanId;
    @Column(name = "last_scan_id", nullable = false)
    private UUID lastScanId;
    @Column(name = "removed_in_scan_id")
    private UUID removedInScanId;

    protected SourceArtifact() {
    }

    public SourceArtifact(UUID repositoryId, String path, UUID scanId) {
        this.repositoryId = repositoryId;
        this.path = path;
        this.firstScanId = scanId;
        this.lastScanId = scanId;
    }

    public UUID getId() { return id; }
    public UUID getRepositoryId() { return repositoryId; }
    public String getPath() { return path; }
    public String getTechnologies() { return technologies; }
    public void setTechnologies(String technologies) { this.technologies = technologies; }
    public String getExtractor() { return extractor; }
    public void setExtractor(String extractor) { this.extractor = extractor; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message == null || message.length() <= 4000 ? message : message.substring(0, 3997) + "..."; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getCommitId() { return commitId; }
    public void setCommitId(String commitId) { this.commitId = commitId; }
    public UUID getFirstScanId() { return firstScanId; }
    public UUID getLastScanId() { return lastScanId; }
    public void setLastScanId(UUID lastScanId) { this.lastScanId = lastScanId; }
    public UUID getRemovedInScanId() { return removedInScanId; }
    public void setRemovedInScanId(UUID removedInScanId) { this.removedInScanId = removedInScanId; }
}
