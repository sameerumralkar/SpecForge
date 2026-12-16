package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.analysis.Profiles.FieldProfile;

import java.util.*;

/**
 * Decides how likely two fields are to mean the same thing, deterministically, and says why. Seven factors are scored,
 * each 0..1 or "no evidence": name (words with abbreviations written out, and the object it sits in), data type,
 * constraints (length, pattern, format, allowed values, precision), description, the owning objects, business domain
 * and API usage. The score is their weighted average over the factors that have evidence.
 * <p>
 * A name alone never makes a match: HIGH confidence needs a close name, the same type and at least two more agreeing
 * factors; MEDIUM needs a compatible type and one more. Names that differ by a qualifier that changes meaning
 * (first / last, created / updated, billing / shipping, …) are never proposed.
 */
public final class FieldMatcher {

    public enum Confidence { HIGH, MEDIUM, LOW }

    /** One factor: its score (null: no evidence either way), its weight, and what it saw. */
    public record Evidence(String factor, Double score, double weight, String detail) {
    }

    /** {@code confidence} null: not similar enough to propose. */
    public record Match(double score, Confidence confidence, List<Evidence> evidence, List<String> conflicts, String blockedBy) {
        public double factor(String name) {
            for (Evidence e : evidence) if (e.factor().equals(name) && e.score() != null) return e.score();
            return -1;
        }
    }

    private static final Map<String, Double> WEIGHTS = Map.of("name", 0.40, "type", 0.15, "constraints", 0.15, "description", 0.12,
            "context", 0.10, "domain", 0.05, "usage", 0.03);
    private static final Set<String> NUMBERS = Set.of("INTEGER", "LONG", "DECIMAL", "NUMBER");

    private FieldMatcher() {
    }

    /**
     * Whether the names say the two fields mean different things: the same test {@link #compare} uses for
     * {@code blockedBy}, from the names alone, so it can be asked without keeping a comparison for every pair.
     */
    public static boolean differ(FieldProfile a, FieldProfile b) {
        return differ(NameTokens.expand(a.name()), a.objectName(), NameTokens.expand(b.name()), b.objectName());
    }

    /** The same, from names already split into words (to ask it of many pairs). */
    public static boolean differ(List<String> wordsA, String objectA, List<String> wordsB, String objectB) {
        if (NameTokens.distinction(wordsA, wordsB) != null) return true;
        return differingWords(concepts(wordsA), concepts(wordsB), objectA, objectB) != null;
    }

