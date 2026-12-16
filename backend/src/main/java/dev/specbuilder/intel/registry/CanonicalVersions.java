package dev.specbuilder.intel.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CanonicalVersions extends JpaRepository<CanonicalVersion, UUID> {
    Optional<CanonicalVersion> findBySubjectIdAndVersion(UUID subjectId, int version);
    List<CanonicalVersion> findBySubjectIdOrderByVersionDesc(UUID subjectId);
    List<CanonicalVersion> findByStatusOrderBySubmittedAtAsc(CanonicalVersion.Status status);
    List<CanonicalVersion> findAllByOrderByUpdatedAtDesc();
}
