package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.intel.analysis.Profiles.FieldProfile;
import dev.specbuilder.intel.analysis.Profiles.ObjectProfile;
import dev.specbuilder.intel.inventory.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * The semantic analysis: compares every live discovered field with the fields that share a word with it, and every
 * object with the objects its fields match, and keeps what is similar enough as candidates, with their evidence. Runs
 * in the background, one at a time; after each scan that changed the inventory, and when asked. Decisions already
 * taken are respected: a rejected candidate stays rejected until its source evidence changes.
 */
@Service
public class AnalysisService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisService.class);
    static final JsonMapper JSON = JsonMapper.builder().build();
    /** Words so common that grouping by them alone compares nearly everything with everything. */
    private static final int MAX_BLOCK = 3000;
    /**
     * The most matches kept for one field: its strongest. A pair stays if it is among the strongest of either field.
     * Without a limit, a name shared by many objects (1,500 entities each with a status) yields a match for every pair,
     * over a million, more than memory holds or anyone can review; grouping still joins them through the links kept.
     */
    static final int MAX_MATCHES_PER_FIELD = 25;

    private final DiscoveredObjects objects;
    private final DiscoveredFields fields;
    private final DiscoveredRelationships relationships;
    private final AnalysisRuns runs;
    private final AnalysisStore store;
    private final TaskExecutor executor;
    private final IntelProperties properties;
    private final List<SemanticAdvisor> advisors;
    private final dev.specbuilder.intel.repo.RepositoryScans scans;
    private final dev.specbuilder.intel.repo.CodeRepositories repositories;

    public AnalysisService(DiscoveredObjects objects, DiscoveredFields fields, DiscoveredRelationships relationships, AnalysisRuns runs,
                           AnalysisStore store, @Qualifier("analysisExecutor") TaskExecutor executor, IntelProperties properties,
                           List<SemanticAdvisor> advisors, dev.specbuilder.intel.repo.RepositoryScans scans,
                           dev.specbuilder.intel.repo.CodeRepositories repositories) {
        this.scans = scans;
        this.repositories = repositories;
        this.objects = objects;
        this.fields = fields;
        this.relationships = relationships;
        this.runs = runs;
        this.store = store;
        this.executor = executor;
        this.properties = properties;
        this.advisors = advisors;
    }

    /** Queues a run, unless one is already waiting (it will see the latest inventory). */
    public synchronized AnalysisRun request(String requestedBy) {
        Optional<AnalysisRun> waiting = runs.findByStatusIn(List.of(AnalysisRun.Status.QUEUED)).stream().findFirst();
        if (waiting.isPresent()) return waiting.get();
        AnalysisRun run = runs.save(new AnalysisRun(requestedBy));
        UUID id = run.getId();
        executor.execute(() -> {
            MDC.put("requestId", "analysis-" + id.toString().substring(0, 8));
            try {
                run(id);
            } catch (RuntimeException e) {
                log.error("Semantic analysis failed", e);
                store.finish(id, AnalysisRun.Status.FAILED, "Failed: " + e.getMessage(), null);
            } finally {
                MDC.clear();
            }
        });
        return run;
    }

    /**
     * The stored analysis and whether it is out of date: the latest run, the last one that succeeded, and the scans that
     * changed the inventory since that one started (which it may not have seen). Nothing is run.
     */
    public record Status(AnalysisRun latest, AnalysisRun lastSucceeded, boolean outOfDate, int scansSince, List<String> repositories,
                         boolean runsAfterScans) {
    }

    @Transactional(readOnly = true)
    public Status status() {
        List<AnalysisRun> recent = runs.findTop50ByOrderByRequestedAtDesc();
        AnalysisRun latest = recent.isEmpty() ? null : recent.getFirst();
        AnalysisRun succeeded = recent.stream().filter(r -> r.getStatus() == AnalysisRun.Status.SUCCEEDED).findFirst().orElse(null);
        Instant since = succeeded == null || succeeded.getStartedAt() == null ? Instant.EPOCH : succeeded.getStartedAt();
        List<dev.specbuilder.intel.repo.RepositoryScan> changed = scans.findByFinishedAtAfterAndStatusIn(since,
                        List.of(dev.specbuilder.intel.repo.CodeRepository.Status.SUCCEEDED, dev.specbuilder.intel.repo.CodeRepository.Status.PARTIAL))
                .stream().filter(s -> s.getObjectsAdded() + s.getObjectsChanged() + s.getObjectsRemoved() + s.getFieldsAdded()
                        + s.getFieldsChanged() + s.getFieldsRemoved() > 0).toList();
        Set<UUID> repoIds = new LinkedHashSet<>();
        changed.forEach(s -> repoIds.add(s.getRepositoryId()));
        List<String> names = repoIds.stream().map(id -> repositories.findById(id).map(dev.specbuilder.intel.repo.CodeRepository::getName).orElse(null))
                .filter(Objects::nonNull).sorted().toList();
        return new Status(latest, succeeded, !changed.isEmpty(), changed.size(), names, properties.isAnalyseAfterScan());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        for (AnalysisRun r : runs.findByStatusIn(List.of(AnalysisRun.Status.QUEUED, AnalysisRun.Status.RUNNING))) {
            store.finish(r.getId(), AnalysisRun.Status.FAILED, "Interrupted by a restart. Run the analysis again.", null);
        }
    }

    // ================================================================== a run

    /** What a run produced, before it is stored. */
    record Result(Map<String, Produced> fieldCandidates, Map<String, ProducedObject> objectCandidates, int fieldsCompared, int pairs) {
    }

    record Produced(UUID a, UUID b, FieldMatcher.Match match, String evidenceHash, String proposedName) {
    }

    record ProducedObject(UUID a, UUID b, ObjectMatcher.Match match, String evidenceHash) {
    }

    void run(UUID runId) {
        long started = System.nanoTime();
        store.start(runId);
        Map<UUID, ObjectProfile> objectProfiles = new HashMap<>();
        List<FieldProfile> profiles = profiles(objectProfiles);
        Result result = analyse(profiles, objectProfiles);
        AnalysisStore.Stored stored = store.save(runId, result);
        String message = String.format("%d fields compared in %d pairs: %d field candidates, %d object candidates (%d back on new evidence)",
                result.fieldsCompared(), result.pairs(), stored.fieldCandidates(), stored.objectCandidates(), stored.resurfaced());
        store.finish(runId, AnalysisRun.Status.SUCCEEDED, message, r -> {
            r.setFieldsCompared(result.fieldsCompared());
            r.setPairsEvaluated(result.pairs());
            r.setFieldCandidates(stored.fieldCandidates());
            r.setObjectCandidates(stored.objectCandidates());
            r.setResurfaced(stored.resurfaced());
        });
        log.info("Semantic analysis done in {} ms: {}", (System.nanoTime() - started) / 1_000_000, message);
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<FieldProfile> profiles(Map<UUID, ObjectProfile> objectProfilesOut) {
        Map<UUID, DiscoveredObject> live = new HashMap<>();
        for (DiscoveredObject o : objects.findAll()) if (o.getRemovedInScanId() == null) live.put(o.getId(), o);
        Map<UUID, Set<String>> usage = new HashMap<>();
        Map<UUID, List<String>> enumValues = new HashMap<>();
        for (DiscoveredObject o : live.values()) {
            Set<String> u = new TreeSet<>();
            List<String> values = List.of();
            if (o.getMetadata() != null) {
                Map<String, Object> meta = JSON.readValue(o.getMetadata(), Map.class);
                Object facts = meta.get("facts");
                if (facts instanceof Map<?, ?> f) {
                    if (f.get("apiUsage") instanceof List<?> l) for (Object x : l) {
                        String s = String.valueOf(x);
                        if (s.contains("(request")) u.add("request");
                        if (s.contains("(response")) u.add("response");
                    }
                    if (f.get("enumValues") instanceof List<?> l) values = l.stream().map(String::valueOf).toList();
                }
            }
            usage.put(o.getId(), u);
            enumValues.put(o.getId(), values);
        }
        Map<UUID, List<FieldProfile>> byObject = new HashMap<>();
        List<FieldProfile> out = new ArrayList<>();
        for (DiscoveredField f : fields.findAll()) {
            if (f.getRemovedInScanId() != null) continue;
            DiscoveredObject o = live.get(f.getObjectId());
            if (o == null) continue;
            Map<String, Object> constraints = f.getConstraints() == null ? Map.of() : JSON.readValue(f.getConstraints(), Map.class);
            List<String> values = f.getEnumValues() == null ? List.of() : JSON.readValue(f.getEnumValues(), List.class);
            Set<String> u = usage.getOrDefault(o.getId(), Set.of());
            String key = f.getContentHash() + "|" + o.getName() + "|" + o.getBusinessDomain() + "|" + u;
            FieldProfile p = new FieldProfile(f.getId(), f.getName(), f.getSerializedName(), f.getNormalizedType(), f.getItemType(),
                    f.getRefTypeName(), f.getLengthMin(), f.getLengthMax(), f.getPrecision(), f.getScale(), f.isRequired(), f.getNullable(),
                    constraints, values, f.getDescription(), o.getId(), o.getName(), o.getBusinessDomain(), o.getRepositoryId(), u, key);
            out.add(p);
            byObject.computeIfAbsent(o.getId(), k -> new ArrayList<>()).add(p);
        }
        Map<UUID, Set<String>> refs = new HashMap<>();
        for (DiscoveredRelationship rel : relationships.findAll()) {
            if (rel.getRemovedInScanId() == null) refs.computeIfAbsent(rel.getFromObjectId(), k -> new HashSet<>()).add(rel.getToName());
        }
        for (DiscoveredObject o : live.values()) {
            List<FieldProfile> fs = byObject.getOrDefault(o.getId(), List.of());
            String key = o.getContentHash() + "|" + String.join(",", fs.stream().map(FieldProfile::evidenceKey).sorted().toList());
            objectProfilesOut.put(o.getId(), new ObjectProfile(o.getId(), o.getName(), o.getObjectType(), o.getBusinessDomain(), o.getRepositoryId(),
                    o.getDescription(), enumValues.getOrDefault(o.getId(), List.of()), fs, refs.getOrDefault(o.getId(), Set.of()), key));
        }
        return out;
    }

    /** Pure: the candidates for these profiles. */
    Result analyse(List<FieldProfile> profiles, Map<UUID, ObjectProfile> objectProfiles) {
        // Group fields by the words of their names (a bare "id" also by its object's first word).
        Map<String, List<FieldProfile>> blocks = new TreeMap<>();
        Map<UUID, Set<String>> keysOf = new HashMap<>();
        for (FieldProfile p : profiles) {
            Set<String> keys = new HashSet<>(FieldMatcher.concepts(NameTokens.expand(p.name())));
            List<String> obj = FieldMatcher.concepts(NameTokens.expand(p.objectName()));
            if (keys.size() <= 1 && !obj.isEmpty()) keys.add(obj.getFirst());
            for (String k : keys) blocks.computeIfAbsent(k, x -> new ArrayList<>()).add(p);
            keysOf.put(p.id(), keys);
        }
        // Each field keeps its strongest matches only (weakest first in its queue, so the weakest is dropped).
        Comparator<Produced> weakerFirst = Comparator.comparingDouble((Produced p) -> p.match().score())
                .thenComparing((Produced p) -> pairKey(p.a(), p.b()), Comparator.reverseOrder());
        Map<UUID, PriorityQueue<Produced>> strongest = new HashMap<>();
        int pairs = 0;
        boolean useAdvisors = properties.getAi().isEnabled() && !advisors.isEmpty();
        for (Map.Entry<String, List<FieldProfile>> e : blocks.entrySet()) {
            List<FieldProfile> block = e.getValue();
            if (block.size() < 2 || block.size() > MAX_BLOCK) continue;
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    FieldProfile a = block.get(i), b = block.get(j);
                    if (a.objectId().equals(b.objectId())) continue;
                    // A pair sharing several words is compared once: in the first block (by word) they share.
                    if (!e.getKey().equals(firstShared(keysOf.get(a.id()), keysOf.get(b.id())))) continue;
                    pairs++;
                    FieldMatcher.Match m = FieldMatcher.compare(a, b);
                    if (useAdvisors && m.confidence() != null) m = advise(a, b, m);
                    if (m.confidence() == null) continue;
                    FieldProfile first = a.id().compareTo(b.id()) < 0 ? a : b, second = first == a ? b : a;
                    Produced p = new Produced(first.id(), second.id(), m, sha(first.evidenceKey() + "||" + second.evidenceKey()), null);
                    keep(strongest.computeIfAbsent(a.id(), k -> new PriorityQueue<>(weakerFirst)), p, weakerFirst);
                    keep(strongest.computeIfAbsent(b.id(), k -> new PriorityQueue<>(weakerFirst)), p, weakerFirst);
                }
            }
        }
        Map<String, Produced> produced = new HashMap<>();
        for (PriorityQueue<Produced> q : strongest.values()) for (Produced p : q) produced.putIfAbsent(pairKey(p.a(), p.b()), p);
        strongest.clear();
        // Proposed canonical names: one per group of fields linked by medium or high matches.
        Map<UUID, FieldProfile> byId = new HashMap<>();
        profiles.forEach(p -> byId.put(p.id(), p));
        Map<UUID, List<String>> words = new HashMap<>();
        Map<UUID, List<FieldProfile>> groups = group(produced.values(), (x, y) -> FieldMatcher.differ(
                words.computeIfAbsent(x, k -> NameTokens.expand(byId.get(k).name())), byId.get(x).objectName(),
                words.computeIfAbsent(y, k -> NameTokens.expand(byId.get(k).name())), byId.get(y).objectName()), byId);
        Map<UUID, String> nameOf = new HashMap<>();
        Map<UUID, UUID> groupOf = new HashMap<>();
        for (Map.Entry<UUID, List<FieldProfile>> g : groups.entrySet()) {
            String name = canonicalName(g.getValue());
            for (FieldProfile p : g.getValue()) {
                nameOf.put(p.id(), name);
                groupOf.put(p.id(), g.getKey());
            }
        }
        Map<String, Produced> named = new HashMap<>();
        produced.forEach((k, p) -> {
            // Same group: the group's name. Different groups (kept apart because some of their fields differ): no shared
            // name, the reviewer decides. Neither grouped (a weak match): a name of its own.
            String ga = nameOf.get(p.a()), gb = nameOf.get(p.b());
            String n = ga != null && gb != null ? (groupOf.get(p.a()).equals(groupOf.get(p.b())) ? ga : null)
                    : canonicalName(List.of(byId.get(p.a()), byId.get(p.b())));
            named.put(k, new Produced(p.a(), p.b(), p.match(), p.evidenceHash(), n));
        });

        // Objects: those whose fields match (medium or better), and enums that share values.
        Set<String> objectPairs = new HashSet<>();
        for (Produced p : produced.values()) {
            if (p.match().confidence() == FieldMatcher.Confidence.LOW) continue;
            UUID oa = byId.get(p.a()).objectId(), ob = byId.get(p.b()).objectId();
            if (!oa.equals(ob)) objectPairs.add(pairKey(oa, ob));
        }
        Map<String, List<ObjectProfile>> enumBlocks = new HashMap<>();
        for (ObjectProfile o : objectProfiles.values()) {
            for (String v : o.enumValues()) enumBlocks.computeIfAbsent(v.toUpperCase(Locale.ROOT), x -> new ArrayList<>()).add(o);
        }
        for (List<ObjectProfile> b : enumBlocks.values()) {
            if (b.size() > MAX_BLOCK) continue;
            for (int i = 0; i < b.size(); i++) for (int j = i + 1; j < b.size(); j++) {
                if (!b.get(i).id().equals(b.get(j).id())) objectPairs.add(pairKey(b.get(i).id(), b.get(j).id()));
            }
        }
        Map<String, ProducedObject> producedObjects = new HashMap<>();
        for (String pair : objectPairs) {
            String[] ids = pair.split("\\|");
            ObjectProfile a = objectProfiles.get(UUID.fromString(ids[0])), b = objectProfiles.get(UUID.fromString(ids[1]));
            if (a == null || b == null) continue;
            ObjectMatcher.Match m = ObjectMatcher.compare(a, b);
            if (m.classification() == ObjectMatcher.Classification.NOT_EQUIVALENT) continue;
            producedObjects.put(pair, new ProducedObject(a.id(), b.id(), m, sha(a.evidenceKey() + "||" + b.evidenceKey())));
        }
        return new Result(named, producedObjects, profiles.size(), pairs);
    }

    /** An adviser's opinion becomes one more, inferred, piece of evidence; it can lower or raise confidence by one step at most. */
    private FieldMatcher.Match advise(FieldProfile a, FieldProfile b, FieldMatcher.Match m) {
        for (SemanticAdvisor adv : advisors) {
            if (adv.external() && !properties.getAi().isAllowExternal()) continue;
            Optional<SemanticAdvisor.Advice> advice = adv.advise(a, b);
            if (advice.isEmpty()) continue;
            List<FieldMatcher.Evidence> ev = new ArrayList<>(m.evidence());
            ev.add(new FieldMatcher.Evidence("advisor", advice.get().score(), 0, adv.name() + " (inferred): " + advice.get().reason()));
            return new FieldMatcher.Match(m.score(), m.confidence(), ev, m.conflicts(), m.blockedBy());
        }
        return m;
    }

    /**
     * The name a group of equivalent fields could share: one written in full words (no abbreviations), used most often,
     * shortest; e.g. customerId for customerId, custId and customerIdentifier.
     */
    static String canonicalName(List<FieldProfile> group) {
        Map<String, Integer> counts = new HashMap<>();
        for (FieldProfile p : group) {
            List<String> words = NameTokens.expand(p.name());
            counts.merge(NameTokens.camel(words), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<String, Integer> e) -> -e.getValue())
                        .thenComparing(e -> e.getKey().length()).thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey).findFirst().orElse(group.getFirst().name());
    }

    /**
     * Groups fields linked by medium or high matches, strongest first; two groups are never joined when any of their
     * fields are known to differ (so street matching both line1 and line2 does not make line1 and line2 one thing).
     */
    static Map<UUID, List<FieldProfile>> group(Collection<Produced> produced, java.util.function.BiPredicate<UUID, UUID> differ,
                                               Map<UUID, FieldProfile> byId) {
        List<Produced> links = produced.stream().filter(p -> p.match().confidence() != FieldMatcher.Confidence.LOW)
                .sorted(Comparator.comparingDouble((Produced p) -> -p.match().score()).thenComparing(p -> pairKey(p.a(), p.b()))).toList();
        Map<UUID, Set<UUID>> members = new HashMap<>();
        for (Produced p : links) {
            Set<UUID> ga = members.computeIfAbsent(p.a(), k -> new HashSet<>(Set.of(k)));
            Set<UUID> gb = members.computeIfAbsent(p.b(), k -> new HashSet<>(Set.of(k)));
            if (ga == gb) continue;
            boolean clash = false;
            for (UUID x : ga) {
                for (UUID y : gb) if (differ.test(x, y)) { clash = true; break; }
                if (clash) break;
            }
            if (clash) continue;
            ga.addAll(gb);
            for (UUID y : gb) members.put(y, ga);
        }
        Map<UUID, List<FieldProfile>> out = new HashMap<>();
        Set<Set<UUID>> done = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Set<UUID> g : members.values()) {
            if (!done.add(g)) continue;
            UUID root = g.stream().min(Comparator.naturalOrder()).orElseThrow();
            out.put(root, g.stream().map(byId::get).toList());
        }
        return out;
    }

    /** Keeps {@code p} if it is among the field's strongest {@link #MAX_MATCHES_PER_FIELD} matches. */
    private static void keep(PriorityQueue<Produced> q, Produced p, Comparator<Produced> weakerFirst) {
        if (q.size() < MAX_MATCHES_PER_FIELD) q.add(p);
        else if (weakerFirst.compare(p, q.peek()) > 0) {
            q.poll();
            q.add(p);
        }
    }

    /** The first word (alphabetically) two fields' blocks share. */
    private static String firstShared(Set<String> a, Set<String> b) {
        String first = null;
        for (String k : a) if (b.contains(k) && (first == null || k.compareTo(first) < 0)) first = k;
        return first;
    }

    static String pairKey(UUID a, UUID b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }


    static String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static Instant now() {
        return Instant.now();
    }
}
