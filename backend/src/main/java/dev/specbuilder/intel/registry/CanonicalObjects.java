package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CanonicalObjects extends JpaRepository<CanonicalObject, UUID> {
    Optional<CanonicalObject> findByScopeKey(String scopeKey);
    List<CanonicalObject> findAllByOrderByNameAsc();
    long countByDomainId(UUID domainId);
}
