package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.util.UUID;

/**
 * A canonical field's place in one version of a canonical object: the property name it has there, whether it is
 * required, and (once the object version is approved) the field version it was approved with. The field's
 * definition stays with the field.
 */
@Entity
@Table(name = "canonical_object_fields")
public class CanonicalObjectField {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "object_version_id", nullable = false)
    private UUID objectVersionId;
    @Column(name = "canonical_field_id", nullable = false)
    private UUID canonicalFieldId;
    @Column(name = "field_version")
    private Integer fieldVersion;
    @Column(name = "property_name", nullable = false, length = 200)
    private String propertyName;
    @Column(nullable = false)
    private boolean required;
    @Column(nullable = false)
    private int position;
    @Column(length = 2000)
    private String description;

    protected CanonicalObjectField() {
    }

    public CanonicalObjectField(UUID objectVersionId, UUID canonicalFieldId, String propertyName, boolean required, int position,
                                String description, Integer fieldVersion) {
        this.objectVersionId = objectVersionId;
        this.canonicalFieldId = canonicalFieldId;
        this.propertyName = propertyName;
        this.required = required;
        this.position = position;
        this.description = description;
        this.fieldVersion = fieldVersion;
    }

    public UUID getId() { return id; }
    public UUID getObjectVersionId() { return objectVersionId; }
    public UUID getCanonicalFieldId() { return canonicalFieldId; }
    public Integer getFieldVersion() { return fieldVersion; }
    public void setFieldVersion(Integer fieldVersion) { this.fieldVersion = fieldVersion; }
    public String getPropertyName() { return propertyName; }
    public boolean isRequired() { return required; }
    public int getPosition() { return position; }
    public String getDescription() { return description; }
}
