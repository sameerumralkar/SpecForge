package dev.specbuilder.intel.analysis;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

/** Spring Data access to object mapping candidates. */
public interface ObjectMappingCandidates extends JpaRepository<ObjectMappingCandidate, UUID>, JpaSpecificationExecutor<ObjectMappingCandidate> {
    List<ObjectMappingCandidate> findBySourceObjectIdOrTargetObjectId(UUID a, UUID b);

    long countByStatus(FieldMappingCandidate.Status status);
}
