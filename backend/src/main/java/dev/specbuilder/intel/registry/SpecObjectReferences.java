package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpecObjectReferences extends JpaRepository<SpecObjectReference, UUID> {
    List<SpecObjectReference> findByProjectId(UUID projectId);
    List<SpecObjectReference> findByCanonicalObjectId(UUID canonicalObjectId);
    Optional<SpecObjectReference> findByPayloadId(UUID payloadId);
}
