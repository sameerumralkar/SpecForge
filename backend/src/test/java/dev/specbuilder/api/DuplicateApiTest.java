package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Duplicate checks: names and codes that differ only in letter case or separators are refused; look-alikes
 * (the same fields, the same checks, the same step, the same message) answer 409 until confirmed with
 * allowDuplicate=true.
 */
class DuplicateApiTest extends ApiTestSupport {

    private static JsonNode only(Response r) {
        assertThat(r.json().get("title").asString()).isEqualTo("Possible duplicate");
        assertThat(r.json().get("duplicates").size()).isEqualTo(1);
        return r.json().get("duplicates").get(0);
    }

    @Test
    void objectsWithTheSameFields() {
        String p = newProject();
        String base = "/api/projects/" + p + "/payloads";
        String money = post(base, map("name", "Money", "role", "OBJECT", "fields", List.of(field("value", "DECIMAL"), field("currency", "STRING")))).expect(201).id();

        // Same fields, in another order and letter case: a look-alike.
        Object amount = map("name", "Amount", "fields", List.of(field("Currency", "STRING"), field("value", "DECIMAL")));
        JsonNode dup = only(post(base, amount).expect(409));
        assertThat(dup.get("existingId").asString()).isEqualTo(money);
        assertThat(dup.get("message").asString()).isEqualTo("has the same fields as Money");
        String amountId = post(base + "?allowDuplicate=true", amount).expect(201).id();

        // Once accepted, a rename doesn't ask again; changing the fields into a look-alike does.
        put(base + "/" + amountId, map("name", "Price", "fields", List.of(field("Currency", "STRING"), field("value", "DECIMAL")))).expect(200);
        String other = post(base, map("name", "Other", "fields", List.of(field("x", "STRING")))).expect(201).id();
        put(base + "/" + other, map("name", "Other", "fields", List.of(field("value", "DECIMAL"), field("currency", "STRING")))).expect(409);

        // Names that differ only in letter case or '_' are the same name: refused outright.
        assertThat(post(base + "?allowDuplicate=true", map("name", "MONEY", "fields", List.of())).expect(400).errorsFor("name"))
                .containsExactly("another payload is already called 'Money'");
        // Different fields: no question.
        post(base, map("name", "Address", "fields", List.of(field("street", "STRING")))).expect(201);
    }

    @Test
    void inventoryFieldsWithTheSameChecksOrName() {
        String p = newProject();
        String base = "/api/projects/" + p + "/field-definitions";
        post(base, map("name", "customerId", "type", "STRING", "pattern", "[0-9]{8}")).expect(201);

        assertThat(post(base, map("name", "customer_id", "type", "STRING")).expect(400).errorsFor("name"))
                .singleElement().asString().contains("same name as 'customerId'");
        JsonNode dup = only(post(base, map("name", "clientNumber", "type", "STRING", "pattern", "[0-9]{8}")).expect(409));
        assertThat(dup.get("existingName").asString()).isEqualTo("customerId");
        post(base + "?allowDuplicate=true", map("name", "clientNumber", "type", "STRING", "pattern", "[0-9]{8}")).expect(201);
        // Plain text fields with no checks aren't look-alikes of each other.
        post(base, map("name", "note", "type", "STRING")).expect(201);
        post(base, map("name", "remark", "type", "STRING")).expect(201);
    }

    @Test
    void stepsThatDoTheSameThing() {
        String p = newProject();
        String order = payload(p, "Order", field("id", "UUID"));
        String endpoint = post("/api/projects/" + p + "/endpoints", rest("createOrder", "POST", "/orders", order, order)).expect(201).id();
        String rules = "/api/projects/" + p + "/endpoints/" + endpoint + "/rules";
        Object save = rule("PERSIST", "Save order", map("entityName", "OrderEntity"));
        post(rules, save).expect(201);

        JsonNode dup = only(post(rules, rule("PERSIST", "Store order", map("entityName", "OrderEntity"))).expect(409));
        assertThat(dup.get("message").asString()).isEqualTo("does exactly what step 1 'Save order' does");
        assertThat(post(rules, rule("PERSIST", "save-order", map("entityName", "OtherEntity"))).expect(400).errorsFor("name"))
                .singleElement().asString().contains("same name as 'Save order'");
        // A condition makes it a different step.
        Object conditional = map("type", "PERSIST", "name", "Store order", "condition", "id != null", "config", map("entityName", "OrderEntity"));
        post(rules, conditional).expect(201);
    }

    @Test
    void errorCodesThatSayTheSame() {
        String p = newProject();
        String base = "/api/projects/" + p + "/error-codes";
        post(base, map("code", "PAY-001", "message", "Insufficient funds", "category", "BUSINESS")).expect(201);

        assertThat(post(base, map("code", "PAY_001", "message", "Other", "category", "BUSINESS")).expect(400).errorsFor("code"))
                .singleElement().asString().contains("same code as PAY-001");
        JsonNode dup = only(post(base, map("code", "PAY-002", "message", "insufficient  funds.", "category", "BUSINESS")).expect(409));
        assertThat(dup.get("message").asString()).isEqualTo("says the same as PAY-001 ('Insufficient funds')");
        post(base + "?allowDuplicate=true", map("code", "PAY-002", "message", "insufficient  funds.", "category", "BUSINESS")).expect(201);
    }

    @Test
    void importsAndTheSampleAreNotAskedAboutLookAlikes() {
        String p = post("/api/projects/samples/order-service", null).expect(201).id();
        track(p);
        JsonNode export = get("/api/projects/" + p + "/export").json();
        String copy = post("/api/projects/import", export).expect(201).json().at("/project/id").asString();
        track(copy);
    }
}
