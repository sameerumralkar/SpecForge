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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** The semantic analysis over the test repositories, reviewing its proposals, and what decisions do on later runs. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=false",
        "specforge.intel.workspace=target/intel-analysis-workspace",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-analysis-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class SemanticAnalysisApiTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path EXAMPLES = Path.of("../examples/repositories").toAbsolutePath().normalize();

    @Autowired
    MockMvc mvc;
    final List<String> created = new ArrayList<>();

    @AfterEach
    void cleanUp() throws Exception {
        for (String id : created) mvc.perform(delete("/api/intel/repositories/" + id));
        created.clear();
    }

    JsonNode call(String method, String url, Object body, int expected) throws Exception {
        var req = switch (method) {
            case "POST" -> post(url);
            case "DELETE" -> delete(url);
            default -> get(url);
        };
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String text = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(method + " " + url + " -> " + text).isEqualTo(expected);
        return text.isEmpty() ? null : JSON.readTree(text);
    }

    String scanned(String name, Path location) throws Exception {
        String id = call("POST", "/api/intel/repositories", Map.of("name", name, "type", "LOCAL", "location", location.toString()), 201).get("id").asString();
        created.add(id);
        awaitScan(call("POST", "/api/intel/repositories/" + id + "/scans", Map.of("type", "FULL"), 202).get("id").asString());
        return id;
    }

    void awaitScan(String scanId) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < until) {
            String s = call("GET", "/api/intel/scans/" + scanId, null, 200).get("status").asString();
            if (!s.equals("QUEUED") && !s.equals("RUNNING")) return;
            Thread.sleep(50);
        }
        throw new AssertionError("scan did not finish");
    }

    /** Waits until no analysis is queued or running. */
    void awaitAnalysis() throws Exception {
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

    JsonNode analyse() throws Exception {
        call("POST", "/api/intel/analysis/runs", null, 202);
        awaitAnalysis();
        return call("GET", "/api/intel/analysis/runs", null, 200).get(0);
    }

    JsonNode candidate(String a, String b, String status) throws Exception {
        for (JsonNode c : call("GET", "/api/intel/analysis/field-candidates?size=500&status=" + status, null, 200).get("items")) {
            String s = c.at("/source/name").asString(), t = c.at("/target/name").asString();
            if ((s.equals(a) && t.equals(b)) || (s.equals(b) && t.equals(a))) return c;
        }
        return null;
    }

    @Test
    void findsEquivalentFieldsAndObjectsAcrossRepositories() throws Exception {
        scanned("java", EXAMPLES.resolve("customer-service-java"));
        scanned("openapi", EXAMPLES.resolve("customer-profile-api"));
        scanned("json-schema", EXAMPLES.resolve("crm-schemas"));
        JsonNode run = analyse();
        assertThat(run.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(run.get("fieldCandidates").asInt()).isPositive();

        JsonNode idPair = candidate("customerId", "custId", "OPEN");
        assertThat(idPair).isNotNull();
        assertThat(idPair.get("confidence").asString()).isIn("HIGH", "MEDIUM");
        assertThat(idPair.get("proposedCanonicalName").asString()).isEqualTo("customerId");
        JsonNode detail = call("GET", "/api/intel/analysis/field-candidates/" + idPair.get("id").asString(), null, 200);
        assertThat(detail.get("evidence").toString()).contains("\"factor\":\"name\"", "\"factor\":\"type\"", "\"factor\":\"constraints\"");
        assertThat(detail.at("/sourceField/name").asString()).isIn("customerId", "custId");
        assertThat(candidate("customerIdentifier", "custId", "OPEN")).isNotNull();
        assertThat(candidate("mobileNumber", "phoneNo", "OPEN")).isNotNull();

        // Objects: the Java customer and the OpenAPI profile overlap; the addresses are compared.
        JsonNode objects = call("GET", "/api/intel/analysis/object-candidates?size=500", null, 200);
        JsonNode customer = null;
        for (JsonNode c : objects.get("items")) {
            String s = c.at("/source/name").asString(), t = c.at("/target/name").asString();
            if ((s.equals("CustomerDetails") && t.equals("CustomerProfile")) || (t.equals("CustomerDetails") && s.equals("CustomerProfile"))) customer = c;
        }
        assertThat(customer).isNotNull();
        assertThat(customer.get("classification").asString()).isIn("SEMANTICALLY_EQUIVALENT", "PARTIAL_OVERLAP");
        JsonNode cd = call("GET", "/api/intel/analysis/object-candidates/" + customer.get("id").asString(), null, 200);
        assertThat(cd.get("matched").toString()).contains("custId", "customerId");
        assertThat(cd.get("onlySource").size() + cd.get("onlyTarget").size()).isPositive();
        assertThat(cd.at("/candidate/recommendation").asString()).isNotBlank();

        // Duplicate groups span repositories, with one proposed name.
        JsonNode groups = call("GET", "/api/intel/analysis/duplicates", null, 200);
        JsonNode ids = null;
        for (JsonNode g : groups) if (g.get("proposedCanonicalName").asString().equals("customerId")) ids = g;
        assertThat(ids).isNotNull();
        assertThat(ids.get("repositories").asInt()).isGreaterThanOrEqualTo(2);

        // The tree: a page of names without their fields, then one group opened, its fields by repository.
        JsonNode page = call("GET", "/api/intel/analysis/duplicate-groups?q=customerId&crossRepository=true&size=10", null, 200);
        JsonNode top = null;
        for (JsonNode g : page.get("items")) if (g.get("proposedCanonicalName").asString().equals("customerId")) top = g;
        assertThat(top).isNotNull();
        assertThat(top.has("members")).isFalse();
        assertThat(top.get("key").asString()).isEqualTo(ids.get("key").asString());
        assertThat(top.get("fields").asInt()).isEqualTo(ids.get("members").size());
        JsonNode opened = call("GET", "/api/intel/analysis/duplicate-groups/" + top.get("key").asString(), null, 200);
        assertThat(opened.get("repositories").size()).isEqualTo(ids.get("repositories").asInt());
        int fields = 0;
        for (JsonNode r : opened.get("repositories")) fields += r.get("members").size();
        assertThat(fields).isEqualTo(ids.get("members").size());
        call("GET", "/api/intel/analysis/duplicate-groups/not-a-group", null, 404);
        assertThat(call("GET", "/api/intel/analysis/duplicate-groups?q=nothing-like-this", null, 200).get("total").asInt()).isZero();

        // The workbench proposes a canonical object for the Java customer.
        String detailsId = customer.at("/source/name").asString().equals("CustomerDetails") ? customer.at("/source/objectId").asString()
                : customer.at("/target/objectId").asString();
        JsonNode wb = call("GET", "/api/intel/analysis/workbench/" + detailsId, null, 200);
        assertThat(wb.at("/proposal/name").asString()).isEqualTo("CustomerDetails");
        assertThat(wb.at("/proposal/fields").toString()).contains("customerId");
        assertThat(wb.get("comparisons").toString()).contains("CustomerProfile");
    }

    @Test
    void scansDontRunTheAnalysisButSayItIsOutOfDate() throws Exception {
        analyse();
        assertThat(call("GET", "/api/intel/analysis/status", null, 200).get("outOfDate").asBoolean()).isFalse();
        int runs = call("GET", "/api/intel/analysis/runs", null, 200).size();
        scanned("status-java", EXAMPLES.resolve("customer-service-java"));
        // The scan changed the inventory, but started no analysis: the stored one is kept, and marked out of date.
        Thread.sleep(300);
        assertThat(call("GET", "/api/intel/analysis/runs", null, 200).size()).isEqualTo(runs);
        JsonNode status = call("GET", "/api/intel/analysis/status", null, 200);
        assertThat(status.get("outOfDate").asBoolean()).isTrue();
        assertThat(status.get("scansSince").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(status.get("repositories").toString()).contains("status-java");
        assertThat(status.get("runsAfterScans").asBoolean()).isFalse();
        // Stored results are still served, without running anything.
        call("GET", "/api/intel/analysis/duplicates", null, 200);
        assertThat(call("GET", "/api/intel/analysis/runs", null, 200).size()).isEqualTo(runs);
        // Running it brings it up to date.
        analyse();
        assertThat(call("GET", "/api/intel/analysis/status", null, 200).get("outOfDate").asBoolean()).isFalse();
    }

    @Test
    void rejectedMappingsStayAwayUntilTheSourceChanges() throws Exception {
        Path copy = Files.createTempDirectory("analysis-change");
        RepositoryScanApiTest.copyTree(EXAMPLES.resolve("customer-profile-api"), copy);
        scanned("java", EXAMPLES.resolve("customer-service-java"));
        String api = scanned("openapi", copy);
        analyse();
        JsonNode pair = candidate("customerId", "custId", "OPEN");
        String id = pair.get("id").asString();
        call("POST", "/api/intel/analysis/field-candidates/" + id + "/decision", Map.of("decision", "REJECT", "comment", "CIF vs profile key"), 200);

        // Running again changes nothing: it stays rejected, and out of the open list.
        analyse();
        assertThat(call("GET", "/api/intel/analysis/field-candidates/" + id, null, 200).at("/candidate/status").asString()).isEqualTo("REJECTED");
        assertThat(call("GET", "/api/intel/analysis/field-candidates?size=500", null, 200).get("items").toString()).doesNotContain(id);

        // New evidence (custId's description changes) brings it back, with a note.
        Path spec = copy.resolve("customer-profile.openapi.yaml");
        Files.writeString(spec, Files.readString(spec).replace("description: Customer number (CIF)", "description: The bank-wide customer number (CIF)"));
        awaitScan(call("POST", "/api/intel/repositories/" + api + "/scans", Map.of("type", "INCREMENTAL"), 202).get("id").asString());
        analyse();
        JsonNode d = call("GET", "/api/intel/analysis/field-candidates/" + id, null, 200);
        assertThat(d.at("/candidate/status").asString()).isEqualTo("OPEN");
        assertThat(d.at("/candidate/statusNote").asString()).contains("source changed since it was rejected");
        assertThat(d.get("decisions").get(0).get("decision").asString()).isEqualTo("REJECT");
        assertThat(d.get("decisions").get(0).get("evidenceChangedSince").asBoolean()).isTrue();

        // Accepting it, and merging fields by hand.
        call("POST", "/api/intel/analysis/field-candidates/" + id + "/decision", Map.of("decision", "ACCEPT"), 200);
        assertThat(call("GET", "/api/intel/analysis/field-candidates?status=ACCEPTED&size=500", null, 200).get("items").toString()).contains(id);
        List<String> merge = new ArrayList<>();
        for (JsonNode f : call("GET", "/api/intel/fields?q=emailAddr&size=50", null, 200).get("items")) merge.add(f.get("id").asString());
        for (JsonNode f : call("GET", "/api/intel/fields?q=emailAddress&size=50", null, 200).get("items")) merge.add(f.get("id").asString());
        JsonNode merged = call("POST", "/api/intel/analysis/field-merges", Map.of("fieldIds", merge.subList(0, 2), "comment", "same e-mail"), 200);
        assertThat(merged.get(0).get("status").asString()).isEqualTo("ACCEPTED");
        call("POST", "/api/intel/analysis/field-merges", Map.of("fieldIds", List.of(merge.getFirst())), 400);
        call("POST", "/api/intel/analysis/field-candidates/" + id + "/decision", Map.of("decision", "MAYBE"), 400);
    }

    @Test
    void accessRules() {
        assertThat(AccessRules.need("GET", "/api/intel/analysis/field-candidates").toString()).contains(Feature.INTEL_VIEW.name());
        assertThat(AccessRules.need("POST", "/api/intel/analysis/runs").toString()).contains(Feature.STANDARDS_REVIEW.name());
        assertThat(AccessRules.need("POST", "/api/intel/analysis/field-candidates/x/decision").toString()).contains(Feature.STANDARDS_REVIEW.name());
        assertThat(Feature.MAKER).contains(Feature.STANDARDS_REVIEW);
        assertThat(Feature.CHECKER).doesNotContain(Feature.STANDARDS_REVIEW);
    }
}