    public static Match compare(FieldProfile a, FieldProfile b) {
        List<Evidence> ev = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();

        // ---- name
        List<String> wa = NameTokens.expand(a.name()), wb = NameTokens.expand(b.name());
        String[] distinction = NameTokens.distinction(wa, wb);
        List<String> ca = concepts(wa), cb = concepts(wb);
        List<String> xa = withObject(ca, a.objectName()), xb = withObject(cb, b.objectName());
        double own = NameTokens.jaccard(ca, cb);
        double contextual = NameTokens.jaccard(xa, xb) * 0.9;
        double jw = NameTokens.jaroWinkler(String.join(" ", wa), String.join(" ", wb)) * 0.85;
        double name = Math.max(own, Math.max(contextual, jw));
        String nameDetail = sameText(a.name(), b.name()) ? "same name"
                : own == 1 ? String.join(" ", ca) + " in both, once abbreviations are written out"
                : contextual > own ? "with their objects: " + String.join(" ", xa) + " / " + String.join(" ", xb)
                : "words " + String.join(" ", ca) + " / " + String.join(" ", cb);
        ev.add(new Evidence("name", round(name), WEIGHTS.get("name"), nameDetail));

        // ---- type
        double type = typeScore(a, b);
        ev.add(new Evidence("type", type, WEIGHTS.get("type"), typeText(a) + " / " + typeText(b)));
        if (type < 0.5) conflicts.add("types differ: " + typeText(a) + " vs " + typeText(b));

        // ---- constraints
        List<Double> cs = new ArrayList<>();
        List<String> cd = new ArrayList<>();
        if (a.lengthMax() != null && b.lengthMax() != null) {
            boolean same = a.lengthMax().equals(b.lengthMax());
            cs.add(same ? 1.0 : 0.4);
            cd.add("max length " + a.lengthMax() + (same ? " in both" : " vs " + b.lengthMax()));
            if (!same) conflicts.add("max length " + a.lengthMax() + " vs " + b.lengthMax());
        }
        String pa = str(a.constraints().get("pattern")), pb = str(b.constraints().get("pattern"));
        if (pa != null && pb != null) {
            boolean same = normPattern(pa).equals(normPattern(pb));
            cs.add(same ? 1.0 : 0.2);
            cd.add(same ? "same pattern" : "patterns differ");
            if (!same) conflicts.add("pattern " + pa + " vs " + pb);
        }
        String fa = str(a.constraints().get("format")), fb = str(b.constraints().get("format"));
        if (fa != null && fb != null) {
            boolean same = fa.equalsIgnoreCase(fb);
            cs.add(same ? 1.0 : 0.3);
            cd.add(same ? "format " + fa + " in both" : "format " + fa + " vs " + fb);
            if (!same) conflicts.add("format " + fa + " vs " + fb);
        }
        if (!a.enumValues().isEmpty() && !b.enumValues().isEmpty()) {
            double j = NameTokens.jaccard(lower(a.enumValues()), lower(b.enumValues()));
            cs.add(j);
            cd.add(String.format("%.0f%% of allowed values shared", j * 100));
            if (j < 1) conflicts.add("allowed values differ");
        }
        if (a.precision() != null && b.precision() != null) {
            boolean same = a.precision().equals(b.precision()) && Objects.equals(a.scale(), b.scale());
            cs.add(same ? 1.0 : 0.5);
            cd.add("precision " + a.precision() + "," + a.scale() + (same ? " in both" : " vs " + b.precision() + "," + b.scale()));
            if (!same) conflicts.add("precision " + a.precision() + "," + a.scale() + " vs " + b.precision() + "," + b.scale());
        }
        if (a.required() != b.required()) conflicts.add("required in one, optional in the other");
        ev.add(new Evidence("constraints", cs.isEmpty() ? null : round(avg(cs)), WEIGHTS.get("constraints"),
                cs.isEmpty() ? "no constraints to compare" : String.join("; ", cd)));

        // ---- description
        Set<String> da = NameTokens.words(a.description()), db = NameTokens.words(b.description());
        Double desc = da.isEmpty() || db.isEmpty() ? null : round(Math.min(1, NameTokens.jaccard(da, db) * 1.6));
        ev.add(new Evidence("description", desc, WEIGHTS.get("description"),
                desc == null ? "not described in both" : "shared words: " + String.join(", ", shared(da, db))));

        // ---- the objects they belong to
        List<String> oa = concepts(NameTokens.expand(a.objectName())), ob = concepts(NameTokens.expand(b.objectName()));
        double context = NameTokens.jaccard(oa, ob);
        if (!oa.isEmpty() && !ob.isEmpty() && oa.getFirst().equals(ob.getFirst())) context = Math.max(context, 0.75);
        ev.add(new Evidence("context", round(context), WEIGHTS.get("context"), "in " + a.objectName() + " / " + b.objectName()));

        // ---- business domain
        Double domain = a.domain() == null || b.domain() == null ? null : a.domain().equalsIgnoreCase(b.domain()) ? 1.0 : 0.0;
        ev.add(new Evidence("domain", domain, WEIGHTS.get("domain"),
                domain == null ? "domain not known for both" : a.domain() + (domain == 1 ? " in both" : " vs " + b.domain())));

        // ---- API usage
        Double usage = a.usage().isEmpty() || b.usage().isEmpty() ? null : round(NameTokens.jaccard(a.usage(), b.usage()));
        ev.add(new Evidence("usage", usage, WEIGHTS.get("usage"),
                usage == null ? "not used in an API in both" : "used as " + String.join("/", a.usage()) + " and " + String.join("/", b.usage())));

        double total = 0, weight = 0;
        for (Evidence e : ev) {
            if (e.score() == null) continue;
            total += e.score() * e.weight();
            weight += e.weight();
        }
        double score = weight == 0 ? 0 : total / weight;
        String blocked = null;
        boolean differentWords = false;
        if (distinction != null) {
            blocked = "different meaning: " + distinction[0] + " vs " + distinction[1];
            conflicts.addFirst(blocked);
            score = Math.min(score, 0.3);
        } else {
            // Each name keeps a word the other lacks (beyond its object's own words): customerId / customerName,
            // countryCode / postalCode, line1 / line2. They may be related, but never more than a weak match.
            List<String> diff = differingWords(ca, cb, a.objectName(), b.objectName());
            if (diff != null) {
                blocked = "different words: " + diff.get(0) + " vs " + diff.get(1);
                conflicts.addFirst(blocked);
                differentWords = true;
            }
        }
        int support = 0;
        for (Evidence e : ev) if (!e.factor().equals("name") && e.score() != null && e.score() >= 0.75) support++;
        Confidence confidence = null;
        if (differentWords) {
            if (score >= 0.5 && name >= 0.5) confidence = Confidence.LOW;
        } else if (blocked == null) {
            if (score >= 0.80 && name >= 0.7 && type >= 0.9 && support >= 3) confidence = Confidence.HIGH;
            else if (score >= 0.65 && type >= 0.6 && support >= 2) confidence = Confidence.MEDIUM;
            else if (score >= 0.5 && name >= 0.5) confidence = Confidence.LOW;
        }
        return new Match(round(score), confidence, ev, conflicts, blocked);
    }

