package dev.specbuilder.intel;

import dev.specbuilder.security.AccessRules;
import dev.specbuilder.security.Feature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** The canonical registry: versions and approval, drafting from what repositories define, and use in projects. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=false",
        "specforge.intel.workspace=target/intel-registry-workspace",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-registry-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class CanonicalRegistryApiTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path EXAMPLES = Path.of("../examples/repositories").toAbsolutePath().normalize();

    @Autowired
    MockMvc mvc;
    final List<String> repos = new ArrayList<>();
    final String tag = UUID.randomUUID().toString().substring(0, 6);

    @AfterEach
    void cleanUp() throws Exception {
        for (String id : repos) mvc.perform(delete("/api/intel/repositories/" + id));
    }

    JsonNode call(String method, String url, Object body, int expected) throws Exception {
        var req = switch (method) {
            case "POST" -> post(url);
            case "PUT" -> put(url);
            case "DELETE" -> delete(url);
            default -> get(url);
        };
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body instanceof String s ? s : JSON.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String text = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(method + " " + url + " -> " + text).isEqualTo(expected);
        return text.isEmpty() ? null : JSON.readTree(text);
    }

    Map<String, Object> def(String type, Integer maxLength) {
        Map<String, Object> d = new HashMap<>();
        d.put("type", type);
        d.put("maxLength", maxLength);
        d.put("description", "The " + type.toLowerCase() + " value");
        return d;
    }

    String field(String name, String domainId, Map<String, Object> def) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "definition", def));
        if (domainId != null) body.put("domainId", domainId);
        return call("POST", "/api/canonical/fields", body, 201).at("/summary/id").asString();
    }

    String openVersion(String kind, String id) throws Exception {
        return call("GET", "/api/canonical/" + kind + "/" + id, null, 200).at("/open/id").asString();
    }

    void approve(String kind, String id) throws Exception {
        String v = openVersion(kind, id);
        JsonNode d = call("GET", "/api/canonical/versions/" + v, null, 200);
        if (d.get("status").asString().equals("DRAFT") || d.get("status").asString().equals("REJECTED")) {
            call("POST", "/api/canonical/versions/" + v + "/submit", null, 200);
        }
        call("POST", "/api/canonical/versions/" + v + "/approve", Map.of("comment", "ok"), 200);
    }

    Map<String, Object> member(String fieldId, boolean required) {
        return Map.of("canonicalFieldId", fieldId, "required", required);
    }

    @Test
    void versionsAreApprovedOnceAndNeverChange() throws Exception {
        String domain = call("POST", "/api/canonical/domains", Map.of("name", "customer-" + tag, "owner", "CRM team"), 201).get("id").asString();
        call("POST", "/api/canonical/domains", Map.of("name", "Customer-" + tag), 400);

        String id = field("customerId", domain, def("STRING", 12));
        call("POST", "/api/canonical/fields", Map.of("name", "customerId", "domainId", domain, "definition", def("STRING", 12)), 400);
        call("POST", "/api/canonical/fields", Map.of("name", "bad name", "definition", def("OBJECT", null)), 400);
        JsonNode detail = call("GET", "/api/canonical/fields/" + id, null, 200);
        assertThat(detail.at("/summary/status").asString()).isEqualTo("DRAFT");
        assertThat(detail.at("/open/status").asString()).isEqualTo("DRAFT");
        assertThat(detail.get("current").isNull()).isTrue();

        // Approve v1; it can't change any more.
        approve("fields", id);
        detail = call("GET", "/api/canonical/fields/" + id, null, 200);
        assertThat(detail.at("/summary/currentVersion").asInt()).isEqualTo(1);
        assertThat(detail.at("/current/status").asString()).isEqualTo("APPROVED");
        call("PUT", "/api/canonical/fields/" + id + "/draft", Map.of("name", "customerId", "domainId", domain, "definition", def("STRING", 20)), 400);

        // v2: a longer id. Rejected (with a reason), reworked, approved; v1 is superseded but kept.
        String v2 = call("POST", "/api/canonical/fields/" + id + "/versions", null, 200).get("id").asString();
        call("POST", "/api/canonical/fields/" + id + "/versions", null, 400);
        call("PUT", "/api/canonical/fields/" + id + "/draft", Map.of("name", "customerId", "domainId", domain, "definition", def("STRING", 20),
                "changeNote", "CIF grows to 20"), 200);
        call("POST", "/api/canonical/versions/" + v2 + "/submit", null, 200);
        call("PUT", "/api/canonical/fields/" + id + "/draft", Map.of("name", "customerId", "domainId", domain, "definition", def("STRING", 30)), 400);
        assertThat(call("GET", "/api/canonical/queue", null, 200).get("versions").toString()).contains(v2);
        assertThat(call("GET", "/api/canonical/versions/" + v2 + "/diff", null, 200).get("changes").toString()).contains("maxLength: 12 → 20");
        call("POST", "/api/canonical/versions/" + v2 + "/reject", Map.of(), 400);
        assertThat(call("POST", "/api/canonical/versions/" + v2 + "/reject", Map.of("comment", "agree the length with the CIF team"), 200)
                .get("status").asString()).isEqualTo("REJECTED");
        approve("fields", id);
        detail = call("GET", "/api/canonical/fields/" + id, null, 200);
        assertThat(detail.at("/summary/currentVersion").asInt()).isEqualTo(2);
        assertThat(detail.get("versions").toString()).contains("SUPERSEDED");

        // An object's fields must be approved first; submitting the object sends its draft fields too.
        String email = field("emailAddress", domain, def("STRING", 254));
        String customer = call("POST", "/api/canonical/objects", Map.of("name", "Customer", "domainId", domain, "description", "A customer",
                "members", List.of(member(id, true), member(email, false))), 201).at("/summary/id").asString();
        String cv = openVersion("objects", customer);
        call("POST", "/api/canonical/versions/" + cv + "/submit", null, 200);
        assertThat(call("GET", "/api/canonical/fields/" + email, null, 200).at("/open/status").asString()).isEqualTo("SUBMITTED");
        JsonNode refused = call("POST", "/api/canonical/versions/" + cv + "/approve", null, 400);
        assertThat(refused.toString()).contains("approve field emailAddress first");
        approve("fields", email);
        call("POST", "/api/canonical/versions/" + cv + "/approve", null, 200);
        JsonNode obj = call("GET", "/api/canonical/objects/" + customer, null, 200);
        assertThat(obj.at("/current/members/0/fieldVersion").asInt()).isEqualTo(2);
        assertThat(obj.at("/current/members/0/propertyName").asString()).isEqualTo("customerId");

        // Relationships pin the related object's approved version; the OpenAPI components stand alone.
        String line1 = field("line1", domain, def("STRING", 70));
        approve("fields", line1);
        String address = call("POST", "/api/canonical/objects", Map.of("name", "Address", "domainId", domain, "members", List.of(member(line1, true))), 201)
                .at("/summary/id").asString();
        approve("objects", address);
        call("POST", "/api/canonical/objects/" + customer + "/versions", null, 200);
        call("PUT", "/api/canonical/objects/" + customer + "/draft", Map.of("name", "Customer", "domainId", domain, "description", "A customer",
                "members", List.of(member(id, true), member(email, false)),
                "relationships", List.of(Map.of("targetObjectId", address, "type", "COMPOSES", "propertyName", "homeAddress", "cardinality", "0..1")),
                "changeNote", "adds the home address"), 200);
        assertThat(call("GET", "/api/canonical/versions/" + openVersion("objects", customer) + "/diff", null, 200).get("changes").toString())
                .contains("relationship homeAddress");
        approve("objects", customer);
        String yaml = call("GET", "/api/canonical/objects/" + customer + "/openapi", null, 200).get("yaml").asString();
        assertThat(yaml).contains("Customer:", "Address:", "$ref: \"#/components/schemas/Address\"", "maxLength: 20", "x-canonical");
        assertThat(call("GET", "/api/canonical/objects/" + customer + "/openapi?version=1", null, 200).get("yaml").asString()).doesNotContain("  Address:");

        // A domain in use can't go; history lists every version.
        call("DELETE", "/api/canonical/domains/" + domain, null, 400);
        assertThat(call("GET", "/api/canonical/versions?kind=OBJECT", null, 200).toString()).contains("adds the home address");
    }

    @Test
    void draftsFromWhatRepositoriesDefineAndMapsThem() throws Exception {
        String java = scanned("java-" + tag, EXAMPLES.resolve("customer-service-java"));
        scanned("openapi-" + tag, EXAMPLES.resolve("customer-profile-api"));
        awaitAnalysis();
        JsonNode details = call("GET", "/api/intel/objects?q=CustomerDetails&repositoryId=" + java, null, 200).at("/items/0");
        String detailsId = details.get("id").asString();
        String before = call("GET", "/api/intel/objects/" + detailsId, null, 200).toString();

        // A field from customerId + custId: the Java definition, the other name as an alias, both proposed as mappings.
        List<String> ids = new ArrayList<>();
        for (JsonNode f : call("GET", "/api/intel/fields?q=custId&size=50", null, 200).get("items")) ids.add(f.get("id").asString());
        String javaId = null;
        for (JsonNode f : call("GET", "/api/intel/objects/" + detailsId, null, 200).get("fields")) {
            if (f.get("name").asString().equals("customerId")) javaId = f.get("id").asString();
        }
        ids.addFirst(javaId);
        JsonNode made = call("POST", "/api/canonical/fields/from-discovered", Map.of("discoveredFieldIds", ids), 200);
        assertThat(made.at("/detail/summary/name").asString()).isEqualTo("customerId");
        assertThat(made.at("/detail/open/definition/aliases").toString()).contains("custId");
        assertThat(made.at("/detail/mappings").size()).isEqualTo(ids.size());
        assertThat(made.at("/detail/mappings/0/status").asString()).isEqualTo("PROPOSED");
        call("POST", "/api/canonical/fields/from-discovered", Map.of("discoveredFieldIds", List.of()), 400);

        // An object from the workbench: members for its fields, a note for the address it holds (no canonical Address yet).
        JsonNode obj = call("POST", "/api/canonical/objects/from-workbench", Map.of("discoveredObjectId", detailsId), 200);
        String objectId = obj.at("/detail/summary/id").asString();
        assertThat(obj.at("/detail/open/members").toString()).contains("\"customerId\"", "emailAddress");
        assertThat(obj.get("notes").toString()).contains("homeAddress holds Address, which has no canonical object yet");
        assertThat(obj.at("/detail/mappings/0/discovered/name").asString()).isEqualTo("CustomerDetails");

        // Submitting the object sends its fields; approving them and it approves the mappings with them.
        call("POST", "/api/canonical/versions/" + obj.at("/detail/open/id").asString() + "/submit", null, 200);
        for (JsonNode m : call("GET", "/api/canonical/objects/" + objectId, null, 200).at("/open/members")) approve("fields", m.get("canonicalFieldId").asString());
        call("POST", "/api/canonical/versions/" + obj.at("/detail/open/id").asString() + "/approve", null, 200);
        JsonNode mapped = call("GET", "/api/canonical/discovered/objects/" + detailsId + "/mappings", null, 200);
        assertThat(mapped.get(0).get("status").asString()).isEqualTo("APPROVED");
        assertThat(mapped.get(0).get("canonicalName").asString()).isEqualTo("CustomerDetails");

        // A mapping proposed later waits in the queue, and needs a reason to reject.
        String summaryId = call("GET", "/api/intel/objects?q=CustomerSummary&repositoryId=" + java, null, 200).at("/items/0/id").asString();
        JsonNode proposed = call("POST", "/api/canonical/mappings", Map.of("kind", "OBJECT", "canonicalId", objectId, "discoveredIds", List.of(summaryId),
                "mappingType", "PARTIAL"), 200);
        String mappingId = proposed.get(0).get("id").asString();
        assertThat(call("GET", "/api/canonical/queue", null, 200).get("mappings").toString()).contains(mappingId);
        call("POST", "/api/canonical/mappings/objects/" + mappingId + "/reject", Map.of(), 400);
        call("POST", "/api/canonical/mappings/objects/" + mappingId + "/reject", Map.of("comment", "a summary, not the customer"), 200);

        // The discovered definition is exactly as it was.
        assertThat(call("GET", "/api/intel/objects/" + detailsId, null, 200).toString()).isEqualTo(before);
    }

    @Test
    void projectsUseApprovedVersionsAsTheirOwnObjects() throws Exception {
        String line1 = field("line1x" + tag, null, def("STRING", 70));
        String code = field("postcodeX" + tag, null, def("STRING", 10));
        approve("fields", line1);
        approve("fields", code);
        String address = call("POST", "/api/canonical/objects", Map.of("name", "AddressX" + tag, "members", List.of(member(line1, true))), 201)
                .at("/summary/id").asString();
        approve("objects", address);
        String party = call("POST", "/api/canonical/objects", Map.of("name", "PartyX" + tag, "members", List.of(member(code, false)),
                "relationships", List.of(Map.of("targetObjectId", address, "type", "COMPOSES", "propertyName", "addresses", "cardinality", "0..*"))), 201)
                .at("/summary/id").asString();
        // Not approved yet: can't be used.
        String project = call("POST", "/api/projects", Map.of("name", "Canonical use " + tag, "version", "1.0.0", "basePackage", "com.example.canon" + tag.replaceAll("[^a-z]", "")),
                201).get("id").asString();
        call("POST", "/api/projects/" + project + "/canonical-objects", Map.of("canonicalObjectId", party), 400);
        approve("objects", party);

        JsonNode used = call("POST", "/api/projects/" + project + "/canonical-objects", Map.of("canonicalObjectId", party), 200);
        assertThat(used.get("created").toString()).contains("PartyX" + tag, "AddressX" + tag);
        JsonNode payloads = call("GET", "/api/projects/" + project + "/payloads", null, 200);
        assertThat(payloads.toString()).contains("\"addresses\"", "\"line1x" + tag + "\"");
        call("POST", "/api/projects/" + project + "/canonical-objects", Map.of("canonicalObjectId", party), 400);
        JsonNode refs = call("GET", "/api/projects/" + project + "/canonical-objects", null, 200);
        assertThat(refs.size()).isEqualTo(2);
        // The project's OpenAPI holds them as its own components: nothing refers outside the document.
        String partyPayload = null;
        for (JsonNode p : payloads) if (p.get("name").asString().equals("PartyX" + tag)) partyPayload = p.get("id").asString();
        Map<String, Object> endpoint = new HashMap<>(Map.of("kind", "REST", "name", "getParty", "httpMethod", "GET", "path", "/parties",
                "parameters", List.of(), "responses", List.of(Map.of("statusCode", "200", "description", "OK", "payloadId", partyPayload))));
        call("POST", "/api/projects/" + project + "/endpoints", endpoint, 201);
        String openapi = mvc.perform(get("/api/projects/" + project + "/specs/openapi.yaml")).andReturn().getResponse().getContentAsString();
        assertThat(openapi).contains("PartyX" + tag + ":", "AddressX" + tag + ":", "#/components/schemas/AddressX" + tag);
        assertThat(refs.get(0).get("modified").asBoolean()).isFalse();

        // Export keeps the link, and an import restores it.
        JsonNode export = call("GET", "/api/projects/" + project + "/export", null, 200);
        assertThat(export.toString()).contains("\"canonical\"", party);
        ((tools.jackson.databind.node.ObjectNode) export.get("project")).put("name", "Canonical copy " + tag);
        String copy = call("POST", "/api/projects/import", export.toString(), 201).at("/project/id").asString();
        assertThat(call("GET", "/api/projects/" + copy + "/canonical-objects", null, 200).size()).isEqualTo(2);

        // A newer approved version: the project can move to it, unless it changed its copy (then only when forced).
        call("POST", "/api/canonical/objects/" + address + "/versions", null, 200);
        call("PUT", "/api/canonical/objects/" + address + "/draft", Map.of("name", "AddressX" + tag, "members", List.of(member(line1, true), member(code, true))), 200);
        approve("objects", address);
        call("POST", "/api/canonical/objects/" + party + "/versions", null, 200);
        call("PUT", "/api/canonical/objects/" + party + "/draft", Map.of("name", "PartyX" + tag, "members", List.of(member(code, false)),
                "relationships", List.of(Map.of("targetObjectId", address, "type", "COMPOSES", "propertyName", "addresses", "cardinality", "0..*"))), 200);
        approve("objects", party);
        JsonNode partyRef = null;
        for (JsonNode r : call("GET", "/api/projects/" + project + "/canonical-objects", null, 200)) {
            if (r.get("canonicalObjectId").asString().equals(party)) partyRef = r;
        }
        assertThat(partyRef.get("updateAvailable").asBoolean()).isTrue();
        JsonNode addressPayload = null;
        for (JsonNode p : payloads) if (p.get("name").asString().equals("AddressX" + tag)) addressPayload = p;
        ((tools.jackson.databind.node.ObjectNode) addressPayload).put("description", "changed here");
        call("PUT", "/api/projects/" + project + "/payloads/" + addressPayload.get("id").asString(), addressPayload.toString(), 200);
        String refId = partyRef.get("id").asString();
        assertThat(call("POST", "/api/projects/" + project + "/canonical-objects/" + refId + "/update", Map.of(), 400).toString())
                .contains("changed in this project");
        JsonNode updated = call("POST", "/api/projects/" + project + "/canonical-objects/" + refId + "/update", Map.of("force", true), 200);
        assertThat(updated.get("updated").toString()).contains("AddressX" + tag);
        for (JsonNode r : updated.get("references")) {
            assertThat(r.get("updateAvailable").asBoolean()).isFalse();
            assertThat(r.get("modified").asBoolean()).isFalse();
        }

        // Unlinking keeps the project's object.
        call("DELETE", "/api/projects/" + project + "/canonical-objects/" + refId, null, 204);
        assertThat(call("GET", "/api/projects/" + project + "/payloads", null, 200).toString()).contains("PartyX" + tag);
        assertThat(call("GET", "/api/projects/" + project + "/canonical-objects", null, 200).size()).isEqualTo(1);
    }

    @Test
    void projectsUseApprovedCanonicalFieldsInTheirFieldInventory() throws Exception {
        String iban = field("ibanF" + tag, null, def("STRING", 34));
        String draft = field("draftF" + tag, null, def("STRING", 5));
        String project = call("POST", "/api/projects", Map.of("name", "Canonical fields " + tag, "version", "1.0.0",
                "basePackage", "com.example.canonf" + tag.replaceAll("[^a-z]", "")), 201).get("id").asString();
        String fields = "/api/projects/" + project + "/canonical-fields";

        // Only approved versions can be used.
        assertThat(call("POST", fields, Map.of("canonicalFieldIds", List.of(iban)), 400).toString()).contains("no approved version");
        approve("fields", iban);
        // A project field of the same name that isn't a copy is never taken for the canonical one: nothing is copied.
        JsonNode own = call("POST", "/api/projects/" + project + "/field-definitions", Map.of("name", "IBANF" + tag, "type", "STRING"), 201);
        assertThat(call("POST", fields, Map.of("canonicalFieldIds", List.of(iban)), 400).toString()).contains("its own field called IBANF" + tag);
        call("DELETE", "/api/projects/" + project + "/field-definitions/" + own.get("id").asString(), null, 204);

        JsonNode used = call("POST", fields, Map.of("canonicalFieldIds", List.of(iban)), 200);
        assertThat(used.get("created").toString()).contains("ibanF" + tag + " (v1)");
        JsonNode entry = only(call("GET", "/api/projects/" + project + "/field-definitions", null, 200));
        assertThat(entry.at("/field/maxLength").asInt()).isEqualTo(34);
        assertThat(entry.at("/canonical/fieldId").asString()).isEqualTo(iban);
        assertThat(entry.at("/canonical/version").asInt()).isEqualTo(1);
        assertThat(entry.at("/canonical/modified").asBoolean()).isFalse();
        // Using it again keeps the copy; the canonical field lists the project.
        assertThat(call("POST", fields, Map.of("canonicalFieldIds", List.of(iban)), 200).get("kept").toString()).contains("ibanF" + tag);
        assertThat(call("GET", "/api/canonical/fields/" + iban, null, 200).get("projects").toString()).contains("Canonical fields " + tag);
        // The discovered and canonical definitions are untouched; a draft canonical field still can't be used.
        call("POST", fields, Map.of("canonicalFieldIds", List.of(draft)), 400);

        // Export keeps the link, and an import restores it.
        JsonNode export = call("GET", "/api/projects/" + project + "/export", null, 200);
        assertThat(export.get("canonicalFields").toString()).contains(iban);
        ((tools.jackson.databind.node.ObjectNode) export.get("project")).put("name", "Canonical fields copy " + tag);
        String copy = call("POST", "/api/projects/import", export.toString(), 201).at("/project/id").asString();
        assertThat(only(call("GET", "/api/projects/" + copy + "/field-definitions", null, 200)).at("/canonical/fieldId").asString()).isEqualTo(iban);

        // A newer approved version: the copy can move to it, unless the project changed it (then only when forced).
        call("POST", "/api/canonical/fields/" + iban + "/versions", null, 200);
        call("PUT", "/api/canonical/fields/" + iban + "/draft", Map.of("name", "ibanF" + tag, "definition", def("STRING", 42)), 200);
        approve("fields", iban);
        entry = only(call("GET", "/api/projects/" + project + "/field-definitions", null, 200));
        assertThat(entry.at("/canonical/latestVersion").asInt()).isEqualTo(2);
        String entryId = entry.get("id").asString();

        // Lineage follows the recorded link both ways, and stops at the entry: which objects took it isn't recorded.
        JsonNode down = call("GET", "/api/intel/lineage/CANONICAL_FIELD/" + iban, null, 200);
        assertThat(down.get("nodes").toString()).contains("\"PROJECT_FIELD\"", "field inventory of Canonical fields " + tag);
        JsonNode copied = null;
        for (JsonNode e : down.get("edges")) if (e.get("to").asString().equals("PROJECT_FIELD:" + entryId)) copied = e;
        assertThat(copied.get("from").asString()).isEqualTo("CANONICAL_FIELD:" + iban);
        assertThat(copied.get("relation").asString()).isEqualTo("copied into");
        assertThat(copied.get("basis").asString()).isEqualTo("RECORDED");
        assertThat(copied.get("detail").asString()).isEqualTo("v1");
        assertThat(down.get("notes").toString()).contains("lineage stops at the entry");
        JsonNode up = call("GET", "/api/intel/lineage/PROJECT_FIELD/" + entryId, null, 200);
        assertThat(up.get("nodes").toString()).contains("CANONICAL_FIELD:" + iban);
        // Impact of v2: the project's copy, compared against the v1 it holds.
        String v2 = call("GET", "/api/canonical/fields/" + iban, null, 200).at("/current/id").asString();
        JsonNode impact = call("GET", "/api/intel/impact/canonical-versions/" + v2, null, 200);
        JsonNode item = null;
        List<String> copies = new ArrayList<>();
        for (JsonNode f : impact.get("fields")) {
            if (!f.get("kind").asString().equals("PROJECT_FIELD")) continue;
            copies.add(f.get("detail").asString());
            if (f.get("id").asString().equals(entryId)) item = f;
        }
        // Both projects holding a copy: this one and the one imported from its export.
        assertThat(copies).containsExactlyInAnyOrder("field inventory of Canonical fields " + tag, "field inventory of Canonical fields copy " + tag);
        assertThat(item.get("why").asString()).isEqualTo("copy of v1");
        assertThat(item.get("level").isNull()).isFalse();
        assertThat(impact.get("comparisons").toString()).contains("field inventory · ibanF" + tag + " (copy of v1)", "maxLength");
        Map<String, Object> changed = new HashMap<>(Map.of("name", "ibanF" + tag, "type", "STRING", "maxLength", 30));
        call("PUT", "/api/projects/" + project + "/field-definitions/" + entryId, changed, 200);
        assertThat(only(call("GET", "/api/projects/" + project + "/field-definitions", null, 200)).at("/canonical/modified").asBoolean()).isTrue();
        assertThat(call("POST", fields + "/" + entryId + "/update", Map.of(), 400).toString()).contains("changed in this project");
        JsonNode updated = call("POST", fields + "/" + entryId + "/update", Map.of("force", true), 200);
        assertThat(updated.at("/field/maxLength").asInt()).isEqualTo(42);
        assertThat(updated.at("/canonical/version").asInt()).isEqualTo(2);
        assertThat(updated.at("/canonical/modified").asBoolean()).isFalse();

        // Unlinking keeps the entry as the project's own.
        call("DELETE", fields + "/" + entryId, null, 204);
        entry = only(call("GET", "/api/projects/" + project + "/field-definitions", null, 200));
        assertThat(entry.at("/field/name").asString()).isEqualTo("ibanF" + tag);
        assertThat(entry.get("canonical").isNull()).isTrue();
    }

    static JsonNode only(JsonNode list) {
        assertThat(list.size()).as(list.toString()).isEqualTo(1);
        return list.get(0);
    }

    @Test
    void accessRules() {
        assertThat(AccessRules.need("GET", "/api/canonical/objects").toString()).contains(Feature.PROJECT_VIEW.name());
        assertThat(AccessRules.need("GET", "/api/canonical/discovered/objects/x/mappings").toString()).contains(Feature.INTEL_VIEW.name());
        assertThat(AccessRules.need("POST", "/api/canonical/objects").toString()).contains(Feature.CANONICAL_EDIT.name());
        assertThat(AccessRules.need("POST", "/api/canonical/versions/x/submit").toString()).contains(Feature.CANONICAL_EDIT.name());
        assertThat(AccessRules.need("POST", "/api/canonical/versions/x/approve").toString()).contains(Feature.CANONICAL_APPROVE.name());
        assertThat(AccessRules.need("POST", "/api/canonical/mappings/objects/x/reject").toString()).contains(Feature.CANONICAL_APPROVE.name());
        assertThat(AccessRules.need("POST", "/api/projects/" + UUID.randomUUID() + "/canonical-objects").toString()).contains(Feature.OBJECT_EDIT.name());
        assertThat(AccessRules.need("POST", "/api/projects/" + UUID.randomUUID() + "/canonical-fields").toString()).contains(Feature.FIELD_INVENTORY_EDIT.name());
        assertThat(AccessRules.need("DELETE", "/api/projects/" + UUID.randomUUID() + "/canonical-fields/x").toString()).contains(Feature.FIELD_INVENTORY_EDIT.name());
        assertThat(Feature.MAKER).contains(Feature.CANONICAL_EDIT).doesNotContain(Feature.CANONICAL_APPROVE);
        assertThat(Feature.CHECKER).contains(Feature.CANONICAL_APPROVE).doesNotContain(Feature.CANONICAL_EDIT);
    }

    // ------------------------------------------------------------------ helpers

    String scanned(String name, Path location) throws Exception {
        String id = call("POST", "/api/intel/repositories", Map.of("name", name, "type", "LOCAL", "location", location.toString()), 201).get("id").asString();
        repos.add(id);
        String scan = call("POST", "/api/intel/repositories/" + id + "/scans", Map.of("type", "FULL"), 202).get("id").asString();
        long until = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < until) {
            String s = call("GET", "/api/intel/scans/" + scan, null, 200).get("status").asString();
            if (!s.equals("QUEUED") && !s.equals("RUNNING")) return id;
            Thread.sleep(50);
        }
        throw new AssertionError("scan did not finish");
    }

    /** Runs the analysis (scans don't start it) and waits for it. */
    void awaitAnalysis() throws Exception {
        call("POST", "/api/intel/analysis/runs", null, 202);
        long until = System.currentTimeMillis() + 60_000;
        Thread.sleep(100);
        while (System.currentTimeMillis() < until) {
            boolean busy = false;
            for (JsonNode r : call("GET", "/api/intel/analysis/runs", null, 200)) {
                String s = r.get("status").asString();
                if (s.equals("QUEUED") || s.equals("RUNNING")) busy = true;
            }
            if (!busy) return;
            Thread.sleep(50);
        }
        throw new AssertionError("analysis did not finish");
    }
}
