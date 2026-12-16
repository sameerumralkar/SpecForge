package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A discovered object declared to be (or to map onto) a canonical object. Proposed by a reviewer, it counts once approved.
 * The discovered definition is never changed by it.
 */
@Entity
@Table(name = "object_mappings")
public class ObjectMapping implements Mapping {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "discovered_object_id", nullable = false)
    private UUID discoveredId;
    @Column(name = "canonical_object_id", nullable = false)
    private UUID canonicalId;
    @Enumerated(EnumType.STRING)
    @Column(name = "mapping_type", nullable = false, length = 20)
    private Type mappingType = Type.EQUIVALENT;
    @Column(length = 2000)
    private String transformation;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "candidate_id")
    private UUID candidateId;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "decided_by", length = 100)
    private String decidedBy;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "decision_comment", length = 2000)
    private String decisionComment;

    protected ObjectMapping() {
    }

    public ObjectMapping(UUID discoveredId, UUID canonicalId, Type type, String transformation, String createdBy) {
        this.discoveredId = discoveredId;
        this.canonicalId = canonicalId;
        this.mappingType = type;
        this.transformation = transformation;
        this.createdBy = createdBy;
    }

    @Override public UUID getId() { return id; }
    @Override public UUID getDiscoveredId() { return discoveredId; }
    @Override public UUID getCanonicalId() { return canonicalId; }
    @Override public Type getMappingType() { return mappingType; }
    public void setMappingType(Type mappingType) { this.mappingType = mappingType; }
    @Override public String getTransformation() { return transformation; }
    public void setTransformation(String transformation) { this.transformation = transformation; }
    @Override public Status getStatus() { return status; }
    @Override public void setStatus(Status status) { this.status = status; }
    public UUID getCandidateId() { return candidateId; }
    public void setCandidateId(UUID candidateId) { this.candidateId = candidateId; }
    @Override public String getCreatedBy() { return createdBy; }
    @Override public Instant getCreatedAt() { return createdAt; }
    @Override public String getDecidedBy() { return decidedBy; }
    @Override public Instant getDecidedAt() { return decidedAt; }
    @Override public String getDecisionComment() { return decisionComment; }
    @Override public void decided(String by, String comment) { this.decidedBy = by; this.decidedAt = Instant.now(); this.decisionComment = comment; }
}
