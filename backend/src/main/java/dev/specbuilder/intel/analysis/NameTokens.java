package dev.specbuilder.intel.analysis;

import java.util.*;

/**
 * Field and object names as words: split at case changes, underscores, dashes, dots and digits, lower-cased, and with
 * common abbreviations written out (cust → customer, no / num / nbr → number, dob → date of birth). Abbreviations are
 * certain (they mean the same word); synonyms (mobile and phone) are only related, and count for less.
 */
public final class NameTokens {

    /** Abbreviation → the word(s) it stands for. */
    static final Map<String, List<String>> ABBREVIATIONS = Map.ofEntries(
            Map.entry("cust", List.of("customer")), Map.entry("cus", List.of("customer")), Map.entry("cst", List.of("customer")),
            Map.entry("clnt", List.of("client")), Map.entry("no", List.of("number")), Map.entry("num", List.of("number")),
            Map.entry("nbr", List.of("number")), Map.entry("nr", List.of("number")), Map.entry("ident", List.of("identifier")),
            Map.entry("dob", List.of("date", "of", "birth")), Map.entry("addr", List.of("address")), Map.entry("adr", List.of("address")),
            Map.entry("amt", List.of("amount")), Map.entry("acct", List.of("account")), Map.entry("acc", List.of("account")),
            Map.entry("desc", List.of("description")), Map.entry("qty", List.of("quantity")), Map.entry("ccy", List.of("currency")),
            Map.entry("curr", List.of("currency")), Map.entry("dt", List.of("date")), Map.entry("ts", List.of("timestamp")),
            Map.entry("msg", List.of("message")), Map.entry("ref", List.of("reference")), Map.entry("txn", List.of("transaction")),
            Map.entry("trx", List.of("transaction")), Map.entry("bal", List.of("balance")), Map.entry("nm", List.of("name")),
            Map.entry("ph", List.of("phone")), Map.entry("tel", List.of("telephone")), Map.entry("mob", List.of("mobile")),
            Map.entry("ctry", List.of("country")), Map.entry("cntry", List.of("country")), Map.entry("org", List.of("organisation")),
            Map.entry("pmt", List.of("payment")), Map.entry("pymt", List.of("payment")), Map.entry("cd", List.of("code")),
            Map.entry("stat", List.of("status")), Map.entry("sts", List.of("status")), Map.entry("seg", List.of("segment")),
            Map.entry("emailaddr", List.of("email", "address")), Map.entry("mail", List.of("email")), Map.entry("e", List.of("e")),
            Map.entry("zip", List.of("postal", "code")), Map.entry("postcode", List.of("postal", "code")), Map.entry("pc", List.of("postal", "code")),
            Map.entry("lmt", List.of("limit")), Map.entry("cr", List.of("credit")), Map.entry("dr", List.of("debit")),
            Map.entry("prd", List.of("product")), Map.entry("prod", List.of("product")), Map.entry("cat", List.of("category")),
            Map.entry("seq", List.of("sequence")), Map.entry("max", List.of("maximum")), Map.entry("min", List.of("minimum")),
            Map.entry("cif", List.of("customer", "number")), Map.entry("fname", List.of("first", "name")), Map.entry("lname", List.of("last", "name")),
            Map.entry("tz", List.of("time", "zone")), Map.entry("lang", List.of("language")), Map.entry("dept", List.of("department")),
            Map.entry("emp", List.of("employee")), Map.entry("bnk", List.of("bank")), Map.entry("br", List.of("branch")),
            Map.entry("ind", List.of("indicator")), Map.entry("flg", List.of("flag")), Map.entry("pct", List.of("percent")),
            Map.entry("dte", List.of("date")), Map.entry("tm", List.of("time")), Map.entry("yr", List.of("year")), Map.entry("mth", List.of("month")));

    /** Words that mean much the same in a field name, in groups; each group answers to its first word. */
    static final List<List<String>> SYNONYMS = List.of(
            List.of("identifier", "id"), List.of("phone", "telephone", "mobile", "cell", "contact"), List.of("name", "fullname"),
            List.of("postal", "post", "zip"), List.of("birth", "born"), List.of("email", "mail"), List.of("number", "no", "num"),
            List.of("street", "line"), List.of("town", "city"), List.of("client", "customer"), List.of("amount", "value", "sum"),
            List.of("country", "nation"), List.of("organisation", "organization", "company"), List.of("status", "state"),
            List.of("created", "creation"), List.of("modified", "updated", "changed"));

