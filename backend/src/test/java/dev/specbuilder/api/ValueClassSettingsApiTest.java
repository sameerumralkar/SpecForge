package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The project settings for the generated value classes: a class-name suffix, their package, classes or records. */
class ValueClassSettingsApiTest extends ApiTestSupport {

    private static Map<String, Object> settings(String name, Object suffix, Object pkg, Object style) {
        Map<String, Object> m = project(name, false);
        m.put("dtoSuffix", suffix);
        m.put("dtoPackage", pkg);
        m.put("dtoStyle", style);
        return m;
    }

    @Test
    void savesChecksAndKeepsTheSettings() {
        String p = newProject();
        JsonNode fresh = get("/api/projects/" + p).json();
        assertThat(fresh.get("dtoSuffix").isNull()).isTrue();
        assertThat(fresh.get("dtoPackage").asString()).isEqualTo("dto");
        assertThat(fresh.get("dtoStyle").asString()).isEqualTo("CLASS");

        String name = fresh.get("name").asString();
        JsonNode saved = put("/api/projects/" + p, settings(name, "VO", "model.vo", "RECORD")).expect(200).json();
        assertThat(saved.get("dtoSuffix").asString()).isEqualTo("VO");
        assertThat(saved.get("dtoPackage").asString()).isEqualTo("model.vo");
        assertThat(saved.get("dtoStyle").asString()).isEqualTo("RECORD");

        // Left out of a change, they stay as they are.
        JsonNode kept = put("/api/projects/" + p, project(name, false)).expect(200).json();
        assertThat(kept.get("dtoSuffix").asString()).isEqualTo("VO");
        assertThat(kept.get("dtoStyle").asString()).isEqualTo("RECORD");

        Response bad = put("/api/projects/" + p, settings(name, "V O", "Model.2vo", "RECORD")).expect(400);
        assertThat(bad.errorFields()).containsExactlyInAnyOrder("dtoSuffix", "dtoPackage");
        assertThat(put("/api/projects/" + p, settings(name, "1VO", "vo", "CLASS")).expect(400).errorFields()).containsExactly("dtoSuffix");

        // An empty suffix clears it; the default package comes back as "dto".
        JsonNode cleared = put("/api/projects/" + p, settings(name, "", "dto", "CLASS")).expect(200).json();
        assertThat(cleared.get("dtoSuffix").isNull()).isTrue();
        assertThat(cleared.get("dtoPackage").asString()).isEqualTo("dto");
    }

    @Test
    void theCodeFollowsTheSettings() {
        String p = post("/api/projects/samples/order-service", null).expect(201).id();
        track(p);
        String name = get("/api/projects/" + p).json().get("name").asString();
        put("/api/projects/" + p, settings(name, "Vo", "vo", "CLASS")).expect(200);
        String order = null;
        for (JsonNode f : get("/api/projects/" + p + "/code").json().get("files")) {
            if (f.get("path").asString().endsWith("/vo/OrderVo.java")) order = f.get("content").asString();
        }
        assertThat(order).contains("package com.example.test.vo;", "public class OrderVo {", "public CustomerVo getCustomer()");
        // The API spec is about the API, not the Java names: it keeps the payload names.
        assertThat(get("/api/projects/" + p + "/specs").json().toString()).contains("#/components/schemas/Order").doesNotContain("OrderVo");
    }

    @Test
    void exportAndImportKeepTheSettings() {
        String p = newProject();
        String name = get("/api/projects/" + p).json().get("name").asString();
        put("/api/projects/" + p, settings(name, "VO", "vo", "RECORD")).expect(200);
        JsonNode export = get("/api/projects/" + p + "/export").json();
        assertThat(export.at("/project/dtoSuffix").asString()).isEqualTo("VO");
        String copy = post("/api/projects/import", export).expect(201).json().at("/project/id").asString();
        track(copy);
        JsonNode imported = get("/api/projects/" + copy).json();
        assertThat(imported.get("dtoSuffix").asString()).isEqualTo("VO");
        assertThat(imported.get("dtoPackage").asString()).isEqualTo("vo");
        assertThat(imported.get("dtoStyle").asString()).isEqualTo("RECORD");
    }
}
