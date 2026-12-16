package dev.specbuilder.intel.inventory;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** What a scan found new, changed or removed: an object, a field or a relationship, with its definition before and after. */
@Entity
@Table(name = "discovered_changes")
public class DiscoveredChange {

    public enum Subject { OBJECT, FIELD, RELATIONSHIP }

    public enum Type { ADDED, CHANGED, REMOVED }

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;
    @Column(name = "scan_id", nullable = false)
    private UUID scanId;
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 12)
    private Subject subjectType;
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;
    @Column(name = "object_id")
    private UUID objectId;
    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false, length = 10)
    private Type changeType;
    @Column(length = 2000)
    private String summary;
    @Column(name = "before_state", length = 100000)
    private String beforeState;
    @Column(name = "after_state", length = 100000)
    private String afterState;
    @Column(name = "commit_id", length = 64)
    private String commitId;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected DiscoveredChange() {
    }

    public DiscoveredChange(UUID repositoryId, UUID scanId, Subject subjectType, UUID subjectId, UUID objectId, Type changeType,
                            String summary, String beforeState, String afterState, String commitId) {
        this.repositoryId = repositoryId;
        this.scanId = scanId;
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.objectId = objectId;
        this.changeType = changeType;
        this.summary = DiscoveredObject.cut(summary, 2000);
        this.beforeState = DiscoveredObject.cut(beforeState, 100000);
        this.afterState = DiscoveredObject.cut(afterState, 100000);
        this.commitId = commitId;
    }

    public UUID getId() { return id; }
    public UUID getRepositoryId() { return repositoryId; }
    public UUID getScanId() { return scanId; }
    public Subject getSubjectType() { return subjectType; }
    public UUID getSubjectId() { return subjectId; }
    public UUID getObjectId() { return objectId; }
    public Type getChangeType() { return changeType; }
    public String getSummary() { return summary; }
    public String getBeforeState() { return beforeState; }
    public String getAfterState() { return afterState; }
    public String getCommitId() { return commitId; }
    public Instant getCreatedAt() { return createdAt; }
}
