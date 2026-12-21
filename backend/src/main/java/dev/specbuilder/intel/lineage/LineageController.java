package dev.specbuilder.intel.lineage;

import dev.specbuilder.intel.lineage.LineageService.NodeType;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Lineage, impact analysis and the dashboard. All read-only, under /api/intel, so they need INTEL_VIEW (they show
 * repository content) like the rest of repository intelligence.
 */
@RestController
@RequestMapping("/api/intel")
public class LineageController {

    private final LineageService lineage;
    private final ImpactService impact;
    private final DashboardService dashboard;

    public LineageController(LineageService lineage, ImpactService impact, DashboardService dashboard) {
        this.lineage = lineage;
        this.impact = impact;
        this.dashboard = dashboard;
    }

    /** {@code type}: DISCOVERED_OBJECT, DISCOVERED_FIELD, CANONICAL_FIELD, CANONICAL_OBJECT, PROJECT_FIELD, SPEC_OBJECT or ENDPOINT. */
    @GetMapping("/lineage/{type}/{id}")
    public LineageService.Lineage lineage(@PathVariable NodeType type, @PathVariable UUID id) {
        return lineage.of(type, id);
    }

    @GetMapping("/impact/canonical-versions/{versionId}")
    public ImpactService.Report canonicalVersion(@PathVariable UUID versionId) {
        return impact.canonicalVersion(versionId);
    }

    @GetMapping("/impact/scans/{scanId}")
    public List<ImpactService.ScanChange> scan(@PathVariable UUID scanId) {
        return impact.scanChanges(scanId);
    }

    @GetMapping("/impact/discovered-changes/{changeId}")
    public ImpactService.Report discoveredChange(@PathVariable UUID changeId) {
        return impact.discoveredChange(changeId);
    }

    @GetMapping("/impact/spec-changes/{changeId}")
    public ImpactService.Report specChange(@PathVariable UUID changeId) {
        return impact.specChange(changeId);
    }

    @GetMapping("/dashboard")
    public DashboardService.Dashboard dashboard() {
        return dashboard.get();
    }
}
