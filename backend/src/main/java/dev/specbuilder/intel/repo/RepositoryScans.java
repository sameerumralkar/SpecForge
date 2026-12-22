package dev.specbuilder.intel.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface RepositoryScans extends JpaRepository<RepositoryScan, UUID> {
    List<RepositoryScan> findByRepositoryIdOrderByRequestedAtDesc(UUID repositoryId);

    List<RepositoryScan> findTop200ByOrderByRequestedAtDesc();

    List<RepositoryScan> findByStatusIn(List<CodeRepository.Status> statuses);

    @org.springframework.data.jpa.repository.Query("select max(s.finishedAt) from RepositoryScan s")
    java.time.Instant lastFinished();

    List<RepositoryScan> findByFinishedAtAfterAndStatusIn(java.time.Instant after, List<CodeRepository.Status> statuses);

    boolean existsByRepositoryIdAndStatusIn(UUID repositoryId, List<CodeRepository.Status> statuses);

    long countByStatus(CodeRepository.Status status);
}
