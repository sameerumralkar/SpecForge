package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.intel.analysis.Profiles.FieldProfile;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A name shared by many objects (1,500 entities, each with qty) must not produce a match for every pair: that was over
 * a million candidates, more than the test JVM's memory held. Each field keeps its strongest matches, and grouping
 * still joins them all under one proposed name.
 */
class AnalysisScaleTest {

    static FieldProfile qty(int i, UUID repo) {
        return new FieldProfile(UUID.randomUUID(), "qty", "qty", "INTEGER", null, null, null, null, null, null, false, null, Map.of(),
                List.of(), null, UUID.randomUUID(), "Item" + i + "Dto", null, repo, Set.of(), "qty|INTEGER");
    }

    @Test
    void aNameSharedByManyObjectsKeepsEachFieldsStrongestMatches() {
        AnalysisService service = new AnalysisService(null, null, null, null, null, null, new IntelProperties(), List.of(), null, null);
        UUID repo = UUID.randomUUID();
        List<FieldProfile> profiles = new ArrayList<>();
        for (int i = 0; i < 1500; i++) profiles.add(qty(i, repo));

        Runtime rt = Runtime.getRuntime();
        rt.gc();
        long before = rt.totalMemory() - rt.freeMemory();
        AnalysisService.Result r = service.analyse(profiles, Map.of());

        assertThat(r.pairs()).isEqualTo(1500 * 1499 / 2); // every pair is still compared ...
        assertThat(r.fieldCandidates().size()).isLessThanOrEqualTo(1500 * AnalysisService.MAX_MATCHES_PER_FIELD); // ... few are kept
        // Every field keeps matches, and all of them are one group with one proposed name.
        Set<UUID> matched = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (AnalysisService.Produced p : r.fieldCandidates().values()) {
            matched.add(p.a());
            matched.add(p.b());
            names.add(p.proposedName());
        }
        assertThat(matched).hasSize(1500);
        assertThat(names).containsExactly("quantity"); // the abbreviation written out
        // What is kept is small (it was about 800 MB).
        rt.gc();
        assertThat((rt.totalMemory() - rt.freeMemory() - before) / (1024 * 1024)).isLessThan(150);
    }

    @Test
    void fieldsWithFewMatchesKeepThemAll() {
        AnalysisService service = new AnalysisService(null, null, null, null, null, null, new IntelProperties(), List.of(), null, null);
        List<FieldProfile> profiles = new ArrayList<>();
        for (int i = 0; i < 10; i++) profiles.add(qty(i, UUID.randomUUID()));
        AnalysisService.Result r = service.analyse(profiles, Map.of());
        assertThat(r.fieldCandidates()).hasSize(10 * 9 / 2);
    }
}
