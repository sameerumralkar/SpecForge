package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Error code nomenclature: Application code + Repository + Error code. Applications and repositories have error code
 * prefixes; a field's basic rules have their own codes (proposed, kept on the field wherever it is used); the mapping
 * lists each API with the full codes it answers with, and why.
 */
class ErrorCodeNomenclatureApiTest extends ApiTestSupport {

    @Test
    void applicationsAndRepositoriesHaveErrorCodePrefixes() {
        String tag = tag();
        String app = post("/api/reference-data/application", map("code", "Cards " + tag, "errorPrefix", "c" + tag)).expect(201).id();
        assertThat(get("/api/reference-data").json().get("applications").toString()).contains("\"errorPrefix\":\"C" + tag + "\"");
        // Letters and digits, starting with a letter; unique among applications.
        assertThat(post("/api/reference-data/application", map("code", "Bad " + tag, "errorPrefix", "1X")).expect(400).errorsFor("errorPrefix"))
                .anyMatch(m -> m.contains("2 to 10 letters or digits"));
        assertThat(post("/api/reference-data/application", map("code", "Twin " + tag, "errorPrefix", "C" + tag)).expect(400).errorsFor("errorPrefix"))
                .anyMatch(m -> m.contains("already uses"));
        // Left out on a change: kept; empty: cleared. Channels have none.
        put("/api/reference-data/application/" + app, map("code", "Cards " + tag, "label", "Card payments")).expect(200);
        assertThat(get("/api/reference-data").json().get("applications").toString()).contains("C" + tag);
        put("/api/reference-data/application/" + app, map("code", "Cards " + tag, "errorPrefix", "")).expect(200);
        assertThat(get("/api/reference-data").json().get("applications").toString()).doesNotContain("\"errorPrefix\":\"C" + tag + "\"");
        assertThat(post("/api/reference-data/channel", map("code", "CH" + tag, "errorPrefix", "CH")).expect(400).errorsFor("errorPrefix")).isNotEmpty();
    }

    @Test
    void fieldRulesGetTheirOwnCodesAndEachApiAnswersWithItsFullCode() {
        String tag = tag();
        String app = "Payments " + tag, repo = "payments/hub-" + tag.toLowerCase();
        post("/api/reference-data/application", map("code", app, "errorPrefix", "P" + tag)).expect(201);
        post("/api/reference-data/repositories", map("code", repo, "application", app, "errorPrefix", "H" + tag)).expect(201);
        String p = newProject();
        String base = "/api/projects/" + p;

        // A field with two basic rules: SpecForge proposes a code for each (numbered from E1001 here).
        Map<String, Object> customerId = field("customerId", "STRING", "required", true, "maxLength", 12);
        JsonNode proposal = post(base + "/error-codes/propose", customerId).expect(200).json();
        assertThat(proposal.get("created").toString()).contains("E1001", "E1002");
        String required = proposal.at("/codes/REQUIRED/id").asString(), tooLong = proposal.at("/codes/MAX_LENGTH/id").asString();
        assertThat(proposal.at("/codes/REQUIRED/message").asString()).isEqualTo("customerId is required");
        assertThat(proposal.at("/codes/MAX_LENGTH/message").asString()).isEqualTo("customerId is longer than 12");
        // Proposing again for another field with the same rule reuses the code with the same message.
        assertThat(post(base + "/error-codes/propose", field("customerId", "STRING", "required", true)).expect(200).json()
                .get("reused").toString()).contains("E1001");

        // The codes go on the field; they stay wherever the field is used.
        customerId.put("constraintErrorCodeIds", Map.of("REQUIRED", required, "MAX_LENGTH", tooLong));
        String request = payload(p, "PaymentRequest", customerId, field("amount", "DECIMAL"));
        JsonNode saved = get(base + "/payloads/" + request).json();
        assertThat(saved.at("/fields/0/constraintErrorCodeIds/REQUIRED").asString()).isEqualTo(required);
        Map<String, Object> pay = rest("pay", "POST", "/pay", request, request);
        pay.put("application", app);
        pay.put("repository", repo);
        post(base + "/endpoints", pay).expect(201);
        post(base + "/endpoints", rest("refund", "POST", "/refund", request, request)).expect(201);

        // The mapping: each API with the full codes it answers with, and why.
        JsonNode mapping = get(base + "/error-codes/mapping").json();
        String full = "P" + tag + "-H" + tag + "-E1001";
        JsonNode row = null;
        for (JsonNode r : mapping.get("rows")) if (r.get("endpoint").asString().equals("pay") && r.get("code").asString().equals("E1001")) row = r;
        assertThat(row).isNotNull();
        assertThat(row.get("fullCode").asString()).isEqualTo(full);
        assertThat(row.get("source").asString()).isEqualTo("FIELD_CONSTRAINT");
        assertThat(row.get("constraint").asString()).isEqualTo("REQUIRED");
        assertThat(row.get("field").asString()).isEqualTo("customerId");
        assertThat(row.get("object").asString()).isEqualTo("PaymentRequest");
        // An API with no application or repository answers with the base code, and the mapping says why.
        assertThat(mapping.get("rows").toString()).contains("\"endpoint\":\"refund\"", "\"fullCode\":\"E1001\"");
        assertThat(mapping.get("problems").toString()).contains("refund has no application", "refund has no repository");
        // The spec: the full code on the operation, and the field rule's base code on the schema.
        String spec = get(base + "/specs").json().toString();
        assertThat(spec).contains(full, "x-validation-errors");

        // The error code knows where it is used.
        assertThat(get(base + "/error-codes/" + required).json().get("links").toString()).contains("CONSTRAINT", "PaymentRequest.customerId: required");

        // Taking a rule off the field drops its code; deleting a code takes it off the field.
        put(base + "/payloads/" + request, payloadBody("PaymentRequest", field("customerId", "STRING", "required", true),
                field("amount", "DECIMAL"))).expect(200);
        assertThat(get(base + "/payloads/" + request).json().at("/fields/0/constraintErrorCodeIds").toString()).contains("REQUIRED")
                .doesNotContain("MAX_LENGTH");
        delete(base + "/error-codes/" + required).expect(204);
        assertThat(get(base + "/payloads/" + request).json().at("/fields/0/constraintErrorCodeIds").toString()).doesNotContain("REQUIRED");
    }

    @Test
    void fieldInventoryEntriesKeepTheirRuleCodesThroughExportAndImport() {
        String p = newProject();
        String base = "/api/projects/" + p;
        Map<String, Object> f = field("accountNumber", "STRING", "required", true, "pattern", "[0-9]{10}");
        JsonNode proposal = post(base + "/error-codes/propose", f).expect(200).json();
        f.put("constraintErrorCodeIds", Map.of("REQUIRED", proposal.at("/codes/REQUIRED/id").asString(),
                "PATTERN", proposal.at("/codes/PATTERN/id").asString()));
        post(base + "/field-definitions", f).expect(201);
        JsonNode export = get(base + "/export").expect(200).json();
        assertThat(export.get("fieldInventory").toString()).contains("\"constraintErrorCodes\"", "\"PATTERN\":\"E100");
        String copy = call(HttpMethod.POST, "/api/projects/import?name=Copy " + tag(), export).expect(201).json().at("/project/id").asString();
        track(copy);
        JsonNode entry = get("/api/projects/" + copy + "/field-definitions").json().get(0);
        assertThat(entry.at("/field/constraintErrorCodeIds").size()).isEqualTo(2);
    }

    private static String tag() {
        return Long.toString(System.nanoTime(), 36).toUpperCase().replaceAll("[^A-Z]", "X").substring(0, 6);
    }
}
