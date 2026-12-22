package dev.specbuilder.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Troubleshooting: "Trace every call" logs each call into the controllers and services, with safe argument summaries
 * and times; every change made through the API has an audit record, once.
 */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=true",
        "specforge.auth.four-eyes=false",
        "specforge.auth.initial-admin-password=Admin-pass-123",
        "specforge.data-dir=target/trace-test-data",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-trace-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class TracingAndAuditApiTest {

    @Autowired
    MockMvc mvc;

    SignedInClient admin() {
        SignedInClient c = new SignedInClient(mvc);
        c.signIn("admin", "Admin-pass-123").expect(200);
        return c;
    }

    @AfterEach
    void normalLogging() {
        admin().put("/api/admin/logs/level", Map.of("level", "INFO")).expect(200);
    }

    @Test
    void traceEveryCallFollowsARequestThroughItsControllerAndServices(CapturedOutput output) {
        SignedInClient admin = admin();
        assertThat(admin.put("/api/admin/logs/level", Map.of("level", "TRACE")).expect(200).json().get("level").asString()).isEqualTo("TRACE");
        String name = "Traced " + UUID.randomUUID().toString().substring(0, 6);
        String id = admin.post("/api/projects", Map.of("name", name, "basePackage", "com.example.traced", "version", "1.0.0")).expect(201).id();
        admin.get("/api/projects/" + id).expect(200);
        String out = output.getOut();
        // In and out of the controller, then the service it calls, indented, with the time.
        assertThat(out).contains("→ ProjectController.create(", "  → ProjectService.create(", "← ProjectController.create ", " ms");
        assertThat(out).contains("→ ProjectController.get(id=" + id + ")");
        // Only summaries: the request object by its type, never its content.
        assertThat(out).contains("ProjectController.create(request=ProjectRequest");
        // A refusal shows where it was refused, at DEBUG and above.
        admin.post("/api/projects", Map.of("name", "")).expect(400);
        assertThat(output.getOut()).contains("✗ ProjectService.create failed after");
        // Back to normal: no more trace lines.
        admin.put("/api/admin/logs/level", Map.of("level", "INFO")).expect(200);
        int before = output.getOut().length();
        admin.get("/api/projects/" + id).expect(200);
        assertThat(output.getOut().substring(before)).doesNotContain("→ ProjectController.get");
        admin.put("/api/admin/logs/level", Map.of("level", "LOUD")).expect(400);
    }

    @Test
    void aScanTokenGoesWithTheSignedInUsersNameUnlessAnotherIsGiven(CapturedOutput output) {
        SignedInClient admin = admin();
        String name = "tokened-" + UUID.randomUUID().toString().substring(0, 6);
        String repo = admin.post("/api/intel/repositories", Map.of("name", name, "type", "GIT",
                "location", "https://specforge-test.invalid/acme/" + name + ".git")).expect(201).id();
        admin.post("/api/intel/repositories/" + repo + "/scans", Map.of("type", "FULL", "token", "not-a-real-token")).expect(202);
        long until = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < until && !output.getOut().contains("a token given with this scan (user name admin)")) {
            try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        assertThat(output.getOut()).contains("a token given with this scan (user name admin)").doesNotContain("not-a-real-token");
    }

    @Test
    void everyChangeHasAnAuditRecordOnce() {
        SignedInClient admin = admin();
        String name = "Audited " + UUID.randomUUID().toString().substring(0, 6);
        String id = admin.post("/api/projects", Map.of("name", name, "basePackage", "com.example.audited", "version", "1.0.0")).expect(201).id();
        admin.post("/api/projects/" + id + "/payloads", Map.of("name", "Order", "fields", List.of(Map.of("name", "orderId", "type", "STRING"))))
                .expect(201);
        admin.get("/api/projects/" + id).expect(200);
        String user = "aud" + UUID.randomUUID().toString().substring(0, 6);
        admin.post("/api/admin/users", Map.of("username", user, "password", "Secret-pass-1", "roleIds", List.of())).expect(201);

        List<JsonNode> events = new ArrayList<>();
        admin.get("/api/admin/audit?limit=100").expect(200).json().forEach(events::add);
        // The changes, by whom, with the call: creating the project and its object; reads aren't audited.
        assertThat(events).anyMatch(e -> e.get("action").asString().equals("API_CHANGE") && e.get("target").asString().equals("POST /api/projects")
                && e.get("username").asString().equals("admin") && e.get("details").asString().contains("ProjectController.create"));
        assertThat(events).anyMatch(e -> e.get("action").asString().equals("API_CHANGE")
                && e.get("target").asString().equals("POST /api/projects/" + id + "/payloads"));
        assertThat(events).noneMatch(e -> e.get("target").asString().equals("GET /api/projects/" + id));
        // A change that records its own audit event isn't recorded twice.
        assertThat(events).anyMatch(e -> e.get("action").asString().equals("USER_CREATED"));
        assertThat(events).noneMatch(e -> e.get("action").asString().equals("API_CHANGE") && e.get("target").asString().equals("POST /api/admin/users"));
        // Refused changes aren't changes.
        admin.post("/api/projects", Map.of("name", "")).expect(400);
        List<JsonNode> after = new ArrayList<>();
        admin.get("/api/admin/audit?limit=5").expect(200).json().forEach(after::add);
        assertThat(after.getFirst().get("target").asString()).isNotEqualTo("POST /api/projects");
    }
}
