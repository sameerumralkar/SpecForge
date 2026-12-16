package dev.specbuilder.intel.inventory;

import jakarta.persistence.*;

import java.util.UUID;

/**
 * A relationship the source states: inheritance, composition, arrays, maps, nesting, JPA associations, oneOf/anyOf.
 * {@code toName} is the name as written; {@code toObjectId} is set only when that name resolves to exactly one
 * discovered object of the repository, so a link is never made on a guess.
 */
@Entity
@Table(name = "discovered_relationships")
public class DiscoveredRelationship {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;
    @Column(name = "from_object_id", nullable = false)
    private UUID fromObjectId;
    @Column(name = "to_object_id")
    private UUID toObjectId;
    @Column(name = "to_name", nullable = false, length = 500)
    private String toName;
    @Column(name = "via_field_name", length = 300)
    private String viaFieldName;
    @Column(name = "relationship_type", nullable = false, length = 20)
    private String type;
    @Column(length = 10)
    private String cardinality;
    @Column(name = "relationship_key", nullable = false, length = 1000)
    private String key;
    @Column(name = "first_scan_id", nullable = false)
    private UUID firstScanId;
    @Column(name = "removed_in_scan_id")
    private UUID removedInScanId;

    protected DiscoveredRelationship() {
    }

    public DiscoveredRelationship(UUID repositoryId, UUID fromObjectId, String toName, String viaFieldName, String type, String cardinality,
                                  String key, UUID scanId) {
        this.repositoryId = repositoryId;
        this.fromObjectId = fromObjectId;
        this.toName = DiscoveredObject.cut(toName, 500);
        this.viaFieldName = DiscoveredObject.cut(viaFieldName, 300);
        this.type = type;
        this.cardinality = cardinality;
        this.key = DiscoveredObject.cut(key, 1000);
        this.firstScanId = scanId;
    }

    public UUID getId() { return id; }
    public UUID getRepositoryId() { return repositoryId; }
    public UUID getFromObjectId() { return fromObjectId; }
    public UUID getToObjectId() { return toObjectId; }
    public void setToObjectId(UUID toObjectId) { this.toObjectId = toObjectId; }
    public String getToName() { return toName; }
    public String getViaFieldName() { return viaFieldName; }
    public String getType() { return type; }
    public String getCardinality() { return cardinality; }
    public String getKey() { return key; }
    public UUID getFirstScanId() { return firstScanId; }
    public UUID getRemovedInScanId() { return removedInScanId; }
    public void setRemovedInScanId(UUID removedInScanId) { this.removedInScanId = removedInScanId; }
}