    /** Words that change what a field means: two names differing only by these are different things. */
    static final List<Set<String>> QUALIFIERS = List.of(
            Set.of("first", "last", "middle", "given", "family", "sur"), Set.of("created", "updated", "modified", "deleted", "expired", "issued"),
            Set.of("start", "end", "begin", "finish"), Set.of("from", "to"), Set.of("minimum", "maximum"), Set.of("billing", "shipping", "delivery"),
            Set.of("home", "work", "office", "business"), Set.of("old", "new", "previous", "current"), Set.of("source", "target", "destination"),
            Set.of("debit", "credit"), Set.of("buy", "sell"), Set.of("open", "close", "closing", "opening"), Set.of("primary", "secondary"),
            Set.of("input", "output"), Set.of("request", "response"), Set.of("parent", "child"), Set.of("sender", "receiver", "recipient"),
            Set.of("local", "foreign"), Set.of("gross", "net"), Set.of("birth", "death"));

    private NameTokens() {
    }

    /** "custIdNo" → [cust, id, no]; "customer_identifier" → [customer, identifier]; "URLPath2" → [url, path, 2]. */
    public static List<String> split(String name) {
        List<String> out = new ArrayList<>();
        if (name == null) return out;
        String s = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .replaceAll("([A-Za-z])([0-9])", "$1 $2").replaceAll("([0-9])([A-Za-z])", "$1 $2");
        for (String t : s.split("[^A-Za-z0-9]+")) if (!t.isEmpty()) out.add(t.toLowerCase(Locale.ROOT));
        return out;
    }

    /** The words of a name with abbreviations written out: "custNo" → [customer, number]. */
    public static List<String> expand(String name) {
        List<String> out = new ArrayList<>();
        for (String t : split(name)) out.addAll(ABBREVIATIONS.getOrDefault(t, List.of(t)));
        return out;
    }

    /** One word per meaning: synonyms become their group's first word ("mobile" → phone). */
    public static String concept(String word) {
        for (List<String> g : SYNONYMS) if (g.contains(word)) return g.getFirst();
        return word;
    }

    /** The qualifier pair that sets two names apart (e.g. "first" / "last"), or null. */
    public static String[] distinction(Collection<String> a, Collection<String> b) {
        Set<String> onlyA = new HashSet<>(a);
        onlyA.removeAll(b);
        Set<String> onlyB = new HashSet<>(b);
        onlyB.removeAll(a);
        for (Set<String> q : QUALIFIERS) {
            for (String x : onlyA) {
                if (!q.contains(x)) continue;
                for (String y : onlyB) if (q.contains(y) && !x.equals(y)) return new String[]{x, y};
            }
        }
        return null;
    }

    /** camelCase from words: [customer, id] → customerId. */
    public static String camel(List<String> words) {
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            sb.append(sb.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return sb.toString();
    }

    /** Jaro-Winkler similarity of two strings, 0..1. */
    public static double jaroWinkler(String s1, String s2) {
        if (s1.equals(s2)) return 1;
        int l1 = s1.length(), l2 = s2.length();
        if (l1 == 0 || l2 == 0) return 0;
        int range = Math.max(0, Math.max(l1, l2) / 2 - 1);
        boolean[] m1 = new boolean[l1], m2 = new boolean[l2];
        int matches = 0;
        for (int i = 0; i < l1; i++) {
            for (int j = Math.max(0, i - range); j < Math.min(l2, i + range + 1); j++) {
                if (!m2[j] && s1.charAt(i) == s2.charAt(j)) {
                    m1[i] = m2[j] = true;
                    matches++;
                    break;
                }
            }
        }
        if (matches == 0) return 0;
        int t = 0, k = 0;
        for (int i = 0; i < l1; i++) {
            if (!m1[i]) continue;
            while (!m2[k]) k++;
            if (s1.charAt(i) != s2.charAt(k)) t++;
            k++;
        }
        double jaro = ((double) matches / l1 + (double) matches / l2 + (matches - t / 2.0) / matches) / 3;
        int prefix = 0;
        while (prefix < Math.min(4, Math.min(l1, l2)) && s1.charAt(prefix) == s2.charAt(prefix)) prefix++;
        return jaro + prefix * 0.1 * (1 - jaro);
    }

    private static final Set<String> STOP = Set.of("the", "a", "an", "of", "and", "or", "as", "in", "on", "for", "to", "is", "it", "its",
            "this", "that", "by", "with", "at", "be", "are", "was", "from", "e", "g", "eg", "ie");

    /** The meaningful words of a description. */
    public static Set<String> words(String text) {
        Set<String> out = new LinkedHashSet<>();
        if (text == null) return out;
        for (String t : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (t.length() > 1 && !STOP.contains(t)) out.add(concept(ABBREVIATIONS.getOrDefault(t, List.of(t)).getFirst()));
        }
        return out;
    }

    public static double jaccard(Collection<String> a, Collection<String> b) {
        if (a.isEmpty() && b.isEmpty()) return 0;
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        Set<String> both = new HashSet<>(a);
        both.retainAll(b);
        return (double) both.size() / union.size();
    }
}
