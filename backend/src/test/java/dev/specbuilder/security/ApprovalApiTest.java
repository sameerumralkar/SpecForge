package dev.specbuilder.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Four-eyes approval: makers change working copies, checkers approve or reject, live projects change only when approved. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=true",
        "specforge.auth.four-eyes=true",
        "specforge.auth.initial-admin-password=Admin-pass-123",
        "specforge.data-dir=target/approval-test-data",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-approval-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class ApprovalApiTest {

    @Autowired
    MockMvc mvc;

    SignedInClient admin, maker, otherMaker, checker, viewer;

    @BeforeEach
    void people() {
        admin = new SignedInClient(mvc);
        admin.signIn("admin", "Admin-pass-123").expect(200);
        maker = user("SA Maker");
        otherMaker = user("SA Maker");
        checker = user("SA Checker");
        viewer = user("Viewer");
    }

    SignedInClient user(String role) {
        String roleId = null;
        for (JsonNode r : admin.get("/api/admin/roles").json()) if (r.get("name").asString().equals(role)) roleId = r.get("id").asString();
        String name = "p" + UUID.randomUUID().toString().substring(0, 8);
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", List.of(roleId))).expect(201);
        SignedInClient c = new SignedInClient(mvc);
        c.signIn(name, "Secret-pass-1").expect(200);
        return c;
    }

    static Map<String, Object> project(String name) {
        return Map.of("name", name, "basePackage", "com.example.approval", "version", "1.0.0",
                "defaultImplementationStyle", "IMPLEMENTATION_CLASS", "allowCircularReferences", false);
    }

    static Map<String, Object> payload(String name) {
        return Map.of("name", name, "fields", List.of(Map.of("name", "id", "type", "STRING", "required", true)));
    }

    /** A new project, made by the maker and approved by the checker. */
    String liveProject() {
        String name = "Live " + UUID.randomUUID().toString().substring(0, 8);
        JsonNode made = maker.post("/api/projects", project(name)).expect(201).json();
        String change = made.at("/openChange/id").asString();
        maker.post("/api/changes/" + change + "/submit", Map.of()).expect(200);
        checker.post("/api/changes/" + change + "/approve", Map.of()).expect(200);
        return made.get("id").asString();
    }

    List<String> liveNames() {
        List<String> out = new ArrayList<>();
        viewer.get("/api/projects").expect(200).json().forEach(p -> out.add(p.get("name").asString()));
        return out;
    }

    @Test
    void aNewProjectWaitsForApprovalBeforeItIsListed() {
        String name = "New " + UUID.randomUUID().toString().substring(0, 8);
        JsonNode made = maker.post("/api/projects", project(name)).expect(201).json();
        assertThat(made.get("draft").asBoolean()).isTrue();
        assertThat(made.at("/openChange/kind").asString()).isEqualTo("CREATE");
        String id = made.get("id").asString(), change = made.at("/openChange/id").asString();
        assertThat(liveNames()).doesNotContain(name);
        maker.post("/api/projects/" + id + "/payloads", payload("Order")).expect(201);
        otherMaker.post("/api/projects/" + id + "/payloads", payload("Other")).expect(409);
        maker.post("/api/changes/" + change + "/submit", Map.of()).expect(200);
        maker.post("/api/projects/" + id + "/payloads", payload("Late")).expect(409);
        assertThat(checker.get("/api/changes").json().findValuesAsString("id")).contains(change);
        JsonNode detail = checker.get("/api/changes/" + change).expect(200).json();
        assertThat(detail.get("canApprove").asBoolean()).isTrue();
        assertThat(detail.at("/summary/added").asInt()).isGreaterThanOrEqualTo(2);
        maker.post("/api/changes/" + change + "/approve", Map.of()).expect(403); // makers can't approve at all
        checker.post("/api/changes/" + change + "/approve", Map.of("comment", "fine")).expect(200);
        assertThat(liveNames()).contains(name);
        assertThat(viewer.get("/api/projects/" + id).json().get("draft").asBoolean()).isFalse();
    }

    @Test
    void aLiveProjectChangesOnlyThroughAnApprovedChange() {
        String live = liveProject();
        JsonNode refused = maker.post("/api/projects/" + live + "/payloads", payload("Order")).expect(409).json();
        assertThat(refused.get("code").asString()).isEqualTo("LIVE_PROJECT");
        admin.post("/api/projects/" + live + "/payloads", payload("Order")).expect(409); // admins too, without direct editing
        viewer.post("/api/changes", Map.of("projectId", live)).expect(403);

        JsonNode change = maker.post("/api/changes", Map.of("projectId", live, "title", "Add orders")).expect(201).json();
        String changeId = change.get("id").asString(), draft = change.get("draftId").asString();
        assertThat(otherMaker.post("/api/changes", Map.of("projectId", live)).expect(409).json().get("code").asString()).isEqualTo("CHANGE_OPEN");
        maker.post("/api/changes/" + changeId + "/submit", Map.of()).expect(400); // nothing changed yet
        maker.post("/api/projects/" + draft + "/payloads", payload("Order")).expect(201);
        maker.post("/api/changes/" + changeId + "/submit", Map.of()).expect(200);

        // Rejected with a reason, reworked and resubmitted.
        checker.post("/api/changes/" + changeId + "/reject", Map.of()).expect(400);
        checker.post("/api/changes/" + changeId + "/reject", Map.of("comment", "Add a total too")).expect(200);
        assertThat(maker.get("/api/changes/" + changeId).json().get("decisionComment").asString()).isEqualTo("Add a total too");
        String order = maker.get("/api/projects/" + draft + "/payloads").json().get(0).get("id").asString();
        maker.put("/api/projects/" + draft + "/payloads/" + order, Map.of("name", "Order", "fields", List.of(
                Map.of("name", "id", "type", "STRING", "required", true), Map.of("name", "total", "type", "NUMBER")))).expect(200);
        maker.post("/api/changes/" + changeId + "/submit", Map.of()).expect(200);

        JsonNode detail = checker.get("/api/changes/" + changeId).expect(200).json();
        JsonNode item = detail.get("items").get(0);
        assertThat(item.get("section").asString()).isEqualTo("Payloads");
        assertThat(item.get("key").asString()).isEqualTo("Order");
        assertThat(item.get("change").asString()).isEqualTo("ADDED");
        assertThat(viewer.get("/api/projects/" + live + "/payloads").json().size()).isZero();

        checker.post("/api/changes/" + changeId + "/approve", Map.of()).expect(200);
        JsonNode payloads = viewer.get("/api/projects/" + live + "/payloads").expect(200).json();
        assertThat(payloads.size()).isEqualTo(1);
        assertThat(payloads.get(0).get("name").asString()).isEqualTo("Order");
        assertThat(payloads.get(0).get("fields").size()).isEqualTo(2);
        viewer.get("/api/projects/" + draft).expect(404);
        JsonNode done = viewer.get("/api/changes/" + changeId).json();
        assertThat(done.get("status").asString()).isEqualTo("APPROVED");
        assertThat(done.at("/summary/added").asInt()).isEqualTo(1);
        assertThat(viewer.get("/api/projects/" + live).json().get("openChange").isNull()).isTrue();
        List<String> actions = admin.get("/api/admin/audit?limit=100").json().findValuesAsString("action");
        assertThat(actions).contains("CHANGE_STARTED", "CHANGE_SUBMITTED", "CHANGE_REJECTED", "CHANGE_APPROVED");
    }

    @Test
    void anApprovedChangeGivesEachItemItTouchedOneNewVersion() {
        String live = liveProject();
        // Going live: version 1.
        JsonNode first = maker.post("/api/changes", Map.of("projectId", live)).expect(201).json();
        String draft = first.get("draftId").asString();
        String order = maker.post("/api/projects/" + draft + "/payloads", payload("Order")).expect(201).id();
        maker.post("/api/changes/" + first.get("id").asString() + "/submit", Map.of()).expect(200);
        checker.post("/api/changes/" + first.get("id").asString() + "/approve", Map.of()).expect(200);
        assertThat(version(live, "OBJECT", "Order")).isEqualTo(1);

        // Saved three times in the working copy, approved once: version 2.
        JsonNode second = maker.post("/api/changes", Map.of("projectId", live, "title", "Totals")).expect(201).json();
        String copy = second.get("draftId").asString();
        String copied = maker.get("/api/projects/" + copy + "/payloads").json().get(0).get("id").asString();
        for (String f : List.of("total", "tax", "currency")) {
            List<Map<String, Object>> fields = new ArrayList<>();
            fields.add(Map.of("name", "id", "type", "STRING", "required", true));
            fields.add(Map.of("name", f, "type", "STRING"));
            maker.put("/api/projects/" + copy + "/payloads/" + copied, Map.of("name", "Order", "fields", fields)).expect(200);
        }
        assertThat(version(live, "OBJECT", "Order")).isEqualTo(1);
        maker.post("/api/changes/" + second.get("id").asString() + "/submit", Map.of()).expect(200);
        JsonNode item = checker.get("/api/changes/" + second.get("id").asString()).json().get("items").get(0);
        assertThat(item.get("fromVersion").asInt()).isEqualTo(1);
        assertThat(item.get("toVersion").asInt()).isEqualTo(2);
        checker.post("/api/changes/" + second.get("id").asString() + "/approve", Map.of()).expect(200);
        assertThat(version(live, "OBJECT", "Order")).isEqualTo(2);
        JsonNode history = viewer.get("/api/projects/" + live + "/versions/object/history?key=Order").json();
        assertThat(history.get(0).get("changeId").asString()).isEqualTo(second.get("id").asString());
        assertThat(history.get(0).get("note").asString()).startsWith("Totals (approved by");
        // A working copy shows its live project's versions.
        String third = maker.post("/api/changes", Map.of("projectId", live)).expect(201).json().get("draftId").asString();
        assertThat(viewer.get("/api/projects/" + third + "/versions").json().get("workingCopy").asBoolean()).isTrue();
        assertThat(order).isNotNull();
    }

    int version(String project, String kind, String key) {
        for (JsonNode v : viewer.get("/api/projects/" + project + "/versions").expect(200).json().get("items")) {
            if (v.get("kind").asString().equals(kind) && v.get("key").asString().equals(key)) return v.get("version").asInt();
        }
        return 0;
    }

    @Test
    void aCheckerNeverApprovesTheirOwnChange() {
        // An admin can make and check, but not both on one change.
        String live = liveProject();
        JsonNode change = admin.post("/api/changes", Map.of("projectId", live)).expect(201).json();
        admin.post("/api/projects/" + change.get("draftId").asString() + "/payloads", payload("Thing")).expect(201);
        admin.post("/api/changes/" + change.get("id").asString() + "/submit", Map.of()).expect(200);
        assertThat(admin.post("/api/changes/" + change.get("id").asString() + "/approve", Map.of()).expect(409).json().get("code").asString())
                .isEqualTo("OWN_CHANGE");
        checker.post("/api/changes/" + change.get("id").asString() + "/approve", Map.of()).expect(200);
    }

    @Test
    void deletingAProjectNeedsApprovalToo() {
        String live = liveProject();
        maker.delete("/api/projects/" + live).expect(409);
        JsonNode change = maker.post("/api/changes", Map.of("projectId", live, "kind", "DELETE")).expect(201).json();
        assertThat(change.get("status").asString()).isEqualTo("SUBMITTED");
        viewer.get("/api/projects/" + live).expect(200);
        checker.post("/api/changes/" + change.get("id").asString() + "/approve", Map.of()).expect(200);
        viewer.get("/api/projects/" + live).expect(404);
    }

    @Test
    void cancellingAChangeDropsItsWorkingCopy() {
        String live = liveProject();
        JsonNode change = maker.post("/api/changes", Map.of("projectId", live)).expect(201).json();
        otherMaker.post("/api/changes/" + change.get("id").asString() + "/cancel", null).expect(409);
        maker.post("/api/changes/" + change.get("id").asString() + "/cancel", null).expect(200);
        viewer.get("/api/projects/" + change.get("draftId").asString()).expect(404);
        otherMaker.post("/api/changes", Map.of("projectId", live)).expect(201);
    }

    @Test
    void aDirectEditAfterAChangeStartedStopsItsApproval() {
        String live = liveProject();
        String roleId = admin.post("/api/admin/roles", Map.of("name", "Direct " + UUID.randomUUID().toString().substring(0, 6),
                "features", List.of("PROJECT_VIEW", "OBJECT_EDIT", "DIRECT_EDIT"))).expect(201).id();
        String name = "d" + UUID.randomUUID().toString().substring(0, 8);
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", List.of(roleId))).expect(201);
        SignedInClient direct = new SignedInClient(mvc);
        direct.signIn(name, "Secret-pass-1").expect(200);

        JsonNode change = maker.post("/api/changes", Map.of("projectId", live)).expect(201).json();
        maker.post("/api/projects/" + change.get("draftId").asString() + "/payloads", payload("Mine")).expect(201);
        maker.post("/api/changes/" + change.get("id").asString() + "/submit", Map.of()).expect(200);
        direct.post("/api/projects/" + live + "/payloads", payload("Direct")).expect(201);
        assertThat(checker.get("/api/changes/" + change.get("id").asString()).json().get("stale").asBoolean()).isTrue();
        assertThat(checker.post("/api/changes/" + change.get("id").asString() + "/approve", Map.of()).expect(409).json().get("code").asString())
                .isEqualTo("STALE");
    }

    @Test
    void publishingToTheLibraryGoesThroughALibraryChangeAndKeepsTheLinks() {
        String live = liveProject();
        JsonNode change = maker.post("/api/changes", Map.of("projectId", live)).expect(201).json();
        String draft = change.get("draftId").asString();
        String money = maker.post("/api/projects/" + draft + "/payloads", payload("Money" + UUID.randomUUID().toString().substring(0, 4))).expect(201).id();
        maker.post("/api/projects/" + draft + "/library/publish", Map.of("objectIds", List.of(money))).expect(200);

        String libraryId = viewer.get("/api/library").json().get("projectId").asString();
        JsonNode libraryChange = viewer.get("/api/projects/" + libraryId).json().get("openChange");
        assertThat(libraryChange.get("maker").asString()).isEqualTo(maker.get("/api/auth/me").json().at("/user/username").asString());
        String libraryDraft = libraryChange.get("draftId").asString();
        assertThat(viewer.get("/api/projects/" + libraryDraft + "/payloads").json().size()).isEqualTo(1);
        assertThat(viewer.get("/api/projects/" + libraryId + "/payloads").json().size()).isZero();

        maker.post("/api/changes/" + change.get("id").asString() + "/submit", Map.of()).expect(200);
        maker.post("/api/changes/" + libraryChange.get("id").asString() + "/submit", Map.of()).expect(200);
        checker.post("/api/changes/" + libraryChange.get("id").asString() + "/approve", Map.of()).expect(200);
        checker.post("/api/changes/" + change.get("id").asString() + "/approve", Map.of()).expect(200);

        JsonNode libraryItem = viewer.get("/api/projects/" + libraryId + "/payloads").json().get(0);
        JsonNode projectItem = viewer.get("/api/projects/" + live + "/payloads").json().get(0);
        assertThat(projectItem.get("libraryId").asString()).isEqualTo(libraryItem.get("id").asString());
        assertThat(viewer.get("/api/library").json().get("usage").toString()).contains(live);
    }
}
