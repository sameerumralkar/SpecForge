package dev.specbuilder.domain;

import jakarta.persistence.*;

import java.util.UUID;

/**
 * One entry of the project's field inventory: a ready-made field (name, type, constraints, error codes)
 * that is copied into a payload when it is added there. It holds plain fields only; objects live in the
 * object inventory.
 */
@Entity
@Table(name = "field_definition")
public class FieldDefinition {

    @Id
    private UUID id = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Embedded
    private PayloadField field = new PayloadField();

    /** The library item this was copied from or added to, if any. */
    @Column(name = "library_id")
    private UUID libraryId;

    /** The approved canonical field version this was copied from, if any, and the hash of what was copied. */
    @Column(name = "canonical_field_id")
    private UUID canonicalFieldId;

    @Column(name = "canonical_version")
    private Integer canonicalVersion;

    @Column(name = "canonical_hash")
    private String canonicalHash;

    protected FieldDefinition() {
    }

    public FieldDefinition(Project project) {
        this.project = project;
    }

    public UUID getLibraryId() { return libraryId; }
    public void setLibraryId(UUID libraryId) { this.libraryId = libraryId; }
    public UUID getCanonicalFieldId() { return canonicalFieldId; }
    public Integer getCanonicalVersion() { return canonicalVersion; }
    public String getCanonicalHash() { return canonicalHash; }

    public void linkCanonical(UUID fieldId, Integer version, String hash) {
        this.canonicalFieldId = fieldId;
        this.canonicalVersion = version;
        this.canonicalHash = hash;
    }

    public UUID getId() { return id; }
    public Project getProject() { return project; }
    public PayloadField getField() { return field; }
    public void setField(PayloadField field) { this.field = field; }
}
