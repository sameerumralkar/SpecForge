package dev.specbuilder.intel.analysis;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A proposed equivalence: a discovered field and another discovered field (or, once the registry has it, a canonical
 * field), with the score, confidence, evidence and conflicts behind it, and the canonical name proposed for them. It is
 * a recommendation until a person decides: OPEN, then ACCEPTED or REJECTED.
 */
@Entity
@Table(name = "field_mapping_candidates")
public class FieldMappingCandidate {

    public enum Status { OPEN, ACCEPTED, REJECTED }

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "pair_key", nullable = false, length = 100)
    private String pairKey;
    @Column(name = "source_field_id", nullable = false)
    private UUID sourceFieldId;
    @Column(name = "target_field_id")
    private UUID targetFieldId;
    @Column(name = "canonical_field_id")
    private UUID canonicalFieldId;
    @Column(name = "proposed_canonical_name", length = 300)
    private String proposedCanonicalName;
    @Column(nullable = false)
    private double score;
    @Column(nullable = false, length = 10)
    private String confidence;
    @Column(nullable = false, length = 20000)
    private String evidence;
    @Column(length = 4000)
    private String conflicts;
    @Column(name = "evidence_hash", nullable = false, length = 64)
    private String evidenceHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;
    @Column(name = "status_note", length = 500)
    private String statusNote;
    @Column(name = "analysis_run_id")
    private UUID analysisRunId;
    @Column(name = "decided_by", length = 100)
    private String decidedBy;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected FieldMappingCandidate() {
    }

    public FieldMappingCandidate(String pairKey, UUID sourceFieldId, UUID targetFieldId) {
        this.pairKey = pairKey;
        this.sourceFieldId = sourceFieldId;
        this.targetFieldId = targetFieldId;
    }

    public UUID getId() { return id; }
    public String getPairKey() { return pairKey; }
    public UUID getSourceFieldId() { return sourceFieldId; }
    public UUID getTargetFieldId() { return targetFieldId; }
    public UUID getCanonicalFieldId() { return canonicalFieldId; }
    public void setCanonicalFieldId(UUID canonicalFieldId) { this.canonicalFieldId = canonicalFieldId; }
    public String getProposedCanonicalName() { return proposedCanonicalName; }
    public void setProposedCanonicalName(String proposedCanonicalName) { this.proposedCanonicalName = proposedCanonicalName; }
    public double getScore() { return score; }
    public void setScore(double score) { this.score = score; }
    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }
    public String getEvidence() { return evidence; }
    public void setEvidence(String evidence) { this.evidence = evidence; }
    public String getConflicts() { return conflicts; }
    public void setConflicts(String conflicts) { this.conflicts = conflicts; }
    public String getEvidenceHash() { return evidenceHash; }
    public void setEvidenceHash(String evidenceHash) { this.evidenceHash = evidenceHash; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getStatusNote() { return statusNote; }
    public void setStatusNote(String statusNote) { this.statusNote = statusNote; }
    public UUID getAnalysisRunId() { return analysisRunId; }
    public void setAnalysisRunId(UUID analysisRunId) { this.analysisRunId = analysisRunId; }
    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch() { this.updatedAt = Instant.now(); }
}
