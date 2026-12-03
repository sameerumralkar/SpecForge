package dev.specbuilder.domain;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A journey across a project's APIs, in order: one sequence diagram that links them all. */
@Entity
@Table(name = "flow")
public class Flow {

    /** One step: an endpoint, who calls it (or, for a message it sends, who receives it), and an optional note. */
    @Embeddable
    public static class Step {
        @Column(name = "endpoint_id", nullable = false)
        private UUID endpointId;

        @Column(length = 100)
        private String actor;

        @Column(length = 500)
        private String note;

        protected Step() {
        }

        public Step(UUID endpointId, String actor, String note) {
            this.endpointId = endpointId;
            this.actor = actor;
            this.note = note;
        }

        public UUID getEndpointId() { return endpointId; }
        public String getActor() { return actor; }
        public String getNote() { return note; }
    }

    @Id
    private UUID id = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id")
    private Project project;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false)
    private int position;

    /** How much of each API the diagram shows. */
    public enum Detail { FULL, CALLS }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Detail detail = Detail.FULL;

    public Detail getDetail() { return detail; }
    public void setDetail(Detail detail) { this.detail = detail; }

    @ElementCollection
    @CollectionTable(name = "flow_step", joinColumns = @JoinColumn(name = "flow_id"))
    @OrderColumn(name = "position")
    private List<Step> steps = new ArrayList<>();

    protected Flow() {
    }

    public Flow(Project project) {
        this.project = project;
    }

    public UUID getId() { return id; }
    public Project getProject() { return project; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public List<Step> getSteps() { return steps; }

    public void setSteps(List<Step> steps) {
        this.steps.clear();
        this.steps.addAll(steps);
    }
}
