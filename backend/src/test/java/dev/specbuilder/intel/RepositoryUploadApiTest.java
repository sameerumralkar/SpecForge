package dev.specbuilder.intel;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Repositories uploaded from someone's computer: unpacked safely into the workspace, scanned, replaced by a new upload. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=false",
        "specforge.intel.workspace=target/intel-test-workspace",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-intel-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class RepositoryUploadApiTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path EXAMPLE = Path.of("../examples/repositories/customer-service-java").toAbsolutePath().normalize();
    static final Path UPLOADS = Path.of("target/intel-test-workspace/uploads").toAbsolutePath().normalize();

    @Autowired
    MockMvc mvc;
    final List<String> created = new ArrayList<>();

    @AfterEach
    void removeRepositories() throws Exception {
        for (String id : created) mvc.perform(delete("/api/intel/repositories/" + id));
        created.clear();
    }

    JsonNode call(String method, String url, Object body, int expected) throws Exception {
        var req = switch (method) {
            case "POST" -> post(url);
            case "PUT" -> put(url);
            case "DELETE" -> delete(url);
            default -> get(url);
        };
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String text = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(method + " " + url + " -> " + text).isEqualTo(expected);
        return text.isEmpty() ? null : JSON.readTree(text);
    }

    JsonNode upload(String repoId, byte[] zip, int expected) throws Exception {
        MvcResult r = mvc.perform(post("/api/intel/repositories/" + repoId + "/upload").contentType("application/zip").content(zip)).andReturn();
        String text = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as("upload -> " + text).isEqualTo(expected);
        return JSON.readTree(text);
    }

    String register(String name) throws Exception {
        String id = call("POST", "/api/intel/repositories", Map.of("name", name, "type", "UPLOAD", "location", name), 201).get("id").asString();
        created.add(id);
        return id;
    }

    JsonNode scan(String repoId) throws Exception {
        String scanId = call("POST", "/api/intel/repositories/" + repoId + "/scans", Map.of("type", "FULL"), 202).get("id").asString();
        long until = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < until) {
            JsonNode s = call("GET", "/api/intel/scans/" + scanId, null, 200);
            String status = s.get("status").asString();
            if (!status.equals("QUEUED") && !status.equals("RUNNING")) return s;
            Thread.sleep(50);
        }
        throw new AssertionError("scan " + scanId + " did not finish");
    }

    Set<String> objects(String repoId) throws Exception {
        Set<String> out = new TreeSet<>();
        for (JsonNode o : call("GET", "/api/intel/objects?size=500&repositoryId=" + repoId, null, 200).get("items")) out.add(o.get("name").asString());
        return out;
    }

    /** The example repository as a browser sends a chosen folder: everything under one top folder, plus extra entries. */
    static byte[] zipOfExample(String top, Map<String, String> extra, String... leaveOut) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8); Stream<Path> walk = Files.walk(EXAMPLE)) {
            for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                String rel = EXAMPLE.relativize(p).toString().replace('\\', '/');
                if (Arrays.stream(leaveOut).anyMatch(rel::endsWith)) continue;
                zip.putNextEntry(new ZipEntry(top + rel));
                zip.write(Files.readAllBytes(p));
                zip.closeEntry();
            }
            for (Map.Entry<String, String> e : extra.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    @Test
    void scansAnUploadedFolderAndReplacesItWithTheNextUpload() throws Exception {
        String repo = register("uploaded-customer-service");
        assertThat(call("GET", "/api/intel/repositories/" + repo, null, 200).get("uploaded").asBoolean()).isFalse();
        // Nothing uploaded yet: the scan says so.
        assertThat(scan(repo).toString()).contains("Nothing has been uploaded yet");

        JsonNode stored = upload(repo, zipOfExample("customer-service-java/", Map.of(
                "customer-service-java/node_modules/left-pad/index.js", "module.exports = 1",
                "customer-service-java/.git/config", "[core]")), 200);
        assertThat(stored.get("files").asInt()).isGreaterThan(10);
        // node_modules, .git and src/test: folders scans never read.
        assertThat(stored.get("skipped").asInt()).isEqualTo(3);
        assertThat(stored.get("skippedExamples").toString()).contains("node_modules/left-pad/index.js");
        // Paths start where the repository does: the single top folder is left out.
        assertThat(UPLOADS.resolve(repo).resolve("src/main/java/com/acme/customer/dto/CustomerDetails.java")).exists();
        assertThat(UPLOADS.resolve(repo).resolve("node_modules")).doesNotExist();
        assertThat(call("GET", "/api/intel/repositories/" + repo, null, 200).get("uploaded").asBoolean()).isTrue();

        JsonNode first = scan(repo);
        assertThat(first.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(objects(repo)).contains("CustomerDetails", "Address", "AccountEntity", "CustomerSummary");

        // A new upload replaces the files; the next scan sees what went.
        upload(repo, zipOfExample("customer-service-java/", Map.of(), "AccountEntity.java"), 200);
        assertThat(UPLOADS.resolve(repo).resolve("src/main/java/com/acme/customer/domain/AccountEntity.java")).doesNotExist();
        assertThat(scan(repo).get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(objects(repo)).contains("CustomerDetails").doesNotContain("AccountEntity");

        // Removing the repository removes its files.
        call("DELETE", "/api/intel/repositories/" + repo, null, 204);
        created.remove(repo);
        assertThat(UPLOADS.resolve(repo)).doesNotExist();
    }

    @Test
    void refusesWhatItWontUnpackAndKeepsThePreviousUpload() throws Exception {
        String repo = register("upload-refusals");
        upload(repo, zipOfExample("", Map.of()), 200);
        Path kept = UPLOADS.resolve(repo).resolve("pom.xml");
        assertThat(kept).exists();

        // A path outside the folder (zip slip), an absolute path, a drive letter: refused, and nothing changes.
        for (String evil : List.of("../../outside.txt", "/etc/passwd", "C:/Windows/win.ini", "a/../../outside.txt")) {
            JsonNode r = upload(repo, zipOfExample("", Map.of(evil, "x")), 400);
            assertThat(r.toString()).as(evil).contains("won't unpack");
        }
        assertThat(Path.of("target/intel-test-workspace/outside.txt")).doesNotExist();
        assertThat(kept).exists();
        // Not a zip, or nothing to scan.
        upload(repo, "plain text".getBytes(StandardCharsets.UTF_8), 400);
        assertThat(upload(repo, zipOfExample("", Map.of(), ""), 400).toString()).contains("has no files to scan");
        assertThat(kept).exists();

        // Only uploaded repositories take uploads; an upload stays one.
        String git = call("POST", "/api/intel/repositories", Map.of("name", "not-an-upload", "type", "GIT",
                "location", "https://example.com/acme/not-an-upload.git"), 201).get("id").asString();
        created.add(git);
        assertThat(upload(git, zipOfExample("", Map.of()), 400).toString()).contains("isn't an uploaded repository");
        assertThat(call("PUT", "/api/intel/repositories/" + repo, Map.of("name", "upload-refusals", "type", "GIT",
                "location", "https://example.com/x.git"), 400).toString()).contains("stays one");
        assertThat(call("POST", "/api/intel/repositories", Map.of("name", "upload-with-branch", "type", "UPLOAD", "location", "x",
                "branch", "main"), 400).toString()).contains("leave the branch empty");
    }

    JsonNode upload(String repoId, byte[] zip) throws Exception {
        return upload(repoId, zip, 200);
    }

    @Test
    void uploadingNeedsPermissionToManageRepositories() {
        assertThat(AccessRules.need("POST", "/api/intel/repositories/" + UUID.randomUUID() + "/upload").toString())
                .contains(Feature.REPOSITORY_MANAGE.name());
    }
}
