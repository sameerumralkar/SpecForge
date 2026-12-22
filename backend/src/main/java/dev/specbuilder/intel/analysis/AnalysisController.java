package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.analysis.ReviewService.*;
import dev.specbuilder.security.Access;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Semantic analysis and review: runs, field and object candidates, decisions, merges, duplicate groups and the
 * workbench. Reading needs INTEL_VIEW; running the analysis and deciding needs STANDARDS_REVIEW (see AccessRules).
 */
@RestController
@RequestMapping("/api/intel/analysis")
public class AnalysisController {

    private final AnalysisService analysis;
    private final ReviewService review;
    private final Access access;

    public AnalysisController(AnalysisService analysis, ReviewService review, Access access) {
        this.analysis = analysis;
        this.review = review;
        this.access = access;
    }

    @PostMapping("/runs")
    public ResponseEntity<AnalysisRun> run() {
        return ResponseEntity.accepted().body(analysis.request(access.username()));
    }

    /** The stored analysis, and whether scans since have changed what it compared. Doesn't run anything. */
    @GetMapping("/status")
    public AnalysisService.Status status() {
        return analysis.status();
    }

    @GetMapping("/runs")
    public List<AnalysisRun> runs() {
        return review.runs();
    }

    @GetMapping("/field-candidates")
    public PageView<FieldCandidateRow> fieldCandidates(@RequestParam(required = false) String q, @RequestParam(required = false) String confidence,
                                                       @RequestParam(defaultValue = "OPEN") String status, @RequestParam(required = false) UUID repositoryId,
                                                       @RequestParam(defaultValue = "false") boolean includeRemoved,
                                                       @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return review.fieldCandidates(q, confidence, status.equals("ANY") ? null : status, repositoryId, includeRemoved, page, size);
    }

    @GetMapping("/field-candidates/{id}")
    public FieldCandidateDetail fieldCandidate(@PathVariable UUID id) {
        return review.fieldCandidate(id);
    }

    @PostMapping("/field-candidates/{id}/decision")
    public FieldCandidateDetail decideField(@PathVariable UUID id, @RequestBody DecisionRequest request) {
        return review.decideField(id, request);
    }

    @PostMapping("/field-merges")
    public List<FieldCandidateRow> merge(@RequestBody MergeRequest request) {
        return review.merge(request);
    }

    @GetMapping("/object-candidates")
    public PageView<ObjectCandidateRow> objectCandidates(@RequestParam(required = false) String q, @RequestParam(required = false) String classification,
                                                         @RequestParam(defaultValue = "OPEN") String status, @RequestParam(required = false) UUID repositoryId,
                                                         @RequestParam(defaultValue = "false") boolean includeRemoved,
                                                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return review.objectCandidates(q, classification, status.equals("ANY") ? null : status, repositoryId, includeRemoved, page, size);
    }

    @GetMapping("/object-candidates/{id}")
    public ObjectCandidateDetail objectCandidate(@PathVariable UUID id) {
        return review.objectCandidate(id);
    }

    @PostMapping("/object-candidates/{id}/decision")
    public ObjectCandidateDetail decideObject(@PathVariable UUID id, @RequestBody DecisionRequest request) {
        return review.decideObject(id, request);
    }

    @GetMapping("/duplicates")
    public List<DuplicateGroup> duplicates(@RequestParam(required = false) UUID repositoryId) {
        return review.duplicates(repositoryId);
    }

    /** The tree's top level: one page of groups, without their members. */
    @GetMapping("/duplicate-groups")
    public ReviewService.PageView<ReviewService.DuplicateSummary> duplicateGroups(@RequestParam(required = false) UUID repositoryId,
                                                                                 @RequestParam(defaultValue = "false") boolean crossRepository,
                                                                                 @RequestParam(required = false) String q,
                                                                                 @RequestParam(defaultValue = "0") int page,
                                                                                 @RequestParam(defaultValue = "50") int size) {
        return review.duplicateSummaries(repositoryId, crossRepository, q, page, size);
    }

    /** One group opened: its fields, by repository. */
    @GetMapping("/duplicate-groups/{key}")
    public ReviewService.DuplicateDetail duplicateGroup(@PathVariable String key) {
        return review.duplicate(key);
    }

    @GetMapping("/workbench/{objectId}")
    public Workbench workbench(@PathVariable UUID objectId) {
        return review.workbench(objectId);
    }
}
