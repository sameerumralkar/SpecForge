package dev.specbuilder.intel.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface DiscoveredRelationships extends JpaRepository<DiscoveredRelationship, UUID> {
    List<DiscoveredRelationship> findByFromObjectIdIn(Collection<UUID> objectIds);

    List<DiscoveredRelationship> findByRepositoryIdAndRemovedInScanIdIsNull(UUID repositoryId);

    List<DiscoveredRelationship> findByFromObjectIdAndRemovedInScanIdIsNull(UUID objectId);

    List<DiscoveredRelationship> findByToObjectIdAndRemovedInScanIdIsNull(UUID objectId);
}
