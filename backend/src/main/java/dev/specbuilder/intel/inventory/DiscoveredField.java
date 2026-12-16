package dev.specbuilder.intel.inventory;

import jakarta.persistence.*;

import java.util.UUID;

import static dev.specbuilder.intel.inventory.DiscoveredObject.cut;

/**
 * A field of a discovered object, as the source defines it: original and serialized names, the type as written and
 * normalized, length, precision, scale, required, nullability (null when the source doesn't say), default, validation
 * constraints, allowed values, description and annotations, with its line.
 */
@Entity
@Table(name = "discovered_fields")
public class DiscoveredField {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "object_id", nullable = false)
    private UUID objectId;
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;
    @Column(nullable = false, length = 300)
    private String name;
    @Column(name = "serialized_name", length = 300)
    private String serializedName;
    @Column(nullable = false)
    private int position;
    @Column(name = "data_type", nullable = false, length = 500)
    private String dataType;
    @Column(name = "normalized_type", nullable = false, length = 20)
    private String normalizedType;
    @Column(name = "item_type", length = 20)
    private String itemType;
    @Column(name = "ref_type_name", length = 500)
    private String refTypeName;
    @Column(name = "length_max")
    private Integer lengthMax;
    @Column(name = "length_min")
    private Integer lengthMin;
    @Column(name = "numeric_precision")
    private Integer precision;
    @Column(name = "numeric_scale")
    private Integer scale;
    @Column(nullable = false)
    private boolean required;
    /** "true", "false", or null when the source doesn't say. */
    @Column(length = 5)
    private String nullable;
    @Column(name = "default_value", length = 1000)
    private String defaultValue;
    @Column(length = 4000)
    private String constraints;
    @Column(name = "enum_values", length = 20000)
    private String enumValues;
    @Column(length = 4000)
    private String description;
    @Column(length = 4000)
    private String annotations;
    @Column(name = "line_number")
    private Integer lineNumber;
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;
    @Column(name = "first_scan_id", nullable = false)
    private UUID firstScanId;
    @Column(name = "changed_scan_id", nullable = false)
    private UUID changedScanId;
    @Column(name = "removed_in_scan_id")
    private UUID removedInScanId;

    protected DiscoveredField() {
    }

    public DiscoveredField(UUID objectId, UUID repositoryId, String name, UUID scanId) {
        this.objectId = objectId;
        this.repositoryId = repositoryId;
        this.name = cut(name, 300);
        this.firstScanId = scanId;
        this.changedScanId = scanId;
    }

    public UUID getId() { return id; }
    public UUID getObjectId() { return objectId; }
    public UUID getRepositoryId() { return repositoryId; }
    public String getName() { return name; }
    public String getSerializedName() { return serializedName; }
    public void setSerializedName(String serializedName) { this.serializedName = cut(serializedName, 300); }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getDataType() { return dataType; }
    public void setDataType(String dataType) { this.dataType = cut(dataType, 500); }
    public String getNormalizedType() { return normalizedType; }
    public void setNormalizedType(String normalizedType) { this.normalizedType = normalizedType; }
    public String getItemType() { return itemType; }
    public void setItemType(String itemType) { this.itemType = itemType; }
    public String getRefTypeName() { return refTypeName; }
    public void setRefTypeName(String refTypeName) { this.refTypeName = cut(refTypeName, 500); }
    public Integer getLengthMax() { return lengthMax; }
    public void setLengthMax(Integer lengthMax) { this.lengthMax = lengthMax; }
    public Integer getLengthMin() { return lengthMin; }
    public void setLengthMin(Integer lengthMin) { this.lengthMin = lengthMin; }
    public Integer getPrecision() { return precision; }
    public void setPrecision(Integer precision) { this.precision = precision; }
    public Integer getScale() { return scale; }
    public void setScale(Integer scale) { this.scale = scale; }
    public boolean isRequired() { return required; }
    public void setRequired(boolean required) { this.required = required; }
    public Boolean getNullable() { return nullable == null ? null : Boolean.valueOf(nullable); }
    public void setNullable(Boolean nullable) { this.nullable = nullable == null ? null : nullable.toString(); }
    public String getDefaultValue() { return defaultValue; }
    public void setDefaultValue(String defaultValue) { this.defaultValue = cut(defaultValue, 1000); }
    public String getConstraints() { return constraints; }
    public void setConstraints(String constraints) { this.constraints = cut(constraints, 4000); }
    public String getEnumValues() { return enumValues; }
    public void setEnumValues(String enumValues) { this.enumValues = cut(enumValues, 20000); }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = cut(description, 4000); }
    public String getAnnotations() { return annotations; }
    public void setAnnotations(String annotations) { this.annotations = cut(annotations, 4000); }
    public Integer getLineNumber() { return lineNumber; }
    public void setLineNumber(Integer lineNumber) { this.lineNumber = lineNumber; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public UUID getFirstScanId() { return firstScanId; }
    public UUID getChangedScanId() { return changedScanId; }
    public void setChangedScanId(UUID changedScanId) { this.changedScanId = changedScanId; }
    public UUID getRemovedInScanId() { return removedInScanId; }
    public void setRemovedInScanId(UUID removedInScanId) { this.removedInScanId = removedInScanId; }
}
