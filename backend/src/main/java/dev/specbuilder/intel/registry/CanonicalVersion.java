package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * One version of a canonical field or object. A draft can be edited, submitted, withdrawn or (once rejected) edited
 * again; once APPROVED it never changes, and the next approval makes it SUPERSEDED (it stays readable, so specs pinned
 * to it still resolve).
 */
@Entity
@Table(name = "canonical_versions")
public class CanonicalVersion {

    public enum SubjectType { FIELD, OBJECT }

    public enum Status {
        DRAFT, SUBMITTED, REJECTED, APPROVED, SUPERSEDED;

        public boolean editable() { return this == DRAFT || this == REJECTED; }
        public boolean open() { return this == DRAFT || this == SUBMITTED || this == REJECTED; }
    }

    @Id
    private UUID id = UUID.randomUUID();
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 10)
    private SubjectType subjectType;
    @Column(name = "canonical_field_id")
    private UUID canonicalFieldId;
    @Column(name = "canonical_object_id")
    private UUID canonicalObjectId;
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;
    @Column(nullable = false)
    private int version;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(nullable = false, length = 100000)
    private String definition;
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;
    @Column(name = "change_note", length = 2000)
    private String changeNote;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
    @Column(name = "submitted_by", length = 100)
    private String submittedBy;
    @Column(name = "submitted_at")
    private Instant submittedAt;
    @Column(name = "decided_by", length = 100)
    private String decidedBy;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "decision_comment", length = 2000)
    private String decisionComment;

    protected CanonicalVersion() {
    }

    public CanonicalVersion(SubjectType type, UUID subjectId, int version, String name, String createdBy) {
        this.subjectType = type;
        this.subjectId = subjectId;
        if (type == SubjectType.FIELD) canonicalFieldId = subjectId; else canonicalObjectId = subjectId;
        this.version = version;
        this.name = name;
        this.createdBy = createdBy;
    }

    public UUID getId() { return id; }
    public SubjectType getSubjectType() { return subjectType; }
    public UUID getSubjectId() { return subjectId; }
    public int getVersion() { return version; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDefinition() { return definition; }
    public void setDefinition(String definition) { this.definition = definition; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public String getChangeNote() { return changeNote; }
    public void setChangeNote(String changeNote) { this.changeNote = changeNote; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch() { this.updatedAt = Instant.now(); }
    public String getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void submitted(String by) { this.submittedBy = by; this.submittedAt = by == null ? null : Instant.now(); }
    public String getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionComment() { return decisionComment; }
    public void decided(String by, String comment) { this.decidedBy = by; this.decidedAt = by == null ? null : Instant.now(); this.decisionComment = comment; }
}
