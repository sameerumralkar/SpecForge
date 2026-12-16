package dev.specbuilder.intel.analysis;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** A decision a person took during standardization: on what, which way, why, and on what evidence. Never changed. */
@Entity
@Table(name = "review_decisions")
public class ReviewDecision {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "subject_type", nullable = false, length = 30)
    private String subjectType;
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;
    @Column(nullable = false, length = 20)
    private String decision;
    @Column(name = "evidence_hash", length = 64)
    private String evidenceHash;
    @Column(name = "comment_text", length = 4000)
    private String comment;
    @Column(length = 20000)
    private String details;
    @Column(name = "decided_by", length = 100)
    private String decidedBy;
    @Column(name = "decided_at", nullable = false)
    private Instant decidedAt = Instant.now();

    protected ReviewDecision() {
    }

    public ReviewDecision(String subjectType, UUID subjectId, String decision, String evidenceHash, String comment, String details, String decidedBy) {
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.decision = decision;
        this.evidenceHash = evidenceHash;
        this.comment = comment;
        this.details = details;
        this.decidedBy = decidedBy;
    }

    public UUID getId() { return id; }
    public String getSubjectType() { return subjectType; }
    public UUID getSubjectId() { return subjectId; }
    public String getDecision() { return decision; }
    public String getEvidenceHash() { return evidenceHash; }
    public String getComment() { return comment; }
    public String getDetails() { return details; }
    public String getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
}
