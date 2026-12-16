package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.analysis.Profiles.FieldProfile;
import dev.specbuilder.intel.analysis.Profiles.ObjectProfile;

import java.util.*;

/**
 * Compares two objects: pairs their fields one to one (best match first, using {@link FieldMatcher}), then classifies
 * the relationship from how much of each object the matched fields cover, how alike the names and shapes are, and the
 * conflicts on matched fields. Consolidation is recommended only when the evidence supports it: identical structure,
 * or the same meaning with nothing in conflict. Objects are never merged here.
 */
public final class ObjectMatcher {

    public enum Classification { EXACT_DUPLICATE, SEMANTICALLY_EQUIVALENT, STRUCTURALLY_SIMILAR, PARTIAL_OVERLAP, RELATED, NOT_EQUIVALENT }

    /** A matched pair of fields (by name), with its score, confidence and conflicts. */
    public record FieldPair(UUID sourceFieldId, String source, UUID targetFieldId, String target, double score, String confidence,
                            List<String> conflicts) {
    }

    public record Match(Classification classification, double score, List<FieldPair> matched, List<String> onlySource,
                        List<String> onlyTarget, List<String> conflicts, List<FieldMatcher.Evidence> evidence, String recommendation,
                        boolean consolidate) {
    }

    private ObjectMatcher() {
    }

    public static Match compare(ObjectProfile a, ObjectProfile b) {
        boolean enums = !a.enumValues().isEmpty() || !b.enumValues().isEmpty();
        if (enums) return compareEnums(a, b);

        // Every field pair worth considering, best first; then one to one.
        List<Object[]> candidates = new ArrayList<>();
        for (FieldProfile fa : a.fields()) {
            for (FieldProfile fb : b.fields()) {
                FieldMatcher.Match m = FieldMatcher.compare(fa, fb);
                if (m.confidence() != null && m.confidence() != FieldMatcher.Confidence.LOW) candidates.add(new Object[]{fa, fb, m});
            }
        }
        candidates.sort(Comparator.comparingDouble((Object[] x) -> -((FieldMatcher.Match) x[2]).score()));
        Set<UUID> usedA = new HashSet<>(), usedB = new HashSet<>();
        List<FieldPair> matched = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();
        int exact = 0;
        boolean typeConflict = false;
        for (Object[] c : candidates) {
            FieldProfile fa = (FieldProfile) c[0], fb = (FieldProfile) c[1];
            FieldMatcher.Match m = (FieldMatcher.Match) c[2];
            if (usedA.contains(fa.id()) || usedB.contains(fb.id())) continue;
            usedA.add(fa.id());
            usedB.add(fb.id());
            matched.add(new FieldPair(fa.id(), fa.name(), fb.id(), fb.name(), m.score(), m.confidence().name(), m.conflicts()));
            for (String x : m.conflicts()) conflicts.add(fa.name() + " / " + fb.name() + ": " + x);
            if (FieldMatcher.typeScore(fa, fb) < 0.5) typeConflict = true;
            if (fa.name().equalsIgnoreCase(fb.name()) && fa.normalizedType().equals(fb.normalizedType()) && m.conflicts().isEmpty()) exact++;
        }
        List<String> onlyA = a.fields().stream().filter(f -> !usedA.contains(f.id())).map(FieldProfile::name).toList();
        List<String> onlyB = b.fields().stream().filter(f -> !usedB.contains(f.id())).map(FieldProfile::name).toList();
        int na = a.fields().size(), nb = b.fields().size(), n = matched.size();
        double coverA = na == 0 ? 0 : (double) n / na, coverB = nb == 0 ? 0 : (double) n / nb;
        double overlap = na + nb - n == 0 ? 0 : (double) n / (na + nb - n);
        double nameSim = NameTokens.jaccard(FieldMatcher.concepts(NameTokens.expand(a.name())), FieldMatcher.concepts(NameTokens.expand(b.name())));
        double shape = typeShape(a, b);
        boolean references = a.references().contains(b.name()) || b.references().contains(a.name());
        boolean sharedKey = matched.stream().anyMatch(p -> isKey(p.source()) || isKey(p.target()));

        List<FieldMatcher.Evidence> evidence = List.of(
                new FieldMatcher.Evidence("fields", round((coverA + coverB) / 2), 0.5,
                        n + " fields match: " + pct(coverA) + " of " + a.name() + ", " + pct(coverB) + " of " + b.name()),
                new FieldMatcher.Evidence("name", round(nameSim), 0.2, a.name() + " / " + b.name()),
                new FieldMatcher.Evidence("shape", round(shape), 0.15, "field types " + pct(shape) + " alike"),
                new FieldMatcher.Evidence("conflicts", conflicts.isEmpty() ? 1.0 : round(Math.max(0, 1 - conflicts.size() / (double) Math.max(1, n))), 0.15,
                        conflicts.isEmpty() ? "no conflicts on matched fields" : conflicts.size() + " conflict(s) on matched fields"),
                new FieldMatcher.Evidence("domain", a.domain() == null || b.domain() == null ? null : a.domain().equalsIgnoreCase(b.domain()) ? 1.0 : 0.0, 0,
                        a.domain() == null || b.domain() == null ? "domain not known for both" : a.domain() + " / " + b.domain()));
        double score = 0, weight = 0;
        for (FieldMatcher.Evidence e : evidence) {
            if (e.score() == null || e.weight() == 0) continue;
            score += e.score() * e.weight();
            weight += e.weight();
        }
        score = weight == 0 ? 0 : score / weight;

        Classification c;
        if (n > 0 && na == nb && exact == na && na == n) c = Classification.EXACT_DUPLICATE;
        else if (Math.min(coverA, coverB) >= 0.8 && !typeConflict) c = Classification.SEMANTICALLY_EQUIVALENT;
        else if (shape >= 0.8 && na >= 3 && nb >= 3 && Math.min(coverA, coverB) < 0.5) c = Classification.STRUCTURALLY_SIMILAR;
        else if (overlap >= 0.3 || Math.min(coverA, coverB) >= 0.5) c = Classification.PARTIAL_OVERLAP;
        else if (references || sharedKey) c = Classification.RELATED;
        else c = Classification.NOT_EQUIVALENT;

        boolean consolidate = c == Classification.EXACT_DUPLICATE || (c == Classification.SEMANTICALLY_EQUIVALENT && conflicts.isEmpty());
        String recommendation = switch (c) {
            case EXACT_DUPLICATE -> "Consolidate: the same fields with the same types. One canonical object can stand for both.";
            case SEMANTICALLY_EQUIVALENT -> conflicts.isEmpty()
                    ? "Candidates for one canonical object: they mean the same and their matched fields agree."
                    : "They mean the same, but " + conflicts.size() + " conflict(s) on matched fields must be settled before they share one canonical object.";
            case STRUCTURALLY_SIMILAR -> "Alike in shape, not in meaning: don't merge without business confirmation.";
            case PARTIAL_OVERLAP -> "Overlapping: standardize the " + n + " shared fields as canonical fields, and keep the objects apart.";
            case RELATED -> references ? "Related: one refers to the other. Keep them apart." : "Related through a shared key. Keep them apart.";
            case NOT_EQUIVALENT -> "Not equivalent.";
        };
        return new Match(c, round(score), matched, onlyA, onlyB, conflicts, evidence, recommendation, consolidate);
    }

