package dev.specbuilder.intel.lineage;

import dev.specbuilder.intel.analysis.FieldMappingCandidate;
import dev.specbuilder.intel.registry.CanonicalVersion;
import dev.specbuilder.intel.registry.Mapping;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * The repository intelligence dashboard. Every figure is a query over the stored records at the time of asking:
 * nothing is estimated, sampled or cached. Working copies of changes are left out of the specification counts, so a
 * project being edited isn't counted twice.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    public record Count(String key, long count) {
    }

    public record RepositoryCoverage(UUID id, String name, String lastScanStatus, Instant lastScanDate, long objects, long fields,
                                     long fieldsApproved, long fieldsProposed) {
    }

    public record RecentScan(UUID id, UUID repositoryId, String repositoryName, String status, Instant requestedAt, Instant finishedAt,
                             int objectsFound, int fieldsFound, int changes) {
    }

    public record Repositories(long repositories, long scans, long succeeded, long partial, long failed, long running, long objects, long fields,
                               long relationships, List<Count> technologies, List<Count> files, List<RecentScan> recent) {
    }

    public record Standardization(long domains, long canonicalFields, long approvedFields, long canonicalObjects, long approvedObjects,
                                  long fieldDuplicates, long objectDuplicates, long openFieldCandidates, long openObjectCandidates,
                                  long submittedVersions, long proposedMappings, long pendingReviews, long mappedFieldsApproved,
                                  long mappedFieldsProposed, long mappedObjectsApproved, long mappedObjectsProposed, List<RepositoryCoverage> coverage) {
    }

    public record Reused(UUID id, String name, long projects, long copies) {
    }

    public record Reuse(long reusedObjects, long specifications, long totalSpecifications, long unusedCount, List<Reused> mostReused,
                        List<Reused> unused) {
    }

    public record Dashboard(Instant at, Repositories repositories, Standardization standardization, Reuse reuse) {
    }

    private final EntityManager em;

    public DashboardService(EntityManager em) {
        this.em = em;
    }

    public Dashboard get() {
        return new Dashboard(Instant.now(), repositories(), standardization(), reuse());
    }

    private Repositories repositories() {
        Map<String, Long> scans = grouped("select s.status, count(s) from RepositoryScan s group by s.status");
        long all = scans.values().stream().mapToLong(Long::longValue).sum();
        List<RecentScan> recent = new ArrayList<>();
        for (Object[] r : em.createQuery("select s.id, s.repositoryId, r.name, s.status, s.requestedAt, s.finishedAt, s.objectsFound, s.fieldsFound, "
                + "s.objectsAdded + s.objectsChanged + s.objectsRemoved + s.fieldsAdded + s.fieldsChanged + s.fieldsRemoved "
                + "from RepositoryScan s, CodeRepository r where r.id = s.repositoryId order by s.requestedAt desc", Object[].class).setMaxResults(8).getResultList()) {
            recent.add(new RecentScan((UUID) r[0], (UUID) r[1], (String) r[2], String.valueOf(r[3]), (Instant) r[4], (Instant) r[5],
                    ((Number) r[6]).intValue(), ((Number) r[7]).intValue(), ((Number) r[8]).intValue()));
        }
        return new Repositories(
                count("select count(r) from CodeRepository r"), all, scans.getOrDefault("SUCCEEDED", 0L), scans.getOrDefault("PARTIAL", 0L),
                scans.getOrDefault("FAILED", 0L), scans.getOrDefault("RUNNING", 0L) + scans.getOrDefault("QUEUED", 0L),
                count("select count(o) from DiscoveredObject o where o.removedInScanId is null"),
                count("select count(f) from DiscoveredField f where f.removedInScanId is null"),
                count("select count(r) from DiscoveredRelationship r where r.removedInScanId is null"),
                counts("select o.technology, count(o) from DiscoveredObject o where o.removedInScanId is null group by o.technology"),
                counts("select a.status, count(a) from SourceArtifact a where a.removedInScanId is null group by a.status"),
                recent);
    }

    private Standardization standardization() {
        long openField = count("select count(c) from FieldMappingCandidate c where c.status = :open");
        long openObject = count("select count(c) from ObjectMappingCandidate c where c.status = :open");
        long submitted = count("select count(v) from CanonicalVersion v where v.status = :submitted");
        long proposed = count("select count(m) from FieldMapping m where m.status = :proposed")
                + count("select count(m) from ObjectMapping m where m.status = :proposed");
        List<RepositoryCoverage> coverage = new ArrayList<>();
        Map<UUID, Long> objectsBy = byId("select o.repositoryId, count(o) from DiscoveredObject o where o.removedInScanId is null group by o.repositoryId");
        Map<UUID, Long> fieldsBy = byId("select f.repositoryId, count(f) from DiscoveredField f where f.removedInScanId is null group by f.repositoryId");
        Map<UUID, Long> approvedBy = byId(mappedFields("APPROVED", true));
        Map<UUID, Long> proposedBy = byId(mappedFields("PROPOSED", true));
        for (Object[] r : em.createQuery("select r.id, r.name, r.scanStatus, r.lastScanDate from CodeRepository r order by lower(r.name)", Object[].class).getResultList()) {
            UUID id = (UUID) r[0];
            coverage.add(new RepositoryCoverage(id, (String) r[1], String.valueOf(r[2]), (Instant) r[3], objectsBy.getOrDefault(id, 0L),
                    fieldsBy.getOrDefault(id, 0L), approvedBy.getOrDefault(id, 0L), proposedBy.getOrDefault(id, 0L)));
        }
        return new Standardization(
                count("select count(d) from CanonicalDomain d"),
                count("select count(f) from CanonicalField f"), count("select count(f) from CanonicalField f where f.currentVersion is not null"),
                count("select count(o) from CanonicalObject o"), count("select count(o) from CanonicalObject o where o.currentVersion is not null"),
                count("select count(c) from FieldMappingCandidate c where c.status <> :rejected "
                        + "and c.confidence <> 'LOW'"),
                count("select count(c) from ObjectMappingCandidate c where c.status <> :rejected "
                        + "and c.classification in ('EXACT_DUPLICATE', 'SEMANTICALLY_EQUIVALENT')"),
                openField, openObject, submitted, proposed, openField + openObject + submitted + proposed,
                count(mappedFields("APPROVED", false)), count(mappedFields("PROPOSED", false)),
                count(mappedObjects("APPROVED")), count(mappedObjects("PROPOSED")),
                coverage);
    }

    /**
     * Discovered fields still in the source with a mapping of this status (PROPOSED: proposed but none approved, so a
     * field counts once, as its best mapping).
     */
    private static String mappedFields(String status, boolean byRepository) {
        String best = status.equals("APPROVED")
                ? "exists (select 1 from FieldMapping m where m.discoveredId = f.id and m.status = :approved)"
                : "exists (select 1 from FieldMapping m where m.discoveredId = f.id and m.status = :proposed) "
                + "and not exists (select 1 from FieldMapping m2 where m2.discoveredId = f.id and m2.status = :approved)";
        return byRepository
                ? "select f.repositoryId, count(f) from DiscoveredField f where f.removedInScanId is null and " + best + " group by f.repositoryId"
                : "select count(f) from DiscoveredField f where f.removedInScanId is null and " + best;
    }

    private static String mappedObjects(String status) {
        return status.equals("APPROVED")
                ? "select count(o) from DiscoveredObject o where o.removedInScanId is null and exists (select 1 from ObjectMapping m where m.discoveredId = o.id "
                + "and m.status = :approved)"
                : "select count(o) from DiscoveredObject o where o.removedInScanId is null and exists (select 1 from ObjectMapping m where m.discoveredId = o.id "
                + "and m.status = :proposed) and not exists (select 1 from ObjectMapping m2 where "
                + "m2.discoveredId = o.id and m2.status = :approved)";
    }

    private Reuse reuse() {
        String live = " from SpecObjectReference r, Project p where p.id = r.projectId and p.draft = false";
        List<Reused> most = new ArrayList<>();
        for (Object[] r : em.createQuery("select r.canonicalObjectId, o.name, count(distinct r.projectId), count(r)" + live.replace(" from SpecObjectReference r,",
                        " from SpecObjectReference r, CanonicalObject o,") + " and o.id = r.canonicalObjectId group by r.canonicalObjectId, o.name "
                        + "order by count(distinct r.projectId) desc, count(r) desc, o.name", Object[].class).setMaxResults(10).getResultList()) {
            most.add(new Reused((UUID) r[0], (String) r[1], ((Number) r[2]).longValue(), ((Number) r[3]).longValue()));
        }
        String unusedWhere = " from CanonicalObject o where o.currentVersion is not null and not exists (select 1 from SpecObjectReference r, Project p "
                + "where p.id = r.projectId and p.draft = false and r.canonicalObjectId = o.id)";
        List<Reused> unused = new ArrayList<>();
        for (Object[] r : em.createQuery("select o.id, o.name" + unusedWhere + " order by o.name", Object[].class).setMaxResults(20).getResultList()) {
            unused.add(new Reused((UUID) r[0], (String) r[1], 0, 0));
        }
        return new Reuse(
                count("select count(distinct r.canonicalObjectId)" + live),
                count("select count(distinct r.projectId)" + live),
                count("select count(p) from Project p where p.draft = false and p.library = false"),
                count("select count(o)" + unusedWhere),
                most, unused);
    }

    // ------------------------------------------------------------------ queries

    private long count(String jpql) {
        return bind(em.createQuery(jpql, Long.class), jpql).getSingleResult();
    }

    /** The statuses the queries compare with, bound as parameters (portable across databases). */
    private static <Q extends jakarta.persistence.Query> Q bind(Q q, String jpql) {
        Map<String, Object> values = Map.of("open", FieldMappingCandidate.Status.OPEN, "rejected", FieldMappingCandidate.Status.REJECTED,
                "submitted", CanonicalVersion.Status.SUBMITTED, "proposed", Mapping.Status.PROPOSED, "approved", Mapping.Status.APPROVED);
        values.forEach((k, v) -> {
            if (jpql.matches("(?s).*:" + k + "\\b.*")) q.setParameter(k, v);
        });
        return q;
    }

    private List<Count> counts(String jpql) {
        List<Count> out = new ArrayList<>();
        grouped(jpql).forEach((k, v) -> out.add(new Count(k, v)));
        out.sort(Comparator.comparingLong(Count::count).reversed().thenComparing(Count::key));
        return out;
    }

    private Map<String, Long> grouped(String jpql) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Object[] r : bind(em.createQuery(jpql, Object[].class), jpql).getResultList()) out.put(String.valueOf(r[0]), ((Number) r[1]).longValue());
        return out;
    }

    private Map<UUID, Long> byId(String jpql) {
        Map<UUID, Long> out = new HashMap<>();
        for (Object[] r : bind(em.createQuery(jpql, Object[].class), jpql).getResultList()) out.put((UUID) r[0], ((Number) r[1]).longValue());
        return out;
    }
}
