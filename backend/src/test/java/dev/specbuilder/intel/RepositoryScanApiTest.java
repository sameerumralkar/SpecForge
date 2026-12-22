package dev.specbuilder.intel;

import dev.specbuilder.security.AccessRules;
import dev.specbuilder.security.Feature;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Registering repositories, scanning them in the background, the discovered inventories, and change detection. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=false",
        "specforge.intel.workspace=target/intel-test-workspace",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-intel-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class RepositoryScanApiTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path EXAMPLES = Path.of("../examples/repositories").toAbsolutePath().normalize();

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

    String register(String name, String type, String location) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "type", type, "location", location));
        String id = call("POST", "/api/intel/repositories", body, 201).get("id").asString();
        created.add(id);
        return id;
    }

    JsonNode scan(String repoId, String type) throws Exception {
        String scanId = call("POST", "/api/intel/repositories/" + repoId + "/scans", Map.of("type", type), 202).get("id").asString();
        return await(scanId);
    }

    JsonNode await(String scanId) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < until) {
            JsonNode s = call("GET", "/api/intel/scans/" + scanId, null, 200);
            String status = s.get("status").asString();
            if (!status.equals("QUEUED") && !status.equals("RUNNING")) return s;
            Thread.sleep(50);
        }
        throw new AssertionError("scan " + scanId + " did not finish");
    }

    Map<String, JsonNode> objects(String repoId) throws Exception {
        Map<String, JsonNode> out = new TreeMap<>();
        for (JsonNode o : call("GET", "/api/intel/objects?size=500&repositoryId=" + repoId, null, 200).get("items")) out.put(o.get("name").asString(), o);
        return out;
    }

    JsonNode field(JsonNode objectDetail, String name) {
        for (JsonNode f : objectDetail.get("fields")) if (f.get("name").asString().equals(name)) return f;
        throw new AssertionError("no field " + name);
    }

    @Test
    void scansAMixedJavaRepositoryAndReportsWhatItCannotRead() throws Exception {
        String repo = register("customer-service-java", "LOCAL", EXAMPLES.resolve("customer-service-java").toString());
        JsonNode scan = scan(repo, "FULL");
        assertThat(scan.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(scan.get("technologies").toString()).contains("JAVA", "SPRING_BOOT", "OPENAPI", "TYPESCRIPT", "MAVEN");
        // TypeScript is detected and reported, not read.
        assertThat(scan.at("/unsupported/technologies").toString()).contains("TYPESCRIPT").doesNotContain("\"JAVA\"", "MAVEN");
        assertThat(scan.get("filesUnsupported").asInt()).isEqualTo(1); // the TypeScript file; pom.xml has nothing to extract
        assertThat(scan.at("/unsupported/constructs").toString()).contains("generic type variable");

        Map<String, JsonNode> objects = objects(repo);
        assertThat(objects.keySet()).contains("CustomerDetails", "Address", "CustomerStatus", "CreateCustomerRequest", "CustomerEntity",
                "AccountEntity", "PageResponse", "CustomerSummary");
        assertThat(objects.keySet()).doesNotContain("CustomerService", "CustomerController", "CustomerDetailsTest");
        assertThat(objects.get("CustomerSummary").get("technology").asString()).isEqualTo("OPENAPI");
        assertThat(objects.get("CustomerDetails").get("businessDomain").asString()).isEqualTo("customer");
        assertThat(objects.get("CustomerDetails").get("domainSource").asString()).isEqualTo("INFERRED");

        JsonNode details = call("GET", "/api/intel/objects/" + objects.get("CustomerDetails").get("id").asString(), null, 200);
        assertThat(field(details, "status").get("normalizedType").asString()).isEqualTo("ENUM");
        assertThat(field(details, "status").get("enumValues").toString()).contains("DORMANT");
        assertThat(field(details, "mobileNumber").get("serializedName").asString()).isEqualTo("mobile_number");
        JsonNode home = null;
        for (JsonNode r : details.get("outgoing")) if ("homeAddress".equals(r.get("viaField").asString(null))) home = r;
        assertThat(home.get("resolved").asBoolean()).isTrue();
        assertThat(home.get("toObjectId").asString()).isEqualTo(objects.get("Address").get("id").asString());
        // Lineage: repository → commit → file → object, and the source.
        assertThat(details.at("/lineage/path").asString()).isEqualTo("src/main/java/com/acme/customer/dto/CustomerDetails.java");
        assertThat(details.at("/lineage/repositoryName").asString()).isEqualTo("customer-service-java");
        assertThat(details.get("definition").asString()).contains("public class CustomerDetails");
        JsonNode source = call("GET", "/api/intel/objects/" + objects.get("CustomerDetails").get("id").asString() + "/source", null, 200);
        assertThat(source.get("available").asBoolean()).isTrue();
        assertThat(source.get("content").asString()).contains("package com.acme.customer.dto;");
        // The account entity's association resolves both ways.
        JsonNode account = call("GET", "/api/intel/objects/" + objects.get("AccountEntity").get("id").asString(), null, 200);
        assertThat(account.get("outgoing").toString()).contains("REFERENCES", "CustomerEntity");

        // Files: the TypeScript file is listed as unsupported.
        JsonNode files = call("GET", "/api/intel/repositories/" + repo + "/files", null, 200);
        String ts = null;
        for (JsonNode f : files) if (f.get("path").asString().endsWith("customer.ts")) ts = f.get("status").asString();
        assertThat(ts).isEqualTo("UNSUPPORTED");
        String pom = null;
        for (JsonNode f : files) if (f.get("path").asString().equals("pom.xml")) pom = f.get("status").asString();
        assertThat(pom).isEqualTo("DETECTED");

        // A second full scan of unchanged files changes nothing.
        JsonNode again = scan(repo, "FULL");
        assertThat(again.get("objectsAdded").asInt() + again.get("objectsChanged").asInt() + again.get("objectsRemoved").asInt()
                + again.get("fieldsAdded").asInt() + again.get("fieldsChanged").asInt() + again.get("fieldsRemoved").asInt()).isZero();
        assertThat(call("GET", "/api/intel/scans/" + again.get("id").asString() + "/changes", null, 200)).isEmpty();
    }

    @Test
    void openApiJsonSchemaAndLegacyRepositories() throws Exception {
        String api = register("customer-profile-api", "LOCAL", EXAMPLES.resolve("customer-profile-api").toString());
        String crm = register("crm-schemas", "LOCAL", EXAMPLES.resolve("crm-schemas").toString());
        String legacy = register("legacy-mainframe", "LOCAL", EXAMPLES.resolve("legacy-mainframe").toString());
        assertThat(scan(api, "FULL").get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(scan(crm, "FULL").get("status").asString()).isEqualTo("SUCCEEDED");
        JsonNode legacyScan = scan(legacy, "FULL");

        Map<String, JsonNode> apiObjects = objects(api);
        assertThat(apiObjects.keySet()).contains("CustomerProfile", "PremiumProfile", "PostalAddress", "Segment", "CreateProfileRequest");
        JsonNode profile = call("GET", "/api/intel/objects/" + apiObjects.get("CustomerProfile").get("id").asString(), null, 200);
        assertThat(field(profile, "segment").get("normalizedType").asString()).isEqualTo("ENUM");
        assertThat(profile.get("facts").get("apiUsage").toString()).contains("GET /profiles/{custId} (response 200)");
        assertThat(profile.get("incoming").toString()).contains("INHERITS", "PremiumProfile");

        Map<String, JsonNode> crmObjects = objects(crm);
        JsonNode customer = call("GET", "/api/intel/objects/" + crmObjects.get("Customer").get("id").asString(), null, 200);
        JsonNode address = null;
        for (JsonNode r : customer.get("outgoing")) if ("address".equals(r.get("viaField").asString(null))) address = r;
        // "../common/address.schema.json" resolves to the Address schema in the other file.
        assertThat(address.get("toObjectId").asString()).isEqualTo(crmObjects.get("Address").get("id").asString());

        // Legacy: every technology detected, none claimed as read.
        assertThat(legacyScan.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(legacyScan.get("objectsFound").asInt()).isZero();
        assertThat(legacyScan.get("filesUnsupported").asInt()).isEqualTo(7);
        assertThat(legacyScan.at("/unsupported/technologies").toString())
                .contains("COBOL", "RPG", "IBM_I", "SQL", "XSD", "PROTOBUF", "KOTLIN");

        // Search, filters, sorting and pages.
        JsonNode page = call("GET", "/api/intel/objects?q=customer&size=2&sort=name&desc=true", null, 200);
        assertThat(page.get("total").asInt()).isGreaterThan(2);
        assertThat(page.get("items")).hasSize(2);
        JsonNode fields = call("GET", "/api/intel/fields?q=cust&type=STRING&size=100", null, 200);
        assertThat(fields.get("items").toString()).contains("custId", "customerIdentifier");
        for (JsonNode f : fields.get("items")) assertThat(f.get("normalizedType").asString()).isEqualTo("STRING");
        assertThat(call("GET", "/api/intel/objects?technology=JSON_SCHEMA", null, 200).get("total").asInt()).isEqualTo(3);
    }

    @Test
    void incrementalScansDetectChangesAndKeepHistory() throws Exception {
        Path copy = Files.createTempDirectory("intel-change");
        copyTree(EXAMPLES.resolve("customer-service-java"), copy);
        String repo = register("change-detection", "LOCAL", copy.toString());
        scan(repo, "FULL");
        String detailsId = objects(repo).get("CustomerDetails").get("id").asString();

        Path details = copy.resolve("src/main/java/com/acme/customer/dto/CustomerDetails.java");
        String text = Files.readString(details)
                .replace("@Size(max = 12)\n    @Pattern(regexp = \"[0-9]{12}\")\n    private String customerId;",
                        "@Size(max = 20)\n    private String customerId;")
                .replace("    @Past\n    private LocalDate dateOfBirth;\n", "    private String nationality;\n");
        Files.writeString(details, text);
        Files.delete(copy.resolve("src/main/java/com/acme/customer/dto/CreateCustomerRequest.java"));

        JsonNode inc = scan(repo, "INCREMENTAL");
        assertThat(inc.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(inc.get("filesUnchanged").asInt()).isPositive();
        assertThat(inc.get("fieldsChanged").asInt()).isEqualTo(1);
        assertThat(inc.get("fieldsAdded").asInt()).isEqualTo(1);
        assertThat(inc.get("objectsRemoved").asInt()).isEqualTo(1);
        JsonNode changes = call("GET", "/api/intel/scans/" + inc.get("id").asString() + "/changes", null, 200);
        assertThat(changes.toString()).contains("lengthMax 12 → 20", "CustomerDetails.dateOfBirth removed", "New field CustomerDetails.nationality",
                "CreateCustomerRequest is no longer defined");

        // The object keeps its identity and its history; removed things stay findable.
        JsonNode d = call("GET", "/api/intel/objects/" + detailsId, null, 200);
        assertThat(d.get("history").toString()).contains("lengthMax 12 → 20");
        assertThat(field(d, "dateOfBirth").get("removed").asBoolean()).isTrue();
        assertThat(objects(repo)).doesNotContainKey("CreateCustomerRequest");
        assertThat(call("GET", "/api/intel/objects?includeRemoved=true&q=CreateCustomerRequest&repositoryId=" + repo, null, 200)
                .get("total").asInt()).isEqualTo(1);

        // Scanning again without changes records nothing.
        JsonNode same = scan(repo, "INCREMENTAL");
        assertThat(call("GET", "/api/intel/scans/" + same.get("id").asString() + "/changes", null, 200)).isEmpty();
    }

    @Test
    void scansAGitRepositoryByUrlAndBranch(CapturedOutput output) throws Exception {
        Path origin = Files.createTempDirectory("intel-origin");
        copyTree(EXAMPLES.resolve("crm-schemas"), origin);
        String first;
        try (Git git = Git.init().setDirectory(origin.toFile()).setInitialBranch("main").call()) {
            git.add().addFilepattern(".").call();
            first = git.commit().setMessage("schemas").setAuthor("t", "t@example.com").setCommitter("t", "t@example.com").call().getName();
        }
        String repo = call("POST", "/api/intel/repositories", Map.of("name", "crm-git", "type", "GIT",
                "location", origin.toUri().toString(), "branch", "main"), 201).get("id").asString();
        created.add(repo);
        JsonNode s1 = scan(repo, "FULL");
        assertThat(s1.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(s1.get("commitId").asString()).isEqualTo(first);
        assertThat(objects(repo).keySet()).contains("Customer", "Address");

        Path address = origin.resolve("schemas/common/address.schema.json");
        Files.writeString(address, Files.readString(address).replace("\"maxLength\": 60", "\"maxLength\": 80"));
        String second;
        try (Git git = Git.open(origin.toFile())) {
            git.add().addFilepattern(".").call();
            second = git.commit().setMessage("longer city").setAuthor("t", "t@example.com").setCommitter("t", "t@example.com").call().getName();
        }
        JsonNode s2 = scan(repo, "INCREMENTAL");
        assertThat(s2.get("previousCommitId").asString()).isEqualTo(first);
        assertThat(s2.get("commitId").asString()).isEqualTo(second);
        assertThat(s2.get("fieldsChanged").asInt()).isEqualTo(1);
        JsonNode r = call("GET", "/api/intel/repositories/" + repo, null, 200);
        assertThat(r.get("lastCommitId").asString()).isEqualTo(second);
        assertThat(r.get("scanStatus").asString()).isEqualTo("SUCCEEDED");
    }

    @Test
    void logsEachStageOfAGitScanAndExplainsAFailure(CapturedOutput output) throws Exception {
        // The successful scan above, as the log tells it: settings, Git's steps, files, and the outcome.
        scansAGitRepositoryByUrlAndBranch(output);
        assertThat(output.getOut()).contains("Git: file:", "credentials: none (a public repository)", "Git clone: Receiving objects", "Git: cloned main at ",
                "Git: fetching main into the existing clone", "files to read, listed in", "linked names to objects", "objects and", "SUCCEEDED".toLowerCase());

        // A host that doesn't resolve: the log and the scan both say so, with what usually causes it.
        String repo = register("unreachable", "GIT", "https://specforge-test.invalid/acme/customer.git");
        JsonNode failed = scan(repo, "FULL");
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.toString()).contains("Likely cause", "doesn't resolve");
        assertThat(output.getOut()).contains("Git network: proxy", "specforge-test.invalid does not resolve", "Git: clone of https://specforge-test.invalid/acme/customer.git failed after");
    }

    @Test
    void refusesBadRegistrationsAndCanCancelAQueuedScan() throws Exception {
        assertThat(call("POST", "/api/intel/repositories", Map.of("name", "x", "type", "GIT", "location", "git@github.com:acme/x.git"), 400)
                .toString()).contains("SSH URLs");
        assertThat(call("POST", "/api/intel/repositories", Map.of("name", "x", "type", "GIT", "location", "https://u:secret@example.com/x.git"), 400)
                .toString()).contains("must not contain a password");
        assertThat(call("POST", "/api/intel/repositories", Map.of("name", "x", "type", "LOCAL", "location", "/no/such/folder"), 400)
                .toString()).contains("not a folder");
        assertThat(call("POST", "/api/intel/repositories", Map.of("name", "x", "type", "GIT", "location", "https://example.com/x.git",
                "credentialRef", "nope"), 400).toString()).contains("not a server secret");

        // A big repository keeps the one scan thread busy; a second scan waits in the queue and is cancelled there.
        Path big = Files.createTempDirectory("intel-big");
        for (int i = 0; i < 1500; i++) {
            Path f = big.resolve("src/main/java/com/acme/big/dto/Item" + i + "Dto.java");
            Files.createDirectories(f.getParent());
            Files.writeString(f, "package com.acme.big.dto;\npublic class Item" + i + "Dto { private String code" + i + "; private int qty; }\n");
        }
        String bigRepo = register("big", "LOCAL", big.toString());
        String small = register("small", "LOCAL", EXAMPLES.resolve("crm-schemas").toString());
        String bigScan = call("POST", "/api/intel/repositories/" + bigRepo + "/scans", Map.of("type", "FULL"), 202).get("id").asString();
        String smallScan = call("POST", "/api/intel/repositories/" + small + "/scans", Map.of("type", "FULL"), 202).get("id").asString();
        // One scan per repository at a time.
        call("POST", "/api/intel/repositories/" + small + "/scans", Map.of("type", "FULL"), 400);
        call("POST", "/api/intel/scans/" + smallScan + "/cancel", null, 200);
        assertThat(await(smallScan).get("status").asString()).isEqualTo("CANCELLED");
        JsonNode done = await(bigScan);
        assertThat(done.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(done.get("objectsFound").asInt()).isEqualTo(1500);
        call("POST", "/api/intel/scans/" + bigScan + "/cancel", null, 400);
        // Normal requests are answered while scans run.
        call("GET", "/api/projects", null, 200);
    }

    @Test
    void accessRules() {
        assertThat(AccessRules.need("GET", "/api/intel/objects").toString()).contains(Feature.INTEL_VIEW.name());
        assertThat(AccessRules.need("POST", "/api/intel/repositories").toString()).contains(Feature.REPOSITORY_MANAGE.name());
        assertThat(AccessRules.need("POST", "/api/intel/repositories/x/scans").toString()).contains(Feature.REPOSITORY_MANAGE.name());
        assertThat(AccessRules.need("POST", "/api/intel/scans/x/cancel").toString()).contains(Feature.REPOSITORY_MANAGE.name());
        assertThat(Feature.MAKER).contains(Feature.INTEL_VIEW).doesNotContain(Feature.REPOSITORY_MANAGE);
        assertThat(Feature.ADMIN).contains(Feature.INTEL_VIEW, Feature.REPOSITORY_MANAGE);
    }

    static void copyTree(Path from, Path to) throws Exception {
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path p : walk.toList()) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else Files.copy(p, t);
            }
        }
    }
}
