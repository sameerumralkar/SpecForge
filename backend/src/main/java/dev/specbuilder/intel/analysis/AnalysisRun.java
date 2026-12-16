package dev.specbuilder.intel.analysis;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One run of the semantic analysis over the whole discovered inventory. */
@Entity
@Table(name = "analysis_runs")
public class AnalysisRun {

    public enum Status { QUEUED, RUNNING, SUCCEEDED, FAILED }

    @Id
    private UUID id = UUID.randomUUID();
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.QUEUED;
    @Column(name = "requested_by", length = 100)
    private String requestedBy;
    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt = Instant.now();
    @Column(name = "started_at")
    private Instant startedAt;
    @Column(name = "finished_at")
    private Instant finishedAt;
    @Column(name = "fields_compared", nullable = false)
    private int fieldsCompared;
    @Column(name = "pairs_evaluated", nullable = false)
    private int pairsEvaluated;
    @Column(name = "field_candidates", nullable = false)
    private int fieldCandidates;
    @Column(name = "object_candidates", nullable = false)
    private int objectCandidates;
    @Column(nullable = false)
    private int resurfaced;
    @Column(length = 2000)
    private String message;

    protected AnalysisRun() {
    }

    public AnalysisRun(String requestedBy) {
        this.requestedBy = requestedBy;
    }

    public UUID getId() { return id; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getRequestedBy() { return requestedBy; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public int getFieldsCompared() { return fieldsCompared; }
    public void setFieldsCompared(int fieldsCompared) { this.fieldsCompared = fieldsCompared; }
    public int getPairsEvaluated() { return pairsEvaluated; }
    public void setPairsEvaluated(int pairsEvaluated) { this.pairsEvaluated = pairsEvaluated; }
    public int getFieldCandidates() { return fieldCandidates; }
    public void setFieldCandidates(int fieldCandidates) { this.fieldCandidates = fieldCandidates; }
    public int getObjectCandidates() { return objectCandidates; }
    public void setObjectCandidates(int objectCandidates) { this.objectCandidates = objectCandidates; }
    public int getResurfaced() { return resurfaced; }
    public void setResurfaced(int resurfaced) { this.resurfaced = resurfaced; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message == null || message.length() <= 2000 ? message : message.substring(0, 1997) + "..."; }
}
