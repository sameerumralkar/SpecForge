package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CanonicalFields extends JpaRepository<CanonicalField, UUID> {
    Optional<CanonicalField> findByScopeKey(String scopeKey);
    List<CanonicalField> findAllByOrderByNameAsc();
    long countByDomainId(UUID domainId);
}
