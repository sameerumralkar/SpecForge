package dev.specbuilder.intel.analysis;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Spring Data access to field mapping candidates. */
public interface FieldMappingCandidates extends JpaRepository<FieldMappingCandidate, UUID>, JpaSpecificationExecutor<FieldMappingCandidate> {
    List<FieldMappingCandidate> findBySourceFieldIdInOrTargetFieldIdIn(Collection<UUID> a, Collection<UUID> b);

    long countByStatus(FieldMappingCandidate.Status status);
}
