package dev.specbuilder.intel.analysis;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Spring Data access to review decisions. */
public interface ReviewDecisions extends JpaRepository<ReviewDecision, UUID> {
    List<ReviewDecision> findBySubjectIdOrderByDecidedAtDesc(UUID subjectId);

    List<ReviewDecision> findTop200ByOrderByDecidedAtDesc();
}
