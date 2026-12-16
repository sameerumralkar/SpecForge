package dev.specbuilder.intel.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface SourceArtifacts extends JpaRepository<SourceArtifact, UUID> {
    List<SourceArtifact> findByRepositoryId(UUID repositoryId);

    Optional<SourceArtifact> findByRepositoryIdAndPath(UUID repositoryId, String path);
}
