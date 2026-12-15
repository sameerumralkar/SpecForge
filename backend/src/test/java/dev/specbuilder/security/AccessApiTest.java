package dev.specbuilder.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Sign-in, role-based access and user/role administration, with sign-in turned on. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=true",
        "specforge.auth.four-eyes=false",
        "specforge.auth.initial-admin-password=Admin-pass-123",
        "specforge.data-dir=target/access-test-data",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-access-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class AccessApiTest {

    @Autowired
    MockMvc mvc;

    SignedInClient admin() {
        SignedInClient c = new SignedInClient(mvc);
        c.signIn("admin", "Admin-pass-123").expect(200);
        return c;
    }

    UUID role(SignedInClient admin, String name) {
        for (JsonNode r : admin.get("/api/admin/roles").expect(200).json()) {
            if (r.get("name").asString().equals(name)) return UUID.fromString(r.get("id").asString());
        }
        throw new AssertionError("no role " + name);
    }

    /** Makes a built-in user with the given roles and signs them in. */
    SignedInClient user(SignedInClient admin, String... roles) {
        String name = "u" + UUID.randomUUID().toString().substring(0, 8);
        List<String> ids = Arrays.stream(roles).map(r -> role(admin, r).toString()).toList();
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", ids)).expect(201);
        SignedInClient c = new SignedInClient(mvc);
        c.signIn(name, "Secret-pass-1").expect(200);
        return c;
    }

    @Test
    void nobodySignedInSeesOnlyTheSignInPage() {
        SignedInClient anon = new SignedInClient(mvc);
        JsonNode me = anon.get("/api/auth/me").expect(200).json();
        assertThat(me.get("authEnabled").asBoolean()).isTrue();
        assertThat(me.get("signedIn").asBoolean()).isFalse();
        anon.get("/api/projects").expect(401);
        anon.get("/api/admin/users").expect(401);
        assertThat(anon.get("/api/auth/methods").expect(200).json().get(0).get("source").asString()).isEqualTo("BUILTIN");
    }

    @Test
    void theFirstAdminSignsInAndHasEveryFeatureButDirectEditing() {
        SignedInClient c = new SignedInClient(mvc);
        JsonNode wrong = c.signIn("admin", "nope").expect(401).json();
        assertThat(wrong.get("detail").asString()).isEqualTo(AuthService.WRONG);
        JsonNode me = c.signIn("ADMIN", "Admin-pass-123").expect(200).json();
        assertThat(me.at("/user/username").asString()).isEqualTo("admin");
        assertThat(me.at("/user/roles").toString()).contains("Admin");
        assertThat(me.at("/user/mustChangePassword").asBoolean()).isTrue();
        List<String> features = new ArrayList<>();
        me.at("/user/features").forEach(f -> features.add(f.asString()));
        assertThat(features).contains("USER_ADMIN", "ROLE_ADMIN", "CHANGE_APPROVE").doesNotContain("DIRECT_EDIT");
        c.get("/api/projects").expect(200);
        c.post("/api/auth/logout", null).expect(204);
        c.get("/api/projects").expect(401);
    }

    @Test
    void theFourRolesComeWithTheirUsualFeatures() {
        SignedInClient admin = admin();
        Map<String, Set<String>> byRole = new HashMap<>();
        for (JsonNode r : admin.get("/api/admin/roles").expect(200).json()) {
            Set<String> f = new HashSet<>();
            r.get("features").forEach(x -> f.add(x.asString()));
            byRole.put(r.get("name").asString(), f);
        }
        assertThat(byRole.keySet()).contains("Viewer", "SA Maker", "SA Checker", "Admin");
        assertThat(byRole.get("Viewer")).containsExactlyInAnyOrder("PROJECT_VIEW", "REPORTS_VIEW", "CODE_DOWNLOAD");
        assertThat(byRole.get("SA Maker")).contains("ENDPOINT_EDIT", "CHANGE_SUBMIT").doesNotContain("CHANGE_APPROVE", "USER_ADMIN");
        assertThat(byRole.get("SA Checker")).contains("CHANGE_APPROVE").doesNotContain("ENDPOINT_EDIT", "CHANGE_SUBMIT");
        assertThat(admin.get("/api/admin/features").expect(200).json().size())
                .isEqualTo((int) Arrays.stream(Feature.values()).filter(Feature::offered).count());
    }

    @Test
    void aViewerReadsButCannotChangeAnything() {
        SignedInClient admin = admin();
        String project = admin.post("/api/projects", Map.of("name", "Viewer test " + UUID.randomUUID(), "basePackage", "com.example.v",
                "version", "1.0.0", "defaultImplementationStyle", "IMPLEMENTATION_CLASS", "allowCircularReferences", false)).expect(201).id();
        SignedInClient viewer = user(admin, "Viewer");
        viewer.get("/api/projects/" + project).expect(200);
        viewer.get("/api/projects/" + project + "/endpoints").expect(200);
        JsonNode refused = viewer.put("/api/projects/" + project, Map.of("name", "x")).expect(403).json();
        assertThat(refused.get("detail").asString()).contains("change project settings");
        viewer.post("/api/projects/" + project + "/endpoints", Map.of()).expect(403);
        viewer.post("/api/projects/" + project + "/capabilities", Map.of("name", "X")).expect(403);
        viewer.post("/api/reference-data/channel", Map.of("code", "NEW")).expect(403);
        viewer.get("/api/admin/users").expect(403);
        viewer.get("/api/reference-data").expect(200);
        admin.delete("/api/projects/" + project).expect(204);
    }

    @Test
    void givingARoleAFeatureTakesEffectAtOnce() {
        SignedInClient admin = admin();
        String roleId = admin.post("/api/admin/roles", Map.of("name", "Capability editors " + UUID.randomUUID().toString().substring(0, 6),
                "features", List.of("PROJECT_VIEW"))).expect(201).id();
        String name = "cap" + UUID.randomUUID().toString().substring(0, 6);
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", List.of(roleId))).expect(201);
        SignedInClient someone = new SignedInClient(mvc);
        someone.signIn(name, "Secret-pass-1").expect(200);
        someone.post("/api/projects", Map.of("name", "x")).expect(403);
        admin.put("/api/admin/roles/" + roleId, Map.of("name", admin.get("/api/admin/roles").json().findValues("name").stream()
                .map(JsonNode::asString).filter(n -> n.startsWith("Capability editors")).findFirst().orElseThrow(),
                "features", List.of("PROJECT_VIEW", "PROJECT_CREATE"))).expect(200);
        String project = someone.post("/api/projects", Map.of("name", "Made by " + name, "basePackage", "com.example.r", "version", "1.0.0",
                "defaultImplementationStyle", "IMPLEMENTATION_CLASS", "allowCircularReferences", false)).expect(201).id();
        admin.delete("/api/projects/" + project).expect(204);
        admin.delete("/api/admin/roles/" + roleId).expect(204);
        someone.get("/api/projects").expect(403);
    }

    @Test
    void theSystemRolesCannotBeDeletedOrRenamedAndTheLastAdminStays() {
        SignedInClient admin = admin();
        UUID adminRole = role(admin, "Admin");
        UUID viewerRole = role(admin, "Viewer");
        admin.delete("/api/admin/roles/" + viewerRole).expect(400);
        admin.put("/api/admin/roles/" + viewerRole, Map.of("name", "Readers")).expect(400);
        // Taking USER_ADMIN away from Admin would leave nobody to manage users.
        admin.put("/api/admin/roles/" + adminRole, Map.of("name", "Admin", "features", List.of("PROJECT_VIEW"))).expect(400);
        String adminId = null;
        for (JsonNode u : admin.get("/api/admin/users").expect(200).json()) {
            if (u.get("username").asString().equals("admin")) adminId = u.get("id").asString();
        }
        admin.put("/api/admin/users/" + adminId, Map.of("roleIds", List.of(viewerRole.toString()))).expect(400);
        admin.put("/api/admin/users/" + adminId, Map.of("active", false)).expect(400);
        admin.delete("/api/admin/users/" + adminId).expect(400);
    }

    @Test
    void aBuiltInAccountLocksAfterRepeatedFailuresAndAnAdminCanUnlockIt() {
        SignedInClient admin = admin();
        String name = "lock" + UUID.randomUUID().toString().substring(0, 6);
        String id = admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1",
                "roleIds", List.of(role(admin, "Viewer").toString()))).expect(201).id();
        SignedInClient c = new SignedInClient(mvc);
        for (int i = 0; i < 5; i++) c.signIn(name, "wrong-" + i).expect(401);
        assertThat(c.signIn(name, "Secret-pass-1").expect(401).json().get("detail").asString()).contains("locked");
        admin.post("/api/admin/users/" + id + "/unlock", null).expect(200);
        c.signIn(name, "Secret-pass-1").expect(200);
        List<String> actions = new ArrayList<>();
        admin.get("/api/admin/audit?limit=50").expect(200).json().forEach(e -> {
            if (name.equals(e.get("username").asString())) actions.add(e.get("action").asString());
        });
        assertThat(actions).contains("SIGN_IN_FAILED", "SIGN_IN_REFUSED", "SIGN_IN");
    }

    @Test
    void passwordsFollowTheRulesAndCanBeChanged() {
        SignedInClient admin = admin();
        String name = "pw" + UUID.randomUUID().toString().substring(0, 6);
        admin.post("/api/admin/users", Map.of("username", name, "password", "short")).expect(400);
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", List.of())).expect(201);
        admin.post("/api/admin/users", Map.of("username", name.toUpperCase(), "password", "Secret-pass-1")).expect(400);
        SignedInClient c = new SignedInClient(mvc);
        assertThat(c.signIn(name, "Secret-pass-1").expect(200).json().at("/user/mustChangePassword").asBoolean()).isTrue();
        c.post("/api/auth/password", Map.of("currentPassword", "nope", "newPassword", "Another-pass-2")).expect(400);
        c.post("/api/auth/password", Map.of("currentPassword", "Secret-pass-1", "newPassword", "Another-pass-2")).expect(204);
        assertThat(c.get("/api/auth/me").json().at("/user/mustChangePassword").asBoolean()).isFalse();
        new SignedInClient(mvc).signIn(name, "Another-pass-2").expect(200);
    }

    @Test
    void aDeactivatedUserIsSignedOutAtOnce() {
        SignedInClient admin = admin();
        SignedInClient viewer = user(admin, "Viewer");
        String username = viewer.get("/api/auth/me").json().at("/user/username").asString();
        String id = viewer.get("/api/auth/me").json().at("/user/id").asString();
        viewer.get("/api/projects").expect(200);
        admin.put("/api/admin/users/" + id, Map.of("active", false)).expect(200);
        viewer.get("/api/projects").expect(401);
        assertThat(new SignedInClient(mvc).signIn(username, "Secret-pass-1").expect(401).json().get("detail").asString()).contains("deactivated");
    }

    @Test
    void applicationsAndRepositoriesHaveTheirOwnPermission() {
        SignedInClient admin = admin();
        String refOnly = admin.post("/api/admin/roles", Map.of("name", "Ref " + UUID.randomUUID().toString().substring(0, 6),
                "features", List.of("PROJECT_VIEW", "REFERENCE_DATA_ADMIN"))).expect(201).id();
        String appOnly = admin.post("/api/admin/roles", Map.of("name", "Apps " + UUID.randomUUID().toString().substring(0, 6),
                "features", List.of("PROJECT_VIEW", "APPLICATION_ADMIN"))).expect(201).id();
        SignedInClient ref = withRole(admin, refOnly), apps = withRole(admin, appOnly);
        String code = "A" + UUID.randomUUID().toString().substring(0, 6);
        ref.post("/api/reference-data/application", Map.of("code", code)).expect(403);
        ref.post("/api/reference-data/channel", Map.of("code", code)).expect(201);
        apps.post("/api/reference-data/channel", Map.of("code", code + "X")).expect(403);
        apps.post("/api/reference-data/application", Map.of("code", code)).expect(201);
        apps.post("/api/reference-data/repositories", Map.of("code", "team/" + code)).expect(201);
        assertThat(admin.get("/api/auth/me").json().at("/user/features").toString()).contains("APPLICATION_ADMIN");
    }

    SignedInClient withRole(SignedInClient admin, String roleId) {
        String name = "r" + UUID.randomUUID().toString().substring(0, 8);
        admin.post("/api/admin/users", Map.of("username", name, "password", "Secret-pass-1", "roleIds", List.of(roleId))).expect(201);
        SignedInClient c = new SignedInClient(mvc);
        c.signIn(name, "Secret-pass-1").expect(200);
        return c;
    }

    @Test
    void changesNeedTheCsrfToken() {
        SignedInClient admin = admin();
        admin.sendCsrf = false;
        admin.post("/api/projects", Map.of("name", "x")).expect(403);
        admin.sendCsrf = true;
        admin.post("/api/projects", Map.of("name", "")).expect(400);
    }
}
