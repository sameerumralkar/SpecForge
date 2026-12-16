package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.util.UUID;

/**
 * How one version of a canonical object relates to another canonical object: it holds one (COMPOSES), points at one
 * (REFERENCES) or extends one (INHERITS). Pinned to the target's approved version when the object version is approved.
 */
@Entity
@Table(name = "canonical_object_relationships")
public class CanonicalObjectRelationship {

    public enum Type { COMPOSES, REFERENCES, INHERITS }

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "object_version_id", nullable = false)
    private UUID objectVersionId;
    @Column(name = "target_object_id", nullable = false)
    private UUID targetObjectId;
    @Column(name = "target_version")
    private Integer targetVersion;
    @Enumerated(EnumType.STRING)
    @Column(name = "relationship_type", nullable = false, length = 20)
    private Type type;
    @Column(name = "property_name", length = 200)
    private String propertyName;
    /** 1, 0..1, 0..* or 1..*. */
    @Column(nullable = false, length = 10)
    private String cardinality;
    @Column(nullable = false)
    private boolean required;
    @Column(nullable = false)
    private int position;
    @Column(length = 2000)
    private String description;

    protected CanonicalObjectRelationship() {
    }

    public CanonicalObjectRelationship(UUID objectVersionId, UUID targetObjectId, Type type, String propertyName, String cardinality,
                                       boolean required, int position, String description, Integer targetVersion) {
        this.objectVersionId = objectVersionId;
        this.targetObjectId = targetObjectId;
        this.type = type;
        this.propertyName = propertyName;
        this.cardinality = cardinality;
        this.required = required;
        this.position = position;
        this.description = description;
        this.targetVersion = targetVersion;
    }

    public UUID getId() { return id; }
    public UUID getObjectVersionId() { return objectVersionId; }
    public UUID getTargetObjectId() { return targetObjectId; }
    public Integer getTargetVersion() { return targetVersion; }
    public void setTargetVersion(Integer targetVersion) { this.targetVersion = targetVersion; }
    public Type getType() { return type; }
    public String getPropertyName() { return propertyName; }
    public String getCardinality() { return cardinality; }
    public boolean isRequired() { return required; }
    public int getPosition() { return position; }
    public String getDescription() { return description; }
    public boolean many() { return cardinality.endsWith("*"); }
}
