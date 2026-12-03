package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Item versions with direct edits (sign-in and approval off): every change to an item gives it its next version. */
class VersionApiTest extends ApiTestSupport {

    Map<String, Integer> versions(String p, String kind) {
        Map<String, Integer> out = new TreeMap<>();
        get("/api/projects/" + p + "/versions").expect(200).json().get("items").forEach(v -> {
            if (v.get("kind").asString().equals(kind) && !v.get("removed").asBoolean()) out.put(v.get("key").asString(), v.get("version").asInt());
        });
        return out;
    }

    @Test
    void eachItemGoesUpByOneWhenItChangesAndOnlyThen() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String order = payload(p, "Order", field("id", "STRING"));
        String pay = post(api + "/endpoints", rest("pay", "POST", "/pay", order, order)).expect(201).id();
        assertThat(versions(p, "ENDPOINT")).containsEntry("pay", 1);
        assertThat(versions(p, "OBJECT")).containsEntry("Order", 1);

        // A change: v2. Saving it again unchanged: still v2.
        Map<String, Object> changed = rest("pay", "POST", "/pay", order, order);
        changed.put("summary", "Take a payment");
        put(api + "/endpoints/" + pay, changed).expect(200);
        put(api + "/endpoints/" + pay, changed).expect(200);
        assertThat(versions(p, "ENDPOINT")).containsEntry("pay", 2);
        assertThat(versions(p, "OBJECT")).containsEntry("Order", 1);

        // A new processing rule is a change to the endpoint.
        post(api + "/endpoints/" + pay + "/rules", rule("VALIDATE", "Check", map("checks", List.of(map("field", "id", "kind", "REQUIRED"))))).expect(201);
        assertThat(versions(p, "ENDPOINT")).containsEntry("pay", 3);

        // A field added to the object: the object's next version.
        put(api + "/payloads/" + order, payloadBody("Order", field("id", "STRING"), field("total", "NUMBER"))).expect(200);
        assertThat(versions(p, "OBJECT")).containsEntry("Order", 2);

        JsonNode history = get(api + "/versions/endpoint/history?key=pay").expect(200).json();
        assertThat(history.size()).isEqualTo(3);
        assertThat(history.get(0).get("version").asInt()).isEqualTo(3);
        assertThat(history.get(1).get("content").get("summary").asString()).isEqualTo("Take a payment");
        assertThat(history.get(2).get("content").has("summary")).isFalse();
    }

    @Test
    void capabilitiesFieldsAndErrorCodesAreVersionedToo() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String l1 = post(api + "/capabilities", map("name", "Payments")).expect(201).id();
        post(api + "/capabilities", map("name", "Cards", "parentId", l1)).expect(201);
        put(api + "/capabilities/" + l1, map("name", "Payments", "channels", List.of("PIB"))).expect(200);
        assertThat(versions(p, "CAPABILITY")).containsEntry("Payments", 2).containsEntry("Payments › Cards", 1);

        String code = post(api + "/error-codes", map("code", "PAY-001", "message", "Declined", "category", "VALIDATION")).expect(201).id();
        put(api + "/error-codes/" + code, map("code", "PAY-001", "message", "Card declined", "category", "VALIDATION")).expect(200);
        assertThat(versions(p, "ERROR_CODE")).containsEntry("PAY-001", 2);

        String f = post(api + "/field-definitions", field("currency", "STRING")).expect(201).id();
        put(api + "/field-definitions/" + f, field("currency", "STRING", "maxLength", 3)).expect(200);
        assertThat(versions(p, "FIELD")).containsEntry("currency", 2);
    }

    @Test
    void aRemovedItemEndsWithARemovalVersionAndComingBackContinuesItsHistory() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String code = post(api + "/error-codes", map("code", "GEN-001", "message", "Oops", "category", "BUSINESS")).expect(201).id();
        delete(api + "/error-codes/" + code).expect(204);
        JsonNode history = get(api + "/versions/error-code/history?key=GEN-001").json();
        assertThat(history.get(0).get("version").asInt()).isEqualTo(2);
        assertThat(history.get(0).get("removed").asBoolean()).isTrue();
        post(api + "/error-codes", map("code", "GEN-001", "message", "Oops", "category", "BUSINESS")).expect(201);
        assertThat(versions(p, "ERROR_CODE")).containsEntry("GEN-001", 3);
    }
}
