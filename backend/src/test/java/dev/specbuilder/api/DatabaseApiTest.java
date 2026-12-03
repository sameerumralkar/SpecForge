package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Database design: tables, links between them, indexes, views, DDL for four databases, and tables from objects. */
class DatabaseApiTest extends ApiTestSupport {

    static Map<String, Object> col(String name, String type, Object... more) {
        Map<String, Object> c = map("name", name, "type", type);
        for (int i = 0; i < more.length; i += 2) c.put((String) more[i], more[i + 1]);
        return c;
    }

    String ddl(String p, String dialect) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/projects/" + p + "/database/ddl?dialect=" + dialect)).andReturn().getResponse().getContentAsString();
    }

    /** merchant ← qr_code (cascade), an index, and a view joining them. */
    String design(String p) {
        String db = "/api/projects/" + p + "/database";
        post(db + "/tables", map("name", "merchant", "description", "Merchants that accept QR payments", "columns", List.of(
                col("id", "UUID", "primaryKey", true), col("name", "VARCHAR", "length", 100, "nullable", false, "description", "Trading name"),
                col("uen", "VARCHAR", "length", 10, "unique", true)))).expect(201);
        post(db + "/tables", map("name", "qr_code", "columns", List.of(
                col("id", "UUID", "primaryKey", true),
                col("merchant_id", "UUID", "nullable", false, "references", "merchant", "onDelete", "CASCADE"),
                col("amount", "DECIMAL", "length", 12, "scale", 2), col("active", "BOOLEAN", "defaultValue", "TRUE"),
                col("created_at", "TIMESTAMP", "nullable", false)),
                "indexes", List.of(map("columns", List.of("merchant_id", "created_at"))))).expect(201);
        post(db + "/views", map("name", "qr_code_with_merchant", "description", "Each QR code with its merchant's name", "from", "qr_code",
                "joins", List.of(map("type", "INNER", "table", "merchant", "leftColumn", "qr_code.merchant_id", "rightColumn", "id")),
                "columns", List.of(map("expression", "qr_code.id", "alias", "qr_id"), map("expression", "merchant.name", "alias", "merchant_name"),
                        map("expression", "qr_code.amount")),
                "where", "qr_code.active = TRUE")).expect(201);
        return db;
    }

    @Test
    void tablesLinksIndexesAndViewsBecomeDdlForEachDatabase() throws Exception {
        String p = newProject();
        String db = design(p);
        JsonNode view = get(db).expect(200).json();
        assertThat(view.get("dialect").asString()).isEqualTo("POSTGRESQL");
        assertThat(texts(view.get("dialects"), "label")).containsExactly("PostgreSQL", "Oracle", "MySQL", "MariaDB");
        assertThat(view.get("problems").size()).isZero();
        JsonNode qr = view.get("tables").get(1);
        assertThat(qr.at("/columns/1/referencesColumn").asString()).isEqualTo("id"); // the primary key, filled in
        assertThat(texts(view.get("tables").get(0).get("referencedBy"), null)).containsExactly("qr_code.merchant_id");
        assertThat(view.at("/views/0/select").asString()).contains("JOIN merchant ON qr_code.merchant_id = merchant.id", "WHERE qr_code.active = TRUE");

        String pg = ddl(p, "POSTGRESQL");
        assertThat(pg).contains("CREATE TABLE merchant (", "id UUID NOT NULL", "name VARCHAR(100) NOT NULL", "CONSTRAINT pk_merchant PRIMARY KEY (id)",
                "CONSTRAINT uq_merchant_uen UNIQUE (uen)", "amount NUMERIC(12, 2)", "active BOOLEAN DEFAULT TRUE", "TIMESTAMP WITH TIME ZONE NOT NULL",
                "ALTER TABLE qr_code ADD CONSTRAINT fk_qr_code_merchant_id FOREIGN KEY (merchant_id) REFERENCES merchant (id) ON DELETE CASCADE;",
                "CREATE INDEX ix_qr_code_merchant_id_created_at ON qr_code (merchant_id, created_at);",
                "CREATE OR REPLACE VIEW qr_code_with_merchant AS", "COMMENT ON COLUMN merchant.name IS 'Trading name';");
        assertThat(ddl(p, "ORACLE")).contains("id RAW(16) NOT NULL", "name VARCHAR2(100 CHAR) NOT NULL", "amount NUMBER(12, 2)", "active NUMBER(1)",
                "COMMENT ON TABLE merchant IS 'Merchants that accept QR payments';");
        assertThat(ddl(p, "MYSQL")).contains("id BINARY(16) NOT NULL", "created_at DATETIME(6) NOT NULL", "name VARCHAR(100) NOT NULL COMMENT 'Trading name'",
                ") COMMENT='Merchants that accept QR payments';").doesNotContain("COMMENT ON");
        assertThat(ddl(p, "MARIADB")).contains("id UUID NOT NULL", "amount DECIMAL(12, 2)");

        // The project's database, and the ER diagram with the other diagrams.
        put(db + "/dialect", map("dialect", "ORACLE")).expect(200);
        assertThat(ddl(p, "")).contains("RAW(16)");
        JsonNode diagrams = get("/api/projects/" + p + "/diagrams").json();
        JsonNode er = null;
        for (JsonNode d : diagrams.get("diagrams")) if (d.get("id").asString().equals("database")) er = d;
        assertThat(er.get("kind").asString()).isEqualTo("ER");
        assertThat(er.get("title").asString()).isEqualTo("Database design (Oracle)");
        assertThat(er.get("mermaid").asString()).contains("erDiagram", "merchant ||--o{ qr_code : \"merchant_id\"", "uuid merchant_id FK",
                "merchant ||..o{ qr_code_with_merchant : \"view\"");
        assertThat(diagrams.get("problems").toString()).doesNotContain("\"database\"");
    }

    @Test
    void saveChecksNamesTypesAndLinks() {
        String p = newProject();
        String db = design(p);
        assertThat(post(db + "/tables", map("name", "bad table", "columns", List.of(col("id", "UUID"), col("id", "UUID"),
                col("x", "VARCHAR", "length", 0), col("y", "UUID", "references", "nowhere")))).expect(400).errorFields())
                .contains("name", "columns[1].name", "columns[2].length", "columns[3].references");
        assertThat(post(db + "/tables", map("name", "MERCHANT", "columns", List.of(col("id", "UUID")))).expect(400).errorFields()).contains("name");
        assertThat(post(db + "/views", map("name", "v", "from", "qr_code", "columns", List.of(map("expression", "merchant.name")))).expect(400)
                .errorsFor("columns[0].expression")).anyMatch(m -> m.contains("not in the view"));
        post(db + "/views", map("name", "v_custom", "sql", "SELECT id FROM merchant")).expect(201);
        assertThat(post(db + "/views", map("name", "v_bad", "sql", "DROP TABLE merchant")).expect(400).errorFields()).contains("sql");

        // A table something links to can't go; renaming it renames the links and the views.
        String merchant = get(db).json().get("tables").get(0).get("id").asString();
        assertThat(delete(db + "/tables/" + merchant).expect(400).errorsFor("name")).anyMatch(m -> m.contains("qr_code.merchant_id"));
        JsonNode m = get(db).json().get("tables").get(0);
        put(db + "/tables/" + merchant, map("name", "merchants", "columns", m.get("columns"))).expect(200);
        JsonNode after = get(db).json();
        assertThat(after.at("/tables/1/columns/1/references").asString()).isEqualTo("merchants");
        assertThat(after.at("/views/0/select").asString()).contains("JOIN merchants ON qr_code.merchant_id = merchants.id", "merchants.name AS merchant_name");
        assertThat(after.at("/views/1/select").asString()).isEqualTo("SELECT id FROM merchants");
        assertThat(after.get("problems").size()).isZero();
    }

    @Test
    void tablesFromObjectsLinkThemAndTheGeneratedCodeUsesThem() throws Exception {
        JsonNode example = JSON.readTree(Files.readString(Path.of("../examples/sgqr-paynow-payments.specbuilder.json")));
        String p = post("/api/projects/import?name=DB " + UUID.randomUUID(), example).expect(201).json().at("/project/id").asString();
        track(p);
        String db = "/api/projects/" + p + "/database";
        List<String> persisted = texts(get(db + "/persisted-objects").json(), null);
        assertThat(persisted).contains("QrCode", "Payment");

        JsonNode result = post(db + "/from-objects", map("objects", List.of("Merchant", "QrCode", "Payment"))).expect(201).json();
        assertThat(texts(result.get("created"), null)).containsExactly("merchant", "qr_code", "payment");
        Map<String, JsonNode> tables = new HashMap<>();
        result.at("/database/tables").forEach(t -> tables.put(t.get("name").asString(), t));
        JsonNode qr = tables.get("qr_code");
        assertThat(qr.get("object").asString()).isEqualTo("QrCode");
        assertThat(qr.get("columns").get(0).get("primaryKey").asBoolean()).isTrue();
        assertThat(qr.get("columns").toString()).contains("\"field\":\"qrType\"");
        assertThat(result.at("/database/problems").toString()).doesNotContain("ERROR");
        // Objects that already have a table are left alone.
        assertThat(texts(post(db + "/from-objects", map("objects", List.of("QrCode"))).expect(201).json().get("skipped"), null))
                .anyMatch(s -> s.startsWith("QrCode"));

        // The generated entity stores QrCode in qr_code, each field in its designed column; the migration is the DDL.
        put(db + "/dialect", map("dialect", "ORACLE")).expect(200);
        JsonNode code = get("/api/projects/" + p + "/code").json();
        String entity = null, migration = null, pom = null, yml = null;
        for (JsonNode f : code.get("files")) {
            String path = f.get("path").asString();
            if (path.endsWith("/persistence/QrCodeEntity.java")) entity = f.get("content").asString();
            if (path.endsWith("db/migration/V1__schema.sql")) migration = f.get("content").asString();
            if (path.equals("pom.xml") || path.endsWith("/pom.xml")) pom = f.get("content").asString();
            if (path.endsWith("application.yml")) yml = f.get("content").asString();
        }
        assertThat(entity).contains("@jakarta.persistence.Table(name = \"qr_code\")", "@jakarta.persistence.Column(name = \"qr_type\")");
        assertThat(migration).contains("CREATE TABLE qr_code (", "RAW(16)");
        assertThat(pom).contains("spring-boot-starter-flyway", "flyway-database-oracle", "ojdbc11");
        assertThat(yml).contains("on-profile: oracle", "jdbc:oracle:thin:", "ddl-auto: none");
    }

    @Test
    void theDesignTravelsInTheExportAndIsVersioned() {
        String p = newProject();
        String db = design(p);
        put(db + "/dialect", map("dialect", "MARIADB")).expect(200);
        JsonNode export = get("/api/projects/" + p + "/export").json();
        assertThat(export.at("/database/dialect").asString()).isEqualTo("MARIADB");
        assertThat(export.at("/database/tables").size()).isEqualTo(2);
        String copy = post("/api/projects/import", export).expect(201).json().get("project").get("id").asString();
        track(copy);
        JsonNode copied = get("/api/projects/" + copy + "/database").json();
        assertThat(copied.get("dialect").asString()).isEqualTo("MARIADB");
        assertThat(copied.at("/tables/1/columns/1/references").asString()).isEqualTo("merchant");
        assertThat(copied.at("/views/0/name").asString()).isEqualTo("qr_code_with_merchant");

        String qrId = get(db).json().at("/tables/1/id").asString();
        JsonNode qr = get(db).json().at("/tables/1");
        List<Object> cols = new ArrayList<>(JSON.convertValue(qr.get("columns"), List.class));
        cols.add(col("note", "TEXT"));
        put(db + "/tables/" + qrId, map("name", "qr_code", "columns", cols, "indexes", qr.get("indexes"))).expect(200);
        int version = 0;
        for (JsonNode v : get("/api/projects/" + p + "/versions").json().get("items")) {
            if (v.get("kind").asString().equals("TABLE") && v.get("key").asString().equals("qr_code")) version = v.get("version").asInt();
        }
        assertThat(version).isEqualTo(2);
    }
}
