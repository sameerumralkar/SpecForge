package dev.specbuilder.intel.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Consumer;

/**
 * Stores what an analysis run produced, respecting what people decided: an OPEN candidate is updated (or dropped when no
 * longer similar); a REJECTED one stays rejected and hidden while its evidence is the same, and comes back OPEN (with a
 * note) when the evidence changes; an ACCEPTED one stays accepted, flagged when its source has changed since.
 */
@Service
public class AnalysisStore {

    public record Stored(int fieldCandidates, int objectCandidates, int resurfaced) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private final AnalysisRuns runs;
    private final FieldMappingCandidates fieldCandidates;
    private final ObjectMappingCandidates objectCandidates;

    public AnalysisStore(AnalysisRuns runs, FieldMappingCandidates fieldCandidates, ObjectMappingCandidates objectCandidates) {
        this.runs = runs;
        this.fieldCandidates = fieldCandidates;
        this.objectCandidates = objectCandidates;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void start(UUID runId) {
        runs.findById(runId).ifPresent(r -> {
            r.setStatus(AnalysisRun.Status.RUNNING);
            r.setStartedAt(Instant.now());
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(UUID runId, AnalysisRun.Status status, String message, Consumer<AnalysisRun> more) {
        runs.findById(runId).ifPresent(r -> {
            r.setStatus(status);
            r.setFinishedAt(Instant.now());
            r.setMessage(message);
            if (more != null) more.accept(r);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Stored save(UUID runId, AnalysisService.Result result) {
        int resurfaced = 0;
        Map<String, FieldMappingCandidate> existing = new HashMap<>();
        for (FieldMappingCandidate c : fieldCandidates.findAll()) if (c.getTargetFieldId() != null) existing.put(c.getPairKey(), c);
        for (Map.Entry<String, AnalysisService.Produced> e : result.fieldCandidates().entrySet()) {
            AnalysisService.Produced p = e.getValue();
            FieldMappingCandidate c = existing.remove(e.getKey());
            boolean isNew = c == null;
            if (isNew) c = new FieldMappingCandidate(e.getKey(), p.a(), p.b());
            else {
                FieldMappingCandidate.Status before = c.getStatus();
                if (!transition(c.getStatus(), c.getEvidenceHash(), p.evidenceHash(), c.getDecidedAt(), c::setStatus, c::setStatusNote)) continue;
                if (before == FieldMappingCandidate.Status.REJECTED) resurfaced++;
            }
            c.setScore(p.match().score());
            c.setConfidence(p.match().confidence().name());
            c.setEvidence(AnalysisService.JSON.writeValueAsString(p.match().evidence()));
            c.setConflicts(p.match().conflicts().isEmpty() ? null : cut(AnalysisService.JSON.writeValueAsString(p.match().conflicts()), 4000));
            c.setEvidenceHash(p.evidenceHash());
            c.setProposedCanonicalName(p.proposedName());
            c.setAnalysisRunId(runId);
            c.touch();
            if (isNew) fieldCandidates.save(c);
        }
        // No longer similar: open candidates go; decided ones are kept with their decision.
        for (FieldMappingCandidate c : existing.values()) if (c.getStatus() == FieldMappingCandidate.Status.OPEN) fieldCandidates.delete(c);

        Map<String, ObjectMappingCandidate> existingObjects = new HashMap<>();
        for (ObjectMappingCandidate c : objectCandidates.findAll()) if (c.getTargetObjectId() != null) existingObjects.put(c.getPairKey(), c);
        for (Map.Entry<String, AnalysisService.ProducedObject> e : result.objectCandidates().entrySet()) {
            AnalysisService.ProducedObject p = e.getValue();
            ObjectMappingCandidate c = existingObjects.remove(e.getKey());
            boolean isNew = c == null;
            if (isNew) c = new ObjectMappingCandidate(e.getKey(), p.a(), p.b());
            else {
                FieldMappingCandidate.Status before = c.getStatus();
                if (!transition(c.getStatus(), c.getEvidenceHash(), p.evidenceHash(), c.getDecidedAt(), c::setStatus, c::setStatusNote)) continue;
                if (before == FieldMappingCandidate.Status.REJECTED) resurfaced++;
            }
            ObjectMatcher.Match m = p.match();
            c.setClassification(m.classification().name());
            c.setScore(m.score());
            Map<String, Object> matches = new LinkedHashMap<>();
            matches.put("matched", m.matched());
            matches.put("onlySource", m.onlySource());
            matches.put("onlyTarget", m.onlyTarget());
            c.setFieldMatches(AnalysisService.JSON.writeValueAsString(matches));
            c.setConflicts(m.conflicts().isEmpty() ? null : cut(AnalysisService.JSON.writeValueAsString(m.conflicts()), 20000));
            c.setEvidence(AnalysisService.JSON.writeValueAsString(m.evidence()));
            c.setRecommendation(m.recommendation());
            c.setConsolidate(m.consolidate());
            c.setEvidenceHash(p.evidenceHash());
            c.setAnalysisRunId(runId);
            c.touch();
            if (isNew) objectCandidates.save(c);
        }
        for (ObjectMappingCandidate c : existingObjects.values()) if (c.getStatus() == FieldMappingCandidate.Status.OPEN) objectCandidates.delete(c);
        return new Stored(result.fieldCandidates().size(), result.objectCandidates().size(), resurfaced);
    }

    /** Applies the rules for a candidate already decided; false: leave it exactly as it is. */
    private static boolean transition(FieldMappingCandidate.Status status, String oldHash, String newHash, Instant decidedAt,
                                      Consumer<FieldMappingCandidate.Status> setStatus, Consumer<String> setNote) {
        boolean same = Objects.equals(oldHash, newHash);
        String when = decidedAt == null ? "" : " on " + DAY.format(decidedAt);
        return switch (status) {
            case OPEN -> true;
            case REJECTED -> {
                if (same) yield false; // stays rejected, and out of the way
                setStatus.accept(FieldMappingCandidate.Status.OPEN);
                setNote.accept("Back for review: the source changed since it was rejected" + when + ".");
                yield true;
            }
            case ACCEPTED -> {
                if (same) yield false;
                setNote.accept("The source changed since it was accepted" + when + ": check it still holds.");
                yield true;
            }
        };
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
