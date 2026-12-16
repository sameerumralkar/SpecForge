package dev.specbuilder.intel.analysis;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Spring Data access to analysis runs. */
public interface AnalysisRuns extends JpaRepository<AnalysisRun, UUID> {
    List<AnalysisRun> findTop50ByOrderByRequestedAtDesc();

    List<AnalysisRun> findByStatusIn(List<AnalysisRun.Status> statuses);
}
