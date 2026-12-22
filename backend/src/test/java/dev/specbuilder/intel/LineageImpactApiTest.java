package dev.specbuilder.intel;

import dev.specbuilder.intel.lineage.Contract;
import dev.specbuilder.intel.lineage.Contract.Level;
import dev.specbuilder.intel.lineage.Contract.Prop;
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
import org.springframework.util.FileSystemUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Lineage, impact analysis and the dashboard, end to end: a repository is scanned, standardized, used in a project's
 * endpoints, then changed (in the registry, in the repository) and every step is traced and judged.
 */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=false",
        "specforge.intel.workspace=target/intel-lineage-workspace",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-lineage-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class LineageImpactApiTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path SAMPLE = Path.of("../examples/repositories/customer-service-java").toAbsolutePath().normalize();

    @Autowired
    MockMvc mvc;
    final List<String> repos = new ArrayList<>();
    final String tag = UUID.randomUUID().toString().substring(0, 6).replaceAll("[0-9-]", "x");
    Path copy;

    @AfterEach
    void cleanUp() throws Exception {
        for (String id : repos) mvc.perform(delete("/api/intel/repositories/" + id));
        if (copy != null) FileSystemUtils.deleteRecursively(copy);
    }

    @Test
    void tracesAndJudgesChangesFromRepositoryToEndpoint() throws Exception {
        // A copy of the sample repository, so it can be changed and scanned again.
        copy = Path.of("target/lineage-repo-" + tag).toAbsolutePath();
        FileSystemUtils.copyRecursively(SAMPLE, copy);
        String repo = scanned("lineage-" + tag, copy);
        awaitAnalysis();
        String details = call("GET", "/api/intel/objects?q=CustomerDetails&repositoryId=" + repo, null, 200).at("/items/0/id").asString();
        String nameField = null;
        for (JsonNode f : call("GET", "/api/intel/objects/" + details, null, 200).get("fields")) {
            if (f.get("name").asString().equals("customerName")) nameField = f.get("id").asString();
        }

        // Standardized: a canonical object drafted from it, approved with its fields (which approves the mappings).
        // In a domain of its own, so the canonical fields made here don't meet those of other tests sharing the database.
        String domain = call("POST", "/api/canonical/domains", Map.of("name", "lineage-" + tag), 201).get("id").asString();
        JsonNode made = call("POST", "/api/canonical/objects/from-workbench", Map.of("discoveredObjectId", details, "name", "Client" + tag,
                "domainId", domain), 200);
        String object = made.at("/detail/summary/id").asString();
        String objectVersion = made.at("/detail/open/id").asString();
        call("POST", "/api/canonical/versions/" + objectVersion + "/submit", null, 200);
        String canonicalName = null;
        for (JsonNode m : call("GET", "/api/canonical/objects/" + object, null, 200).at("/open/members")) {
            String fid = m.get("canonicalFieldId").asString();
            call("POST", "/api/canonical/versions/" + call("GET", "/api/canonical/fields/" + fid, null, 200).at("/open/id").asString() + "/approve", null, 200);
            if (m.get("propertyName").asString().equals("customerName")) canonicalName = fid;
        }
        call("POST", "/api/canonical/versions/" + objectVersion + "/approve", Map.of("comment", "agreed"), 200);

        // Used by a project: sent in one endpoint, returned by another.
        String project = call("POST", "/api/projects", Map.of("name", "Lineage " + tag, "version", "1.0.0", "basePackage", "com.example.lin" + tag), 201)
                .get("id").asString();
        call("POST", "/api/projects/" + project + "/canonical-objects", Map.of("canonicalObjectId", object), 200);
        String payload = null;
        for (JsonNode p : call("GET", "/api/projects/" + project + "/payloads", null, 200)) {
            if (p.get("name").asString().equals("Client" + tag)) payload = p.get("id").asString();
        }
        Map<String, Object> create = new HashMap<>(Map.of("kind", "REST", "name", "createClient", "httpMethod", "POST", "path", "/clients",
                "requestPayloadId", payload, "parameters", List.of(), "responses", List.of(Map.of("statusCode", "201", "description", "Created"))));
        String createId = call("POST", "/api/projects/" + project + "/endpoints", create, 201).get("id").asString();
        Map<String, Object> read = new HashMap<>(Map.of("kind", "REST", "name", "getClient", "httpMethod", "GET", "path", "/clients/{id}",
                "parameters", List.of(Map.of("name", "id", "location", "PATH", "type", "STRING", "required", true)),
                "responses", List.of(Map.of("statusCode", "200", "description", "OK", "payloadId", payload))));
        String readId = call("POST", "/api/projects/" + project + "/endpoints", read, 201).get("id").asString();

        // ---- lineage: the canonical object, upstream to the repository and downstream to both endpoints.
        JsonNode lin = call("GET", "/api/intel/lineage/CANONICAL_OBJECT/" + object, null, 200);
        Map<String, Set<String>> byType = byType(lin);
        assertThat(byType.get("REPOSITORY")).containsExactly("lineage-" + tag);
        assertThat(byType.get("SOURCE_FILE")).anyMatch(p -> p.endsWith("CustomerDetails.java"));
        assertThat(byType.get("DISCOVERED_OBJECT")).contains("CustomerDetails");
        assertThat(byType.get("DISCOVERED_FIELD")).contains("CustomerDetails.customerName");
        assertThat(byType.get("CANONICAL_FIELD")).contains("customerName");
        assertThat(byType.get("SPEC_OBJECT")).containsExactly("Client" + tag);
        assertThat(byType.get("ENDPOINT")).containsExactlyInAnyOrder("createClient", "getClient");
        assertThat(lin.toString()).contains("approved by", "agreed", "request body (request)", "response 200 (response)");
        for (JsonNode e : lin.get("edges")) assertThat(e.get("basis").asString()).isNotEqualTo("PROPOSED");

        // A discovered field: up to its file, down to the endpoints, never sideways to other repositories' fields.
        JsonNode fieldLin = call("GET", "/api/intel/lineage/DISCOVERED_FIELD/" + nameField, null, 200);
        Map<String, Set<String>> f = byType(fieldLin);
        assertThat(f.get("DISCOVERED_FIELD")).containsExactly("CustomerDetails.customerName");
        assertThat(f.get("CANONICAL_FIELD")).containsExactly("customerName");
        assertThat(f.get("ENDPOINT")).containsExactlyInAnyOrder("createClient", "getClient");
        assertThat(f.get("REPOSITORY")).containsExactly("lineage-" + tag);

        // Reverse: from an endpoint back to the source.
        Map<String, Set<String>> back = byType(call("GET", "/api/intel/lineage/ENDPOINT/" + readId, null, 200));
        assertThat(back.get("REPOSITORY")).containsExactly("lineage-" + tag);
        assertThat(back.get("CANONICAL_OBJECT")).containsExactly("Client" + tag);
        call("GET", "/api/intel/lineage/REPOSITORY/" + repo, null, 400);
        call("GET", "/api/intel/lineage/CANONICAL_OBJECT/" + UUID.randomUUID(), null, 404);

        // ---- impact of a canonical version: a shorter name breaks senders, not readers.
        call("POST", "/api/canonical/fields/" + canonicalName + "/versions", null, 200);
        JsonNode open = call("GET", "/api/canonical/fields/" + canonicalName, null, 200).get("open");
        ObjectNode def = (ObjectNode) open.get("definition");
        def.put("maxLength", 100);
        call("PUT", "/api/canonical/fields/" + canonicalName + "/draft", Map.of("name", "customerName", "domainId", domain, "definition", def), 200);
        JsonNode impact = call("GET", "/api/intel/impact/canonical-versions/" + open.get("id").asString(), null, 200);
        assertThat(impact.get("overall").asString()).isEqualTo("BREAKING");
        assertThat(impact.get("asRequest").asString()).isEqualTo("BREAKING");
        assertThat(impact.get("asResponse").asString()).isEqualTo("COMPATIBLE");
        assertThat(level(impact, createId)).isEqualTo("BREAKING");
        assertThat(level(impact, readId)).isEqualTo("COMPATIBLE");
        assertThat(impact.get("repositories").toString()).contains("lineage-" + tag);
        assertThat(impact.get("fields").toString()).contains("CustomerDetails.customerName", "maxLength 140 here, 100 canonical");
        assertThat(impact.get("objects").toString()).contains("Client" + tag);
        assertThat(impact.get("specifications").get(0).get("endpoints").asInt()).isEqualTo(2);
        assertThat(impact.get("notes").toString()).contains("isn't approved");
        call("DELETE", "/api/canonical/fields/" + canonicalName + "/draft", null, 204);

        // ---- impact of a repository change: the source narrows the name; endpoints carrying it are judged by direction.
        Path java = copy.resolve("src/main/java/com/acme/customer/dto/CustomerDetails.java");
        Files.writeString(java, Files.readString(java).replace("@Size(min = 1, max = 140)", "@Size(min = 1, max = 60)"));
        String scan = rescan(repo);
        JsonNode changes = call("GET", "/api/intel/impact/scans/" + scan, null, 200);
        JsonNode change = null;
        for (JsonNode c : changes) if (c.get("subjectId").asString().equals(nameField)) change = c;
        assertThat(change).isNotNull();
        assertThat(change.get("level").asString()).isEqualTo("BREAKING");
        assertThat(change.get("canonicalMappings").asInt()).isEqualTo(1);
        JsonNode source = call("GET", "/api/intel/impact/discovered-changes/" + change.get("id").asString(), null, 200);
        assertThat(level(source, createId)).isEqualTo("BREAKING");
        assertThat(level(source, readId)).isEqualTo("COMPATIBLE");
        assertThat(source.get("fields").toString()).contains("now differs from the canonical definition", "maxLength 60 here, 140 canonical");

        // ---- the dashboard counts what is stored.
        JsonNode dash = call("GET", "/api/intel/dashboard", null, 200);
        assertThat(dash.at("/repositories/repositories").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(dash.at("/repositories/succeeded").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(dash.at("/repositories/objects").asLong()).isGreaterThan(0);
        assertThat(dash.at("/standardization/approvedObjects").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(dash.at("/standardization/mappedFieldsApproved").asLong()).isGreaterThan(0);
        assertThat(dash.at("/reuse/reusedObjects").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(dash.at("/reuse/specifications").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(dash.at("/reuse/mostReused").toString()).contains("Client" + tag);
        boolean covered = false;
        for (JsonNode r : dash.at("/standardization/coverage")) {
            if (r.get("id").asString().equals(repo)) covered = r.get("fieldsApproved").asLong() > 0;
        }
        assertThat(covered).isTrue();
    }

    @Test
    void contractChangesAreJudgedByDirection() {
        Prop name = new Prop("name", "STRING", null, null, false, false, null, 1, 140, null, null, null, List.of(), null);
        Prop shorter = new Prop("name", "STRING", null, null, false, false, null, 1, 60, null, null, null, List.of(), null);
        Prop required = new Prop("name", "STRING", null, null, false, true, null, 1, 140, null, null, null, List.of(), null);
        Prop status = new Prop("status", "STRING", null, null, false, true, null, null, null, null, null, null, List.of("ACTIVE", "CLOSED"), null);
        Prop moreStatus = new Prop("status", "STRING", null, null, false, true, null, null, null, null, null, null, List.of("ACTIVE", "CLOSED", "DORMANT"), null);
        Prop wider = new Prop("count", "LONG", null, null, false, false, null, null, null, null, null, null, List.of(), null);
        Prop narrow = new Prop("count", "INTEGER", null, null, false, false, null, null, null, null, null, null, List.of(), null);
        Prop pattern = new Prop("name", "STRING", null, null, false, false, null, 1, 140, null, null, "[A-Z]+", List.of(), null);
        Prop otherPattern = new Prop("name", "STRING", null, null, false, false, null, 1, 140, null, null, "[a-z]+", List.of(), null);

        assertThat(judge(name, shorter)).containsExactly(Level.BREAKING, Level.COMPATIBLE);
        assertThat(judge(shorter, name)).containsExactly(Level.COMPATIBLE, Level.POTENTIALLY_BREAKING);
        assertThat(judge(name, required)).containsExactly(Level.BREAKING, Level.COMPATIBLE);
        assertThat(judge(required, name)).containsExactly(Level.COMPATIBLE, Level.BREAKING);
        assertThat(judge(status, moreStatus)).containsExactly(Level.COMPATIBLE, Level.POTENTIALLY_BREAKING);
        assertThat(judge(narrow, wider)).containsExactly(Level.COMPATIBLE, Level.POTENTIALLY_BREAKING);
        assertThat(judge(pattern, otherPattern)).containsExactly(Level.UNKNOWN, Level.UNKNOWN);
        assertThat(judge(name, name)).containsExactly(Level.COMPATIBLE, Level.COMPATIBLE);

        // Added and removed properties.
        List<Contract.Change> added = Contract.compare(Map.of(), Map.of("name", name));
        assertThat(added.get(0).request()).isEqualTo(Level.ADDITIVE);
        List<Contract.Change> addedRequired = Contract.compare(Map.of(), Map.of("name", required));
        assertThat(addedRequired.get(0).request()).isEqualTo(Level.BREAKING);
        assertThat(addedRequired.get(0).response()).isEqualTo(Level.ADDITIVE);
        List<Contract.Change> removed = Contract.compare(Map.of("name", name), Map.of());
        assertThat(removed.get(0).response()).isEqualTo(Level.BREAKING);
        assertThat(removed.get(0).request()).isEqualTo(Level.POTENTIALLY_BREAKING);
    }

    @Test
    void readingNeedsIntelView() {
        assertThat(AccessRules.need("GET", "/api/intel/lineage/CANONICAL_OBJECT/x").toString()).contains(Feature.INTEL_VIEW.name());
        assertThat(AccessRules.need("GET", "/api/intel/impact/canonical-versions/x").toString()).contains(Feature.INTEL_VIEW.name());
        assertThat(AccessRules.need("GET", "/api/intel/dashboard").toString()).contains(Feature.INTEL_VIEW.name());
    }

    // ------------------------------------------------------------------ helpers

    static List<Level> judge(Prop b, Prop a) {
        List<Contract.Change> c = Contract.compare(b, a);
        return List.of(Contract.worst(c, Contract.Direction.REQUEST), Contract.worst(c, Contract.Direction.RESPONSE));
    }

    static Map<String, Set<String>> byType(JsonNode lineage) {
        Map<String, Set<String>> out = new HashMap<>();
        for (JsonNode n : lineage.get("nodes")) out.computeIfAbsent(n.get("type").asString(), k -> new LinkedHashSet<>()).add(n.get("name").asString());
        return out;
    }

    static String level(JsonNode report, String endpointId) {
        String worst = null;
        for (JsonNode e : report.get("endpoints")) if (e.get("endpointId").asString().equals(endpointId)) worst = e.get("level").asString();
        return worst;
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

    String scanned(String name, Path location) throws Exception {
        String id = call("POST", "/api/intel/repositories", Map.of("name", name, "type", "LOCAL", "location", location.toString()), 201).get("id").asString();
        repos.add(id);
        rescan(id);
        return id;
    }

    String rescan(String repositoryId) throws Exception {
        String scan = call("POST", "/api/intel/repositories/" + repositoryId + "/scans", Map.of("type", "FULL"), 202).get("id").asString();
        long until = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < until) {
            String s = call("GET", "/api/intel/scans/" + scan, null, 200).get("status").asString();
            if (!s.equals("QUEUED") && !s.equals("RUNNING")) return scan;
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
