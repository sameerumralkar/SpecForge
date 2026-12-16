package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldMappings extends JpaRepository<FieldMapping, UUID> {
    List<FieldMapping> findByCanonicalId(UUID canonicalId);
    List<FieldMapping> findByDiscoveredId(UUID discoveredId);
    Optional<FieldMapping> findByDiscoveredIdAndCanonicalId(UUID discoveredId, UUID canonicalId);
    List<FieldMapping> findByStatus(Mapping.Status status);
}