    private static Match compareEnums(ObjectProfile a, ObjectProfile b) {
        if (a.enumValues().isEmpty() || b.enumValues().isEmpty()) {
            return new Match(Classification.NOT_EQUIVALENT, 0, List.of(), List.of(), List.of(), List.of(), List.of(), "Not equivalent.", false);
        }
        List<String> va = a.enumValues().stream().map(v -> v.toUpperCase(Locale.ROOT)).toList();
        List<String> vb = b.enumValues().stream().map(v -> v.toUpperCase(Locale.ROOT)).toList();
        double j = NameTokens.jaccard(va, vb);
        double nameSim = NameTokens.jaccard(FieldMatcher.concepts(NameTokens.expand(a.name())), FieldMatcher.concepts(NameTokens.expand(b.name())));
        List<String> onlyA = va.stream().filter(v -> !vb.contains(v)).toList();
        List<String> onlyB = vb.stream().filter(v -> !va.contains(v)).toList();
        Classification c = j == 1 ? Classification.EXACT_DUPLICATE : j >= 0.8 ? Classification.SEMANTICALLY_EQUIVALENT
                : j >= 0.3 ? Classification.PARTIAL_OVERLAP : Classification.NOT_EQUIVALENT;
        List<String> conflicts = onlyA.isEmpty() && onlyB.isEmpty() ? List.of() : List.of("values only in one: " + String.join(", ", onlyA)
                + (onlyB.isEmpty() ? "" : " / " + String.join(", ", onlyB)));
        List<FieldMatcher.Evidence> evidence = List.of(new FieldMatcher.Evidence("values", round(j), 0.8, pct(j) + " of values shared"),
                new FieldMatcher.Evidence("name", round(nameSim), 0.2, a.name() + " / " + b.name()));
        return new Match(c, round(j * 0.8 + nameSim * 0.2), List.of(), onlyA, onlyB, conflicts, evidence,
                c == Classification.EXACT_DUPLICATE ? "Consolidate: the same values. One canonical enum can stand for both."
                        : c == Classification.SEMANTICALLY_EQUIVALENT ? "Nearly the same values: agree the full list, then one canonical enum."
                        : "Some values shared: keep apart unless the business confirms they are one list.", c == Classification.EXACT_DUPLICATE);
    }

    private static double typeShape(ObjectProfile a, ObjectProfile b) {
        List<String> ta = new ArrayList<>(a.fields().stream().map(FieldProfile::normalizedType).toList());
        List<String> tb = new ArrayList<>(b.fields().stream().map(FieldProfile::normalizedType).toList());
        if (ta.isEmpty() || tb.isEmpty()) return 0;
        int common = 0;
        List<String> rest = new ArrayList<>(tb);
        for (String t : ta) if (rest.remove(t)) common++;
        return (double) common / Math.max(ta.size(), tb.size());
    }

    private static boolean isKey(String name) {
        List<String> w = NameTokens.expand(name);
        return !w.isEmpty() && Set.of("id", "identifier", "number", "key", "code").contains(w.getLast()) && w.size() >= 2;
    }

    private static String pct(double d) {
        return Math.round(d * 100) + "%";
    }

    private static double round(double d) {
        return Math.round(d * 1000) / 1000.0;
    }
}
