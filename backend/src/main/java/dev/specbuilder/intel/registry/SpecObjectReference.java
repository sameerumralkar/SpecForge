package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A project's object (payload) that stands for a canonical object, at the version it was copied from. The hash of what
 * was copied tells whether the project has changed its copy since.
 */
@Entity
@Table(name = "spec_object_references")
public class SpecObjectReference {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "project_id", nullable = false)
    private UUID projectId;
    @Column(name = "payload_id", nullable = false)
    private UUID payloadId;
    @Column(name = "canonical_object_id", nullable = false)
    private UUID canonicalObjectId;
    @Column(name = "canonical_version", nullable = false)
    private int canonicalVersion;
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected SpecObjectReference() {
    }

    public SpecObjectReference(UUID projectId, UUID payloadId, UUID canonicalObjectId, int canonicalVersion, String contentHash, String createdBy) {
        this.projectId = projectId;
        this.payloadId = payloadId;
        this.canonicalObjectId = canonicalObjectId;
        this.canonicalVersion = canonicalVersion;
        this.contentHash = contentHash;
        this.createdBy = createdBy;
    }

    public UUID getId() { return id; }
    public UUID getProjectId() { return projectId; }
    public UUID getPayloadId() { return payloadId; }
    public UUID getCanonicalObjectId() { return canonicalObjectId; }
    public int getCanonicalVersion() { return canonicalVersion; }
    public String getContentHash() { return contentHash; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void repin(int version, String hash) { this.canonicalVersion = version; this.contentHash = hash; this.updatedAt = Instant.now(); }
}
