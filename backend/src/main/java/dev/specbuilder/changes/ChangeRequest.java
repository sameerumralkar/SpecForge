package dev.specbuilder.changes;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * A change under four-eyes approval. A maker changes a working copy (a draft project) of a live project, then submits
 * it; a checker (never the maker) approves it, and the working copy replaces the live project's content, or rejects it
 * with a comment, and the maker can rework and resubmit. CREATE is a new project; DELETE asks for a project to go.
 */
@Entity
@Table(name = "change_request")
public class ChangeRequest {

    public enum Kind { CREATE, UPDATE, DELETE }

    public enum Status {
        DRAFT, SUBMITTED, REJECTED, APPROVED, CANCELLED;

        /** Still in progress: the maker can work on it, or a checker can decide. */
        public boolean open() {
            return this == DRAFT || this == SUBMITTED || this == REJECTED;
        }

        /** The maker can change the working copy. */
        public boolean editable() {
            return this == DRAFT || this == REJECTED;
        }
    }

    @Id
    private UUID id = UUID.randomUUID();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    /** The live project (null for CREATE until approved). */
    @Column(name = "project_id")
    private UUID projectId;

    /** The working copy (null for DELETE, and once decided). */
    @Column(name = "draft_id")
    private UUID draftId;

    @Column(name = "project_name", nullable = false, length = 100)
    private String projectName;

    @Column(nullable = false)
    private boolean library;

    @Column(length = 200)
    private String title;

    @Column(length = 4000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.DRAFT;

    @Column(nullable = false, length = 100)
    private String maker;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(length = 100)
    private String checker;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_comment", length = 4000)
    private String decisionComment;

    /** A fingerprint of the live project when the change started, to notice it changed underneath. */
    @Column(name = "base_hash", length = 64)
    private String baseHash;

    /** What the approved change did (the diff at approval), kept because the working copy is gone. */
    @Column(name = "diff_json", length = 1000000)
    private String diffJson;

    public UUID getId() { return id; }
    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDraftId() { return draftId; }
    public void setDraftId(UUID draftId) { this.draftId = draftId; }
    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }
    public boolean isLibrary() { return library; }
    public void setLibrary(boolean library) { this.library = library; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getMaker() { return maker; }
    public void setMaker(String maker) { this.maker = maker; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public String getChecker() { return checker; }
    public void setChecker(String checker) { this.checker = checker; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public String getDecisionComment() { return decisionComment; }
    public void setDecisionComment(String decisionComment) { this.decisionComment = decisionComment; }
    public String getBaseHash() { return baseHash; }
    public void setBaseHash(String baseHash) { this.baseHash = baseHash; }
    public String getDiffJson() { return diffJson; }
    public void setDiffJson(String diffJson) { this.diffJson = diffJson; }
}
