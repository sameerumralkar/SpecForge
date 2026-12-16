package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CanonicalObjectFields extends JpaRepository<CanonicalObjectField, UUID> {
    List<CanonicalObjectField> findByObjectVersionIdOrderByPosition(UUID objectVersionId);
    List<CanonicalObjectField> findByCanonicalFieldId(UUID canonicalFieldId);
    void deleteByObjectVersionId(UUID objectVersionId);
}
