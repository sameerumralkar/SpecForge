package dev.specbuilder.intel.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface CodeRepositories extends JpaRepository<CodeRepository, UUID> {
    Optional<CodeRepository> findByNameIgnoreCase(String name);

    List<CodeRepository> findAllByOrderByNameAsc();
}
