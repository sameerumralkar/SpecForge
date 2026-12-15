package dev.specbuilder.logging;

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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Request ids, the log file, and Administration -> Logs. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=false",
        "logging.file.name=target/logging-test/specforge.log",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-logging-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
@org.springframework.context.annotation.Import(LoggingApiTest.BrokenController.class)
class LoggingApiTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A call that fails in a way nobody planned for. */
    @RestController
    static class BrokenController {
        @GetMapping("/api/test-only/broken")
        String broken() {
            throw new IllegalStateException("the flux capacitor is empty");
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    LogService logs;

    @AfterEach
    void backToInfo() {
        logs.setLevel(new LogService.LevelRequest("INFO"));
    }

    private JsonNode json(MvcResult r) throws Exception {
        return JSON.readTree(r.getResponse().getContentAsString());
    }

    @Test
    void everyCallHasARequestIdAndErrorsQuoteIt() throws Exception {
        MvcResult ok = mvc.perform(get("/api/projects")).andReturn();
        assertThat(ok.getResponse().getHeader("X-Request-Id")).matches("[0-9a-f]{8}");

        // A request id from a proxy is kept.
        assertThat(mvc.perform(get("/api/projects").header("X-Request-Id", "proxy-123")).andReturn().getResponse().getHeader("X-Request-Id"))
                .isEqualTo("proxy-123");

        MvcResult invalid = mvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
        assertThat(invalid.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(invalid).get("requestId").asString()).isEqualTo(invalid.getResponse().getHeader("X-Request-Id"));

        MvcResult broken = mvc.perform(get("/api/test-only/broken")).andReturn();
        assertThat(broken.getResponse().getStatus()).isEqualTo(500);
        String id = json(broken).get("requestId").asString();
        assertThat(id).isEqualTo(broken.getResponse().getHeader("X-Request-Id"));
        assertThat(json(broken).get("detail").asString()).contains("reference");
        assertThat(json(broken).toString()).doesNotContain("flux capacitor"); // the details stay in the log

        // The log has the stack trace and the request line, under that id.
        JsonNode entries = json(mvc.perform(get("/api/admin/logs").param("requestId", id)).andReturn()).get("entries");
        assertThat(entries.toString()).contains("the flux capacitor is empty", "at dev.specbuilder.logging.LoggingApiTest",
                "GET /api/test-only/broken -> 500");
        for (JsonNode e : entries) assertThat(e.get("requestId").asString()).isEqualTo(id);
        assertThat(entries.get(0).get("user").asString()).isEqualTo("local");
    }

    @Test
    void adminChangesAreAuditedAndLogged() throws Exception {
        mvc.perform(post("/api/reference-data/channel").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"LOGCH\"}"))
                .andReturn();
        JsonNode view = json(mvc.perform(get("/api/admin/logs").param("text", "REFERENCE_VALUE_ADDED")).andReturn());
        assertThat(view.get("available").asBoolean()).isTrue();
        assertThat(view.get("entries").toString()).contains("Audit REFERENCE_VALUE_ADDED by local on channel LOGCH");
        // Filtering by level: only warnings and errors.
        for (JsonNode e : json(mvc.perform(get("/api/admin/logs").param("level", "WARN")).andReturn()).get("entries")) {
            assertThat(e.get("level").asString()).isIn("WARN", "ERROR");
        }
    }

    @Test
    void detailedLoggingCanBeSwitchedOnUntilTheNextRestart() throws Exception {
        assertThat(json(mvc.perform(get("/api/admin/logs")).andReturn()).get("level").asString()).isEqualTo("INFO");
        MvcResult debug = mvc.perform(put("/api/admin/logs/level").contentType(MediaType.APPLICATION_JSON).content("{\"level\":\"DEBUG\"}"))
                .andReturn();
        assertThat(json(debug).get("level").asString()).isEqualTo("DEBUG");
        mvc.perform(get("/api/projects")).andReturn();
        // Reads are logged now.
        assertThat(json(mvc.perform(get("/api/admin/logs").param("text", "GET /api/projects -> 200")).andReturn()).get("entries").size())
                .isPositive();
        assertThat(mvc.perform(put("/api/admin/logs/level").contentType(MediaType.APPLICATION_JSON).content("{\"level\":\"TRACE\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(json(mvc.perform(get("/api/admin/logs").param("text", "LOG_LEVEL_CHANGED")).andReturn()).get("entries").toString())
                .contains("INFO -> DEBUG");
    }

    @Test
    void theLogFileCanBeDownloaded() throws Exception {
        MvcResult file = mvc.perform(get("/api/admin/logs/file")).andReturn();
        assertThat(file.getResponse().getStatus()).isEqualTo(200);
        assertThat(file.getResponse().getHeader("Content-Disposition")).contains(".log");
        assertThat(file.getResponse().getContentAsString()).contains("dev.specbuilder");
        assertThat(Files.exists(logs.file())).isTrue();
    }

    @Test
    void onlyThoseWhoMayViewLogsGetThem() {
        assertThat(AccessRules.need("GET", "/api/admin/logs").toString()).contains(Feature.LOG_VIEW.name());
        assertThat(AccessRules.need("PUT", "/api/admin/logs/level").toString()).contains(Feature.LOG_VIEW.name());
        assertThat(Feature.ADMIN).contains(Feature.LOG_VIEW);
        assertThat(Feature.MAKER).doesNotContain(Feature.LOG_VIEW);
    }

    @Test
    void stackTracesStayWithTheirEntry() {
        List<LogService.LogEntry> parsed = LogService.parse("""
                2026-12-15T10:00:00.000+08:00 ERROR [maya|ab12cd34] d.s.api.ApiExceptionHandler : Unexpected error: boom
                java.lang.IllegalStateException: boom
                \tat dev.specbuilder.X.y(X.java:1)
                2026-12-15T10:00:01.000+08:00  INFO [-|-] dev.specbuilder.request : GET /api/projects -> 200 in 3 ms
                """);
        assertThat(parsed).hasSize(2);
        assertThat(parsed.get(0).user()).isEqualTo("maya");
        assertThat(parsed.get(0).message()).contains("boom", "at dev.specbuilder.X.y");
        assertThat(parsed.get(1).user()).isNull();
        assertThat(parsed.get(1).requestId()).isNull();
    }
}
