package dev.specbuilder.intel.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface DiscoveredFields extends JpaRepository<DiscoveredField, UUID>, JpaSpecificationExecutor<DiscoveredField> {
    List<DiscoveredField> findByObjectIdOrderByPosition(UUID objectId);

    List<DiscoveredField> findByObjectIdIn(Collection<UUID> objectIds);

    List<DiscoveredField> findByRepositoryIdAndRemovedInScanIdIsNull(UUID repositoryId);

    long countByRemovedInScanIdIsNull();

    long countByRepositoryIdAndRemovedInScanIdIsNull(UUID repositoryId);
}
