package dev.specbuilder.intel.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface DiscoveredObjects extends JpaRepository<DiscoveredObject, UUID>, JpaSpecificationExecutor<DiscoveredObject> {
    List<DiscoveredObject> findByArtifactId(UUID artifactId);

    List<DiscoveredObject> findByRepositoryIdAndRemovedInScanIdIsNull(UUID repositoryId);

    List<DiscoveredObject> findByRepositoryId(UUID repositoryId);

    long countByRemovedInScanIdIsNull();

    long countByRepositoryIdAndRemovedInScanIdIsNull(UUID repositoryId);
}
