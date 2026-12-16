package dev.specbuilder.intel;

import dev.specbuilder.intel.analysis.FieldMatcher;
import dev.specbuilder.intel.analysis.NameTokens;
import dev.specbuilder.intel.analysis.ObjectMatcher;
import dev.specbuilder.intel.analysis.Profiles.FieldProfile;
import dev.specbuilder.intel.analysis.Profiles.ObjectProfile;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** The deterministic matchers on the examples the standardization is meant for. */
class MatchersTest {

    static final UUID REPO_A = UUID.randomUUID(), REPO_B = UUID.randomUUID(), REPO_C = UUID.randomUUID();

    static FieldProfile f(String name, String type, Integer maxLength, String pattern, String description, String object, UUID repo) {
        Map<String, Object> c = new HashMap<>();
        if (pattern != null) c.put("pattern", pattern);
        return new FieldProfile(UUID.randomUUID(), name, name, type, null, null, null, maxLength, null, null, true, null, c, List.of(),
                description, UUID.randomUUID(), object, "customer", repo, Set.of(), name);
    }

    @Test
    void namesAreReadAsWords() {
        assertThat(NameTokens.split("custIdNo")).containsExactly("cust", "id", "no");
        assertThat(NameTokens.split("customer_identifier")).containsExactly("customer", "identifier");
        assertThat(NameTokens.expand("custNo")).containsExactly("customer", "number");
        assertThat(NameTokens.expand("dob")).containsExactly("date", "of", "birth");
        assertThat(NameTokens.distinction(NameTokens.expand("firstName"), NameTokens.expand("lastName"))).containsExactly("first", "last");
    }

    @Test
    void customerIdCustIdAndCustomerIdentifierMatch() {
        FieldProfile a = f("customerId", "STRING", 12, "[0-9]{12}", "The bank-wide customer number (CIF).", "CustomerDetails", REPO_A);
        FieldProfile b = f("custId", "STRING", 12, "^[0-9]{12}$", "Customer number (CIF)", "CustomerProfile", REPO_B);
        FieldProfile c = f("customerIdentifier", "STRING", 12, "^[0-9]{12}$", "Customer number (CIF)", "Customer", REPO_C);
        FieldMatcher.Match ab = FieldMatcher.compare(a, b);
        assertThat(ab.confidence()).isEqualTo(FieldMatcher.Confidence.HIGH);
        assertThat(ab.conflicts()).isEmpty();
        assertThat(ab.evidence()).extracting(FieldMatcher.Evidence::factor)
                .contains("name", "type", "constraints", "description", "context", "domain", "usage");
        assertThat(FieldMatcher.compare(a, c).confidence()).isEqualTo(FieldMatcher.Confidence.HIGH);
        assertThat(FieldMatcher.compare(b, c).confidence()).isEqualTo(FieldMatcher.Confidence.HIGH);
    }

    @Test
    void differencesShowAsConflicts() {
        FieldProfile a = f("customerId", "STRING", 12, "[0-9]{12}", null, "CustomerDetails", REPO_A);
        FieldProfile b = f("customerId", "STRING", 20, null, null, "CustomerEntity", REPO_B);
        FieldMatcher.Match m = FieldMatcher.compare(a, b);
        assertThat(m.conflicts()).contains("max length 12 vs 20");
        FieldProfile n = f("customerId", "LONG", null, null, null, "Customer", REPO_C);
        assertThat(FieldMatcher.compare(a, n).conflicts()).anyMatch(c -> c.startsWith("types differ"));
    }

    @Test
    void namesAloneNeverMakeAStrongMatch() {
        // Same name, but nothing else agrees: different type, different objects, no description.
        FieldProfile a = new FieldProfile(UUID.randomUUID(), "status", "status", "STRING", null, null, null, null, null, null, false, null,
                Map.of(), List.of("OPEN", "CLOSED"), null, UUID.randomUUID(), "Account", "accounts", REPO_A, Set.of(), "x");
        FieldProfile b = new FieldProfile(UUID.randomUUID(), "status", "status", "INTEGER", null, null, null, null, null, null, false, null,
                Map.of(), List.of(), null, UUID.randomUUID(), "HttpResult", "platform", REPO_B, Set.of(), "y");
        FieldMatcher.Match m = FieldMatcher.compare(a, b);
        assertThat(m.confidence()).isNotIn(FieldMatcher.Confidence.HIGH, FieldMatcher.Confidence.MEDIUM);
    }

