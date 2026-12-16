package dev.specbuilder.intel.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Spring Data access (see the entity's description). */
public interface DiscoveredChanges extends JpaRepository<DiscoveredChange, UUID> {
    List<DiscoveredChange> findBySubjectIdOrderByCreatedAtDesc(UUID subjectId);

    List<DiscoveredChange> findByObjectIdOrderByCreatedAtDesc(UUID objectId);

    List<DiscoveredChange> findByScanIdOrderBySubjectTypeAscChangeTypeAsc(UUID scanId);

    @Query("select c.changeType, c.subjectType, count(c) from DiscoveredChange c where c.scanId = ?1 group by c.changeType, c.subjectType")
    List<Object[]> countsForScan(UUID scanId);
}
