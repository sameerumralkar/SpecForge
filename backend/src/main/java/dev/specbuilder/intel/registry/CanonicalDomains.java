package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CanonicalDomains extends JpaRepository<CanonicalDomain, UUID> {
    Optional<CanonicalDomain> findByNameKey(String nameKey);
    List<CanonicalDomain> findAllByOrderByNameAsc();
}
