package dev.specbuilder.intel.repo;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A registered repository: a local directory or a Git URL (with a branch), scanned for object and field definitions.
 * No credential is ever stored: {@code credentialRef} only names a secret the server holds in its configuration.
 */
@Entity
@Table(name = "repositories")
public class CodeRepository {

    /** LOCAL: a folder on the server; GIT: a URL, cloned; UPLOAD: files sent from someone's computer, kept in the workspace. */
    public enum Type { LOCAL, GIT, UPLOAD }

    /** NEVER until the first scan; then the status of the latest. */
    public enum Status { NEVER, QUEUED, RUNNING, SUCCEEDED, PARTIAL, FAILED, CANCELLED }

    @Id
    private UUID id = UUID.randomUUID();
    @Column(nullable = false, length = 200)
    private String name;
    @Column(nullable = false, length = 1000)
    private String location;
    @Enumerated(EnumType.STRING)
    @Column(name = "repository_type", nullable = false, length = 10)
    private Type type;
    @Column(length = 200)
    private String branch;
    @Column(name = "credential_ref", length = 100)
    private String credentialRef;
    @Column(name = "business_domain", length = 100)
    private String businessDomain;
    @Column(length = 2000)
    private String description;
    @Column(name = "include_paths", length = 2000)
    private String includePaths;
    @Column(name = "exclude_paths", length = 2000)
    private String excludePaths;
    @Column(name = "detected_technologies", length = 4000)
    private String detectedTechnologies;
    @Column(name = "last_commit_id", length = 64)
    private String lastCommitId;
    @Column(name = "last_scan_id")
    private UUID lastScanId;
    @Column(name = "last_scan_date")
    private Instant lastScanDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "scan_status", nullable = false, length = 20)
    private Status scanStatus = Status.NEVER;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public Type getType() { return type; }
    public void setType(Type type) { this.type = type; }
    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }
    public String getCredentialRef() { return credentialRef; }
    public void setCredentialRef(String credentialRef) { this.credentialRef = credentialRef; }
    public String getBusinessDomain() { return businessDomain; }
    public void setBusinessDomain(String businessDomain) { this.businessDomain = businessDomain; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getIncludePaths() { return includePaths; }
    public void setIncludePaths(String includePaths) { this.includePaths = includePaths; }
    public String getExcludePaths() { return excludePaths; }
    public void setExcludePaths(String excludePaths) { this.excludePaths = excludePaths; }
    public String getDetectedTechnologies() { return detectedTechnologies; }
    public void setDetectedTechnologies(String detectedTechnologies) { this.detectedTechnologies = detectedTechnologies; }
    public String getLastCommitId() { return lastCommitId; }
    public void setLastCommitId(String lastCommitId) { this.lastCommitId = lastCommitId; }
    public UUID getLastScanId() { return lastScanId; }
    public void setLastScanId(UUID lastScanId) { this.lastScanId = lastScanId; }
    public Instant getLastScanDate() { return lastScanDate; }
    public void setLastScanDate(Instant lastScanDate) { this.lastScanDate = lastScanDate; }
    public Status getScanStatus() { return scanStatus; }
    public void setScanStatus(Status scanStatus) { this.scanStatus = scanStatus; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch() { this.updatedAt = Instant.now(); }
}