    @Test
    void qualifiersKeepFieldsApart() {
        FieldMatcher.Match m = FieldMatcher.compare(f("firstName", "STRING", 50, null, "Given name", "Person", REPO_A),
                f("lastName", "STRING", 50, null, "Family name", "Person", REPO_B));
        assertThat(m.confidence()).isNull();
        assertThat(m.blockedBy()).contains("first vs last");
        assertThat(FieldMatcher.compare(f("createdAt", "DATE_TIME", null, null, null, "Order", REPO_A),
                f("updatedAt", "DATE_TIME", null, null, null, "Order", REPO_B)).confidence()).isNull();
    }

    @Test
    void differentHeadWordsAreNeverMoreThanWeak() {
        UUID r = UUID.randomUUID();
        var id = FieldMatcher.compare(f("customerId", "STRING", 12, null, "Customer number", "CustomerDetails", r),
                f("customerName", "STRING", 12, null, "Customer name", "CustomerEntity", r));
        assertThat(id.confidence()).isIn(null, FieldMatcher.Confidence.LOW);
        assertThat(id.conflicts().getFirst()).isEqualTo("different words: identifier vs name");
        var codes = FieldMatcher.compare(f("countryCode", "STRING", 2, null, null, "Address", r), f("postalCode", "STRING", 2, null, null, "Address", r));
        assertThat(codes.confidence()).isIn(null, FieldMatcher.Confidence.LOW);
        var lines = FieldMatcher.compare(f("line1", "STRING", 70, null, null, "Address", r), f("addressLine2", "STRING", 70, null, null, "PostalAddress", r));
        assertThat(lines.blockedBy()).contains("1 vs 2");
        // A word naming the other field's object is context, not a difference; one naming its own object is a difference.
        var name = FieldMatcher.compare(f("name", "STRING", 140, null, null, "Customer", r), f("customerName", "STRING", 140, null, null, "CustomerDetails", r));
        assertThat(name.blockedBy()).isNull();
        var numbers = FieldMatcher.compare(f("accountNumber", "STRING", 20, null, null, "AccountEntity", r),
                f("mobileNumber", "STRING", 20, null, null, "CustomerEntity", r));
        assertThat(numbers.confidence()).isIn(null, FieldMatcher.Confidence.LOW);
    }

    @Test
    void customerDetailsAndCustomerProfileOverlap() {
        ObjectProfile details = new ObjectProfile(UUID.randomUUID(), "CustomerDetails", "JAVA_CLASS", "customer", REPO_A, null, List.of(), List.of(
                f("customerId", "STRING", 12, "[0-9]{12}", "Customer number (CIF)", "CustomerDetails", REPO_A),
                f("customerName", "STRING", 140, null, "Full name", "CustomerDetails", REPO_A),
                f("mobileNumber", "STRING", null, null, "Mobile phone", "CustomerDetails", REPO_A),
                f("riskRating", "STRING", 2, null, null, "CustomerDetails", REPO_A)), Set.of(), "a");
        ObjectProfile profile = new ObjectProfile(UUID.randomUUID(), "CustomerProfile", "OPENAPI_SCHEMA", "customer", REPO_B, null, List.of(), List.of(
                f("custId", "STRING", 12, "^[0-9]{12}$", "Customer number (CIF)", "CustomerProfile", REPO_B),
                f("fullName", "STRING", 140, null, "Full name", "CustomerProfile", REPO_B),
                f("phoneNo", "STRING", null, null, "Mobile phone number", "CustomerProfile", REPO_B)), Set.of(), "b");
        ObjectMatcher.Match m = ObjectMatcher.compare(details, profile);
        assertThat(m.matched()).extracting(ObjectMatcher.FieldPair::source).contains("customerId", "mobileNumber");
        assertThat(m.matched()).extracting(ObjectMatcher.FieldPair::target).contains("custId", "phoneNo");
        assertThat(m.onlySource()).contains("riskRating");
        assertThat(m.classification()).isIn(ObjectMatcher.Classification.SEMANTICALLY_EQUIVALENT, ObjectMatcher.Classification.PARTIAL_OVERLAP);
        assertThat(m.recommendation()).isNotBlank();

        ObjectProfile copy = new ObjectProfile(UUID.randomUUID(), "CustomerDetails", "JAVA_CLASS", "customer", REPO_C, null, List.of(),
                details.fields().stream().map(x -> new FieldProfile(UUID.randomUUID(), x.name(), x.serializedName(), x.normalizedType(), null, null,
                        null, x.lengthMax(), null, null, x.required(), null, x.constraints(), List.of(), x.description(), UUID.randomUUID(),
                        "CustomerDetails", "customer", REPO_C, Set.of(), "c")).toList(), Set.of(), "c");
        ObjectMatcher.Match dup = ObjectMatcher.compare(details, copy);
        assertThat(dup.classification()).isEqualTo(ObjectMatcher.Classification.EXACT_DUPLICATE);
        assertThat(dup.consolidate()).isTrue();
    }
}
