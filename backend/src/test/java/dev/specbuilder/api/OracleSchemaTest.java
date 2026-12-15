package dev.specbuilder.api;

import dev.specbuilder.SpecBuilderBackendApplication;
import dev.specbuilder.storage.DatabaseCopier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.oracle.OracleContainer;
import tools.jackson.databind.JsonNode;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SpecForge on Oracle (the "oracle" profile): the db/oracle migrations, Hibernate's schema validation, the sample's
 * SQL paths, and copying an H2 database into Oracle. Skipped when Docker is not available. The whole suite can also be
 * run against an Oracle database: SPECFORGE_TEST_DB_URL, SPRING_DATASOURCE_USERNAME/PASSWORD and SPRING_PROFILES_ACTIVE=oracle.
 */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("oracle")
@SpringBootTest(properties = {"specbuilder.seed-sample=false", "specforge.auth.enabled=false"})
class OracleSchemaTest extends ApiTestSupport {

    @Container
    @ServiceConnection
    static OracleContainer oracle = new OracleContainer("gvenzl/oracle-free:23-slim-faststart");

    @Autowired
    DataSource dataSource;

    @Test
    void sampleProjectRoundTripsOnOracle() {
        String p = post("/api/projects/samples/order-service", null).expect(201).id();
        for (JsonNode e : get("/api/projects/" + p + "/endpoints").expect(200).json()) {
            get("/api/projects/" + p + "/endpoints/" + e.get("id").asString() + "/rules").expect(200);
        }
        // Two async endpoints (no method, no path) in one project: allowed, though both have no route.
        String order = null;
        for (JsonNode pl : get("/api/projects/" + p + "/payloads").json()) if (pl.get("name").asString().equals("Order")) order = pl.get("id").asString();
        post("/api/projects/" + p + "/endpoints", async("auditTrail", "orders.audit", "SEND", order)).expect(201);
        // A route still may not be taken twice.
        int again = post("/api/projects/" + p + "/endpoints", rest("getOrderAgain", "GET", "/orders/{id}", null, order,
                param("id", "PATH", "UUID"))).status();
        assertThat(again).isIn(400, 409);
        // Long text (a CLOB on Oracle): an example of 6,000 characters.
        String note = "{\"note\":\"" + "x".repeat(6000) + "\"}";
        String big = post("/api/projects/" + p + "/payloads", map("name", "Big", "example", note, "fields", List.of(field("note", "STRING"))))
                .expect(201).id();
        assertThat(get("/api/projects/" + p + "/payloads/" + big).json().get("example").asString()).isEqualTo(note);
        // A capability tree (its level is cap_level on Oracle).
        String l1 = post("/api/projects/" + p + "/capabilities", map("name", "Payments")).expect(201).id();
        post("/api/projects/" + p + "/capabilities", map("name", "Card payments", "parentId", l1)).expect(201);
        JsonNode caps = get("/api/projects/" + p + "/capabilities").json();
        assertThat(caps.toString()).contains("\"level\":2", "Card payments");
        get("/api/projects/" + p + "/code").expect(200);
        get("/api/projects/" + p + "/export").expect(200);

        String self = payload(p, "Folder", field("name", "STRING"));
        delete("/api/projects/" + p + "/payloads/" + self).expect(204);
        delete("/api/projects/" + p).expect(204);
        get("/api/projects/" + p).expect(404);
    }

    @Test
    void anH2DatabaseIsCopiedIntoOracle() throws Exception {
        // An H2 SpecForge with the sample project, the library, roles and an admin.
        String h2 = "jdbc:h2:mem:copy-source-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        Map<String, java.time.Instant> before = new HashMap<>();
        try (ConfigurableApplicationContext source = new SpringApplicationBuilder(SpecBuilderBackendApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=" + h2, "--spring.profiles.active=default", "--specbuilder.seed-sample=true",
                        "--specforge.auth.enabled=true", "--specforge.auth.initial-admin-password=Admin-pass-123",
                        "--specforge.data-dir=target/oracle-copy-test")) {
            JdbcTemplate jdbc = new JdbcTemplate(source.getBean(DataSource.class));
            jdbc.queryForList("select name, created_at from project").forEach(r -> before.put((String) r.get("NAME"), instant(r.get("CREATED_AT"))));
        }
        assertThat(before).containsKey("Order Service");

        List<DatabaseCopier.TableCount> counts;
        List<String> log = new ArrayList<>();
        try (Connection from = DriverManager.getConnection(h2, "sa", ""); Connection to = dataSource.getConnection()) {
            // This SpecForge has made its own library already: without replace, nothing is overwritten.
            assertThatThrownBy(() -> new DatabaseCopier(from, to, log::add).copy(false))
                    .isInstanceOf(DatabaseCopier.CopyRefused.class).hasMessageContaining("already has projects");
            counts = new DatabaseCopier(from, to, log::add).copy(true);
        }
        assertThat(counts).allSatisfy(c -> assertThat(c.target()).isEqualTo(c.source()));
        assertThat(counts.stream().filter(c -> c.table().equals("capability")).findFirst().orElseThrow().target()).isPositive();
        assertThat(counts.stream().filter(c -> c.table().equals("app_user")).findFirst().orElseThrow().target()).isEqualTo(1);

        // Oracle's SpecForge reads it all: the sample, its rules, its capabilities and the same moments in time.
        JsonNode projects = get("/api/projects").expect(200).json();
        JsonNode sample = null;
        for (JsonNode pr : projects) if (pr.get("name").asString().equals("Order Service")) sample = pr;
        assertThat(sample).isNotNull();
        String p = sample.get("id").asString();
        for (JsonNode e : get("/api/projects/" + p + "/endpoints").expect(200).json()) {
            assertThat(get("/api/projects/" + p + "/endpoints/" + e.get("id").asString() + "/rules").expect(200).json().get("rules").size())
                    .isGreaterThanOrEqualTo(0);
        }
        get("/api/projects/" + p + "/code").expect(200);
        JdbcTemplate oracleJdbc = new JdbcTemplate(dataSource);
        Map<String, String> after = new HashMap<>();
        oracleJdbc.queryForList("select name, created_at from project").forEach(r -> after.put((String) r.get("NAME"), null));
        assertThat(after.keySet()).containsExactlyInAnyOrderElementsOf(before.keySet());
        String created = get("/api/projects/" + p).json().get("createdAt").asString();
        assertThat(java.time.Instant.parse(created)).isEqualTo(before.get("Order Service"));
    }

    private static java.time.Instant instant(Object v) {
        if (v instanceof java.time.OffsetDateTime o) return o.toInstant();
        if (v instanceof java.sql.Timestamp t) return t.toInstant();
        if (v instanceof java.time.Instant i) return i;
        throw new IllegalArgumentException("not a moment: " + v.getClass());
    }
}
