package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ObjectMappings extends JpaRepository<ObjectMapping, UUID> {
    List<ObjectMapping> findByCanonicalId(UUID canonicalId);
    List<ObjectMapping> findByDiscoveredId(UUID discoveredId);
    Optional<ObjectMapping> findByDiscoveredIdAndCanonicalId(UUID discoveredId, UUID canonicalId);
    List<ObjectMapping> findByStatus(Mapping.Status status);
}
