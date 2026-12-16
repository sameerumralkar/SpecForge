package dev.specbuilder.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The canonical registry with sign-in and four-eyes approval: makers draft and submit, checkers approve, nobody approves
 * what they submitted; and a canonical object reaches a live project only through an approved change.
 */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=true",
        "specforge.auth.four-eyes=true",
        "specforge.auth.initial-admin-password=Admin-pass-123",
        "specforge.data-dir=target/canonical-approval-test-data",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-canonical-approval-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class CanonicalApprovalApiTest {

    @Autowired
    MockMvc mvc;

    SignedInClient admin, maker, checker, viewer;
    final String tag = UUID.randomUUID().toString().substring(0, 6).replaceAll("[0-9-]", "x");

    @BeforeEach
    void people() {
        admin = new SignedInClient(mvc);
        admin.signIn("admin", "Admin-pass-123").expect(200);
        maker = user("SA Maker");
        checker = user("SA Checker");
        viewer = user("Viewer");
    }

    SignedInClient user(String role) {
        String roleId = null;
        for (JsonNode r : admin.get("/api/admin/roles").json()) if (r.get("name").asString().equals(role)) roleId = r.get("id").asString();
        String name = "c" + UUID.randomUUID().toString().substring(0, 8);
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", List.of(roleId))).expect(201);
        SignedInClient c = new SignedInClient(mvc);
        c.signIn(name, "Secret-pass-1").expect(200);
        return c;
    }

    @Test
    void onlySomeoneElseApproves() {
        Map<String, Object> def = Map.of("type", "STRING", "maxLength", 12);
        viewer.post("/api/canonical/fields", Map.of("name", "nope" + tag, "definition", def)).expect(403);
        checker.post("/api/canonical/fields", Map.of("name", "nope" + tag, "definition", def)).expect(403);
        String field = maker.post("/api/canonical/fields", Map.of("name", "accountNumber" + tag, "definition", def)).expect(201).json()
                .at("/summary/id").asString();
        String v = maker.get("/api/canonical/fields/" + field).json().at("/open/id").asString();
        maker.post("/api/canonical/versions/" + v + "/submit", Map.of()).expect(200);
        maker.post("/api/canonical/versions/" + v + "/approve", Map.of()).expect(403);
        assertThat(viewer.get("/api/canonical/queue").expect(200).json().get("versions").toString()).contains(v);

        // An admin may approve, but not what they submitted themselves.
        String own = admin.post("/api/canonical/fields", Map.of("name", "sortCode" + tag, "definition", def)).expect(201).json().at("/summary/id").asString();
        String ov = admin.get("/api/canonical/fields/" + own).json().at("/open/id").asString();
        admin.post("/api/canonical/versions/" + ov + "/submit", Map.of()).expect(200);
        assertThat(admin.get("/api/canonical/versions/" + ov).json().get("approveBlockedBy").asString()).contains("someone else");
        assertThat(admin.post("/api/canonical/versions/" + ov + "/approve", Map.of()).expect(400).json().toString()).contains("someone else must approve");

        checker.post("/api/canonical/versions/" + v + "/approve", Map.of("comment", "agreed")).expect(200);
        JsonNode audit = admin.get("/api/admin/audit?size=100").expect(200).json();
        assertThat(audit.toString()).contains("CANONICAL_VERSION_APPROVED", "accountNumber" + tag);
    }

    @Test
    void aLiveProjectTakesACanonicalObjectThroughAnApprovedChange() {
        Map<String, Object> def = Map.of("type", "STRING", "maxLength", 3);
        String field = maker.post("/api/canonical/fields", Map.of("name", "currency" + tag, "definition", def)).expect(201).json().at("/summary/id").asString();
        JsonNode obj = maker.post("/api/canonical/objects", Map.of("name", "Money" + tag,
                "members", List.of(Map.of("canonicalFieldId", field, "required", true)))).expect(201).json();
        String objectId = obj.at("/summary/id").asString();
        maker.post("/api/canonical/versions/" + obj.at("/open/id").asString() + "/submit", Map.of()).expect(200);
        checker.post("/api/canonical/versions/" + maker.get("/api/canonical/fields/" + field).json().at("/open/id").asString() + "/approve", Map.of()).expect(200);
        checker.post("/api/canonical/versions/" + obj.at("/open/id").asString() + "/approve", Map.of()).expect(200);

        // A live project: the maker can't change it directly ...
        JsonNode made = maker.post("/api/projects", Map.of("name", "Canon " + tag, "basePackage", "com.example.canon", "version", "1.0.0",
                "defaultImplementationStyle", "IMPLEMENTATION_CLASS", "allowCircularReferences", false)).expect(201).json();
        String live = made.get("id").asString();
        String create = made.at("/openChange/id").asString();
        maker.post("/api/changes/" + create + "/submit", Map.of()).expect(200);
        checker.post("/api/changes/" + create + "/approve", Map.of()).expect(200);
        maker.post("/api/projects/" + live + "/canonical-objects", Map.of("canonicalObjectId", objectId)).expect(409);

        // ... but through a change, approved by the checker; the link survives the working copy becoming live.
        JsonNode change = maker.post("/api/changes", Map.of("projectId", live, "title", "Use Money")).expect(201).json();
        String draft = change.get("draftId").asString();
        maker.post("/api/projects/" + draft + "/canonical-objects", Map.of("canonicalObjectId", objectId)).expect(200);
        maker.post("/api/changes/" + change.get("id").asString() + "/submit", Map.of()).expect(200);
        checker.post("/api/changes/" + change.get("id").asString() + "/approve", Map.of()).expect(200);
        JsonNode refs = viewer.get("/api/projects/" + live + "/canonical-objects").expect(200).json();
        assertThat(refs.size()).isEqualTo(1);
        assertThat(refs.get(0).get("payloadName").asString()).isEqualTo("Money" + tag);
        assertThat(refs.get(0).get("version").asInt()).isEqualTo(1);
        assertThat(refs.get(0).get("modified").asBoolean()).isFalse();
        assertThat(viewer.get("/api/canonical/objects/" + objectId).json().get("projects").toString()).contains("Canon " + tag);

        // An endpoint takes Money as its request body ...
        JsonNode add = maker.post("/api/changes", Map.of("projectId", live, "title", "Pay")).expect(201).json();
        String addDraft = add.get("draftId").asString();
        String money = null;
        for (JsonNode p : maker.get("/api/projects/" + addDraft + "/payloads").json()) if (p.get("name").asString().equals("Money" + tag)) money = p.get("id").asString();
        maker.post("/api/projects/" + addDraft + "/endpoints", Map.of("kind", "REST", "name", "pay", "httpMethod", "POST", "path", "/payments",
                "requestPayloadId", money, "parameters", List.of(), "responses", List.of(Map.of("statusCode", "202", "description", "Accepted")))).expect(201);
        maker.post("/api/changes/" + add.get("id").asString() + "/submit", Map.of()).expect(200);
        checker.post("/api/changes/" + add.get("id").asString() + "/approve", Map.of()).expect(200);

        // ... so a change that shortens the currency breaks it: the impact says so before anyone approves.
        JsonNode shorten = maker.post("/api/changes", Map.of("projectId", live, "title", "Short currency")).expect(201).json();
        String shortDraft = shorten.get("draftId").asString();
        JsonNode payload = null;
        for (JsonNode p : maker.get("/api/projects/" + shortDraft + "/payloads").json()) if (p.get("name").asString().equals("Money" + tag)) payload = p;
        ((tools.jackson.databind.node.ObjectNode) payload.get("fields").get(0)).put("maxLength", 2);
        maker.put("/api/projects/" + shortDraft + "/payloads/" + payload.get("id").asString(), payload).expect(200);
        String path = "/api/intel/impact/spec-changes/" + shorten.get("id").asString();
        viewer.get(path).expect(403);
        JsonNode impact = checker.get(path).expect(200).json();
        assertThat(impact.get("overall").asString()).isEqualTo("BREAKING");
        assertThat(impact.at("/endpoints/0/name").asString()).isEqualTo("pay");
        assertThat(impact.at("/endpoints/0/direction").asString()).isEqualTo("REQUEST");
        assertThat(impact.get("objects").toString()).contains("departs from the canonical definition");
    }
}
