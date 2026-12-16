package dev.specbuilder.intel.analysis;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A proposed relationship between two discovered objects: how they relate (exact duplicate … not equivalent), the
 * matching and non-matching fields, conflicts, and whether consolidating them is justified. A recommendation until a
 * person decides.
 */
@Entity
@Table(name = "object_mapping_candidates")
public class ObjectMappingCandidate {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "pair_key", nullable = false, length = 100)
    private String pairKey;
    @Column(name = "source_object_id", nullable = false)
    private UUID sourceObjectId;
    @Column(name = "target_object_id")
    private UUID targetObjectId;
    @Column(name = "canonical_object_id")
    private UUID canonicalObjectId;
    @Column(nullable = false, length = 30)
    private String classification;
    @Column(nullable = false)
    private double score;
    @Column(name = "field_matches", nullable = false, length = 100000)
    private String fieldMatches;
    @Column(length = 20000)
    private String conflicts;
    @Column(nullable = false, length = 20000)
    private String evidence;
    @Column(length = 2000)
    private String recommendation;
    @Column(nullable = false)
    private boolean consolidate;
    @Column(name = "evidence_hash", nullable = false, length = 64)
    private String evidenceHash;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FieldMappingCandidate.Status status = FieldMappingCandidate.Status.OPEN;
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

    protected ObjectMappingCandidate() {
    }

    public ObjectMappingCandidate(String pairKey, UUID sourceObjectId, UUID targetObjectId) {
        this.pairKey = pairKey;
        this.sourceObjectId = sourceObjectId;
        this.targetObjectId = targetObjectId;
    }

    public UUID getId() { return id; }
    public String getPairKey() { return pairKey; }
    public UUID getSourceObjectId() { return sourceObjectId; }
    public UUID getTargetObjectId() { return targetObjectId; }
    public UUID getCanonicalObjectId() { return canonicalObjectId; }
    public void setCanonicalObjectId(UUID canonicalObjectId) { this.canonicalObjectId = canonicalObjectId; }
    public String getClassification() { return classification; }
    public void setClassification(String classification) { this.classification = classification; }
    public double getScore() { return score; }
    public void setScore(double score) { this.score = score; }
    public String getFieldMatches() { return fieldMatches; }
    public void setFieldMatches(String fieldMatches) { this.fieldMatches = fieldMatches; }
    public String getConflicts() { return conflicts; }
    public void setConflicts(String conflicts) { this.conflicts = conflicts; }
    public String getEvidence() { return evidence; }
    public void setEvidence(String evidence) { this.evidence = evidence; }
    public String getRecommendation() { return recommendation; }
    public void setRecommendation(String recommendation) { this.recommendation = recommendation; }
    public boolean isConsolidate() { return consolidate; }
    public void setConsolidate(boolean consolidate) { this.consolidate = consolidate; }
    public String getEvidenceHash() { return evidenceHash; }
    public void setEvidenceHash(String evidenceHash) { this.evidenceHash = evidenceHash; }
    public FieldMappingCandidate.Status getStatus() { return status; }
    public void setStatus(FieldMappingCandidate.Status status) { this.status = status; }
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
