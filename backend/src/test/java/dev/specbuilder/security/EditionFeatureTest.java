package dev.specbuilder.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** An edition's own feature (here Bitbucket push): offered in the role matrix, given to SA Maker and Admin once. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=true",
        "specforge.auth.initial-admin-password=Admin-pass-123",
        "specforge.data-dir=target/edition-test-data",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-edition-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class EditionFeatureTest {

    static {
        Feature.enableEdition(Feature.BITBUCKET_PUSH);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    AccessInitializer initializer;

    Map<String, JsonNode> roles(SignedInClient admin) {
        Map<String, JsonNode> out = new HashMap<>();
        admin.get("/api/admin/roles").expect(200).json().forEach(r -> out.put(r.get("name").asString(), r));
        return out;
    }

    @Test
    void anEditionFeatureIsOfferedAndGivenOnce() {
        SignedInClient admin = new SignedInClient(mvc);
        admin.signIn("admin", "Admin-pass-123").expect(200);
        // (The Agents edition offers Run agents too; elsewhere it isn't offered.)
        List<String> offered = admin.get("/api/admin/features").json().findValuesAsString("feature");
        assertThat(offered).contains("BITBUCKET_PUSH");
        assertThat(offered.contains("AGENT_RUN")).isEqualTo(Feature.AGENT_RUN.offered());
        Map<String, JsonNode> roles = roles(admin);
        assertThat(roles.get("SA Maker").get("features").toString()).contains("BITBUCKET_PUSH");
        assertThat(roles.get("SA Maker").get("features").toString().contains("AGENT_RUN")).isEqualTo(Feature.AGENT_RUN.offered());
        assertThat(roles.get("Viewer").get("features").toString()).doesNotContain("BITBUCKET_PUSH");

        // An admin takes it away from SA Maker; a restart doesn't give it back.
        JsonNode maker = roles.get("SA Maker");
        List<String> without = new ArrayList<>();
        maker.get("features").forEach(f -> { if (!f.asString().equals("BITBUCKET_PUSH")) without.add(f.asString()); });
        admin.put("/api/admin/roles/" + maker.get("id").asString(), Map.of("name", "SA Maker", "features", without)).expect(200);
        initializer.run(new DefaultApplicationArguments());
        assertThat(roles(admin).get("SA Maker").get("features").toString()).doesNotContain("BITBUCKET_PUSH");
        long added = 0;
        for (JsonNode e : admin.get("/api/admin/audit?limit=200").json()) {
            if (e.get("action").asString().equals("FEATURE_ADDED") && e.get("target").asString().equals("BITBUCKET_PUSH")) added++;
        }
        assertThat(added).isEqualTo(1);
    }
}
