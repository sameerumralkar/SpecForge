package dev.specbuilder.domain;

import jakarta.persistence.*;

import java.util.UUID;

/** A table of a project's database design; its definition is JSON (see dev.specbuilder.database.DbModel). */
@Entity
@Table(name = "db_table")
public class DbTable {

    @Id
    private UUID id = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id")
    private Project project;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false, length = 1000000)
    private String definition;

    protected DbTable() {
    }

    public DbTable(Project project) {
        this.project = project;
    }

    public UUID getId() { return id; }
    public Project getProject() { return project; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getDefinition() { return definition; }
    public void setDefinition(String definition) { this.definition = definition; }
}
