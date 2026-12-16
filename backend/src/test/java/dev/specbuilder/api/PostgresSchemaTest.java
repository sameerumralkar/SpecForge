package dev.specbuilder.api;

import dev.specbuilder.SpecBuilderBackendApplication;
import dev.specbuilder.storage.DatabaseCopier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the Flyway migration and Hibernate's schema validation against real PostgreSQL, then
 * exercises the trickiest SQL path: deleting a project whose payloads refer to each other.
 * Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"specbuilder.seed-sample=false", "specforge.auth.enabled=false"})
class PostgresSchemaTest extends ApiTestSupport {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    DataSource dataSource;

    @Test
    void sampleProjectRoundTripsOnPostgres() {
        Response sample = post("/api/projects/samples/order-service", null).expect(201);
        String p = sample.id();
        for (JsonNode e : get("/api/projects/" + p + "/endpoints").expect(200).json()) {
            get("/api/projects/" + p + "/endpoints/" + e.get("id").asString() + "/rules").expect(200);
        }
        String self = payload(p, "Folder", field("name", "STRING"));
        delete("/api/projects/" + p + "/payloads/" + self).expect(204);

        delete("/api/projects/" + p).expect(204);
        get("/api/projects/" + p).expect(404);
        assertThat(get("/api/projects").json().size()).isZero();
    }

    @Test
    void anH2DatabaseIsCopiedIntoPostgres() throws Exception {
        // An H2 SpecForge with the sample project (many empty uuid columns: fields that hold no object), roles and an admin.
        String h2 = "jdbc:h2:mem:pg-copy-source-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1";
        try (ConfigurableApplicationContext source = new SpringApplicationBuilder(SpecBuilderBackendApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=" + h2, "--spring.datasource.username=sa", "--spring.datasource.password=",
                        "--spring.profiles.active=default", "--specbuilder.seed-sample=true", "--specforge.auth.enabled=true",
                        "--specforge.auth.initial-admin-password=Admin-pass-123", "--specforge.data-dir=target/postgres-copy-test")) {
            assertThat(new JdbcTemplate(source.getBean(DataSource.class)).queryForObject(
                    "select count(*) from payload_field where ref_payload_id is null", Integer.class)).isPositive();
        }
        List<DatabaseCopier.TableCount> counts;
        List<String> log = new ArrayList<>();
        try (Connection from = DriverManager.getConnection(h2, "sa", ""); Connection to = dataSource.getConnection()) {
            counts = new DatabaseCopier(from, to, log::add).copy(true);
        }
        assertThat(counts).allSatisfy(c -> assertThat(c.target()).isEqualTo(c.source()));
        assertThat(counts.stream().filter(c -> c.table().equals("payload_field")).findFirst().orElseThrow().target()).isPositive();

        // PostgreSQL's SpecForge reads the copied sample.
        JsonNode sample = null;
        for (JsonNode pr : get("/api/projects").expect(200).json()) if (pr.get("name").asString().equals("Order Service")) sample = pr;
        assertThat(sample).isNotNull();
        get("/api/projects/" + sample.get("id").asString() + "/code").expect(200);
    }
}