    static double typeScore(FieldProfile a, FieldProfile b) {
        String ta = a.normalizedType(), tb = b.normalizedType();
        if (ta.equals(tb)) {
            if (ta.equals("ARRAY") || ta.equals("MAP")) return Objects.equals(a.itemType(), b.itemType()) ? 1.0 : 0.6;
            if (ta.equals("OBJECT")) return a.refTypeName() != null && b.refTypeName() != null
                    && NameTokens.jaccard(concepts(NameTokens.expand(a.refTypeName())), concepts(NameTokens.expand(b.refTypeName()))) > 0 ? 1.0 : 0.7;
            return 1.0;
        }
        if (NUMBERS.contains(ta) && NUMBERS.contains(tb)) return 0.75;
        Set<String> pair = Set.of(ta, tb);
        if (pair.equals(Set.of("STRING", "ENUM"))) return 0.7;
        if (pair.equals(Set.of("DATE", "DATE_TIME"))) return 0.6;
        if (pair.equals(Set.of("STRING", "UUID"))) return 0.6;
        if (pair.contains("STRING") && (NUMBERS.contains(ta) || NUMBERS.contains(tb))) return 0.4; // ids kept as text or numbers
        if (pair.contains("UNKNOWN")) return 0.5;
        return 0.0;
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The words that set two names apart when each has one the other lacks; else null. A word that names the other
     * field's object is not a difference (Customer.name is customerName); one that names its own object is
     * (AccountEntity.accountNumber is not CustomerEntity.mobileNumber).
     */
    static List<String> differingWords(List<String> ca, List<String> cb, String objectA, String objectB) {
        Set<String> onlyA = new LinkedHashSet<>(ca), onlyB = new LinkedHashSet<>(cb);
        onlyA.removeAll(cb);
        onlyB.removeAll(ca);
        if (objectB != null) onlyA.removeAll(concepts(NameTokens.expand(objectB)));
        if (objectA != null) onlyB.removeAll(concepts(NameTokens.expand(objectA)));
        if (onlyA.isEmpty() || onlyB.isEmpty()) return null;
        return List.of(String.join(" ", onlyA), String.join(" ", onlyB));
    }

    static List<String> concepts(List<String> words) {
        List<String> out = new ArrayList<>();
        for (String w : words) {
            String c = NameTokens.concept(w);
            if (!out.contains(c)) out.add(c);
        }
        return out;
    }

    /** A bare name ("id", "name") reads with its object's first word ("customer id"). */
    private static List<String> withObject(List<String> own, String objectName) {
        List<String> obj = concepts(NameTokens.expand(objectName));
        if (obj.isEmpty() || own.contains(obj.getFirst()) || own.size() > 2) return own;
        List<String> out = new ArrayList<>();
        out.add(obj.getFirst());
        out.addAll(own);
        return out;
    }

    static String typeText(FieldProfile f) {
        String t = f.normalizedType().toLowerCase(Locale.ROOT);
        if (f.itemType() != null) t += " of " + f.itemType().toLowerCase(Locale.ROOT);
        if (f.refTypeName() != null && (f.normalizedType().equals("OBJECT") || f.normalizedType().equals("ENUM"))) t += " " + f.refTypeName();
        return t;
    }

    private static boolean sameText(String a, String b) {
        return a.equalsIgnoreCase(b);
    }

    private static String normPattern(String p) {
        return p.replaceAll("^\\^", "").replaceAll("\\$$", "").replace("\\d", "[0-9]");
    }

    private static List<String> lower(List<String> values) {
        return values.stream().map(v -> v.toLowerCase(Locale.ROOT)).toList();
    }

    private static List<String> shared(Set<String> a, Set<String> b) {
        List<String> out = new ArrayList<>(a);
        out.retainAll(b);
        return out.isEmpty() ? List.of("none") : out;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static double avg(List<Double> xs) {
        return xs.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    static double round(double d) {
        return Math.round(d * 1000) / 1000.0;
    }
}
