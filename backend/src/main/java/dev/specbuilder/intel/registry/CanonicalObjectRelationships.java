package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CanonicalObjectRelationships extends JpaRepository<CanonicalObjectRelationship, UUID> {
    List<CanonicalObjectRelationship> findByObjectVersionIdOrderByPosition(UUID objectVersionId);
    List<CanonicalObjectRelationship> findByTargetObjectId(UUID targetObjectId);
    void deleteByObjectVersionId(UUID objectVersionId);
}
