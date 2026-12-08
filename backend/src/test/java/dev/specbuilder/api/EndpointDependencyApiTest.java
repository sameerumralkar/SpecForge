package dev.specbuilder.api;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;

import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** An endpoint's dependencies, its bundle, enrich steps linked to an API, and the libraries of the generated code. */
class EndpointDependencyApiTest extends ApiTestSupport {

    private String sample() {
        String id = post("/api/projects/samples/order-service", null).expect(201).id();
        track(id);
        return id;
    }

    private Map<String, String> ids(String url) {
        Map<String, String> ids = new HashMap<>();
        get(url).json().forEach(n -> ids.put(n.get("name").asString(), n.get("id").asString()));
        return ids;
    }

    @Test
    void listsWhatAnEndpointDependsOn() {
        String p = sample();
        String createOrder = ids("/api/projects/" + p + "/endpoints").get("createOrder");
        JsonNode d = get("/api/projects/" + p + "/endpoints/" + createOrder + "/dependencies").expect(200).json();

        Map<String, List<String>> objects = new HashMap<>();
        d.get("objects").forEach(o -> objects.put(o.get("name").asString(), texts(o.get("usedAs"), null)));
        assertThat(objects).containsKeys("CreateOrderRequest", "Order", "OrderItem", "Address", "Customer", "OrderCreatedEvent");
        assertThat(objects.get("CreateOrderRequest")).contains("request body");
        assertThat(objects.get("OrderItem")).contains("inside CreateOrderRequest (items)");
        assertThat(objects.get("Customer")).anyMatch(u -> u.contains("answer of customer-service"));

        JsonNode service = d.get("services").get(0);
        assertThat(service.get("serviceName").asString()).isEqualTo("customer-service");
        assertThat(service.get("url").asString()).isEqualTo("/customers/{customerId}");
        assertThat(service.get("responseObject").asString()).isEqualTo("Customer");
        assertThat(service.get("clientClass").asString()).isEqualTo("CustomerServiceClient");

        assertThat(texts(d.get("errorCodes"), "code")).contains("ORD-021");
        assertThat(texts(d.get("libraries"), "coordinates")).contains("org.springframework.boot:spring-boot-starter-validation",
                "org.springframework.boot:spring-boot-starter-data-jpa", "org.springframework.boot:spring-boot-starter-kafka");
        assertThat(d.get("codeReady").asBoolean()).isTrue();
    }

    @Test
    void addsTheErrorResponsesItsErrorCodesNeed() {
        String p = sample();
        String createOrder = ids("/api/projects/" + p + "/endpoints").get("createOrder");
        String base = "/api/projects/" + p + "/endpoints/" + createOrder;
        List<String> missing = texts(get(base + "/dependencies").json().get("missingErrorStatuses"), null);
        assertThat(missing).isNotEmpty();
        assertThat(get(base + "/dependencies").json().get("issues").toString()).contains("error-responses");

        JsonNode added = post(base + "/dependencies/error-responses", null).expect(200).json().get("added");
        assertThat(texts(added, null)).isEqualTo(missing);
        assertThat(texts(get(base).json().get("responses"), "statusCode")).containsAll(missing);
        assertThat(get(base + "/dependencies").json().get("missingErrorStatuses")).isEmpty();
    }

    @Test
    void anEnrichStepLinkedToAnApiUsesItsPathAndObjects() {
        String p = sample();
        Map<String, String> payloads = ids("/api/projects/" + p + "/payloads");
        String lookup = payload(p, "CustomerLookup", field("customerId", "UUID", "required", true), field("status", "STRING"));
        String api = post("/api/projects/" + p + "/endpoints",
                rest("lookupCustomer", "POST", "/customers/lookup", lookup, payloads.get("Customer"))).expect(201).id();
        String createOrder = ids("/api/projects/" + p + "/endpoints").get("createOrder");
        String rules = "/api/projects/" + p + "/endpoints/" + createOrder + "/rules";
        JsonNode enrich = null;
        for (JsonNode r : get(rules).json().get("rules")) if (r.get("type").asString().equals("ENRICH")) enrich = r;

        // The URL may be left out once an API is chosen; an unknown API is refused.
        Map<String, Object> config = map("serviceName", "customer-service", "endpointId", api, "targetField", "customer", "timeoutMs", 2000);
        put(rules + "/" + enrich.get("id").asString(), rule("ENRICH", "Enrich customer", config)).expect(200);
        Map<String, Object> bad = new HashMap<>(config);
        bad.put("endpointId", createOrder);
        assertThat(put(rules + "/" + enrich.get("id").asString(), rule("ENRICH", "Enrich customer", bad)).expect(400)
                .errorsFor("config.endpointId")).containsExactly("an endpoint cannot call itself");
        Map<String, Object> none = new HashMap<>(config);
        none.remove("endpointId");
        assertThat(put(rules + "/" + enrich.get("id").asString(), rule("ENRICH", "Enrich customer", none)).expect(400)
                .errorFields()).contains("config.url");

        JsonNode service = get("/api/projects/" + p + "/endpoints/" + createOrder + "/dependencies").json().get("services").get(0);
        assertThat(service.get("endpointName").asString()).isEqualTo("lookupCustomer");
        assertThat(service.get("httpMethod").asString()).isEqualTo("POST");
        assertThat(service.get("url").asString()).isEqualTo("/customers/lookup");
        assertThat(service.get("requestObject").asString()).isEqualTo("CustomerLookup");
        assertThat(service.get("responseObject").asString()).isEqualTo("Customer");

        // The client sends a CustomerLookup built from the Order, and reads a Customer.
        String client = file(p, "/client/CustomerServiceClient.java");
        assertThat(client).contains("public Customer createOrderEnrichCustomer(CustomerLookup body)", "HttpMethod.POST",
                "\"/customers/lookup\"");
        String mapper = file(p, "/mapper/DtoMapper.java");
        assertThat(mapper).contains("CustomerLookup orderToCustomerLookup(Order source)");

        // A change to the API follows into the step; deleting it leaves a clear error.
        Map<String, Object> moved = rest("lookupCustomer", "POST", "/v2/customers/lookup", lookup, payloads.get("Customer"));
        put("/api/projects/" + p + "/endpoints/" + api, moved).expect(200);
        assertThat(file(p, "/client/CustomerServiceClient.java")).contains("\"/v2/customers/lookup\"");

        // Export and import keep the link, by name.
        JsonNode export = get("/api/projects/" + p + "/export").json();
        assertThat(export.toString()).contains("\"endpoint\":\"lookupCustomer\"").doesNotContain("\"endpointId\"");
        String copy = post("/api/projects/import", export).expect(201).json().get("project").get("id").asString();
        track(copy);
        String copyApi = ids("/api/projects/" + copy + "/endpoints").get("lookupCustomer");
        String copyCreate = ids("/api/projects/" + copy + "/endpoints").get("createOrder");
        JsonNode copyService = get("/api/projects/" + copy + "/endpoints/" + copyCreate + "/dependencies").json().get("services").get(0);
        assertThat(copyService.get("endpointId").asString()).isEqualTo(copyApi);

        delete("/api/projects/" + p + "/endpoints/" + api).expect(204);
        JsonNode after = get("/api/projects/" + p + "/endpoints/" + createOrder + "/dependencies").json();
        assertThat(after.get("codeReady").asBoolean()).isFalse();
        assertThat(after.get("issues").toString()).contains("calls an API that no longer exists");
    }

    @Test
    void librariesAreAddedToTheGeneratedCode() {
        String p = sample();
        String url = "/api/projects/" + p + "/code-libraries";
        JsonNode view = get(url).expect(200).json();
        assertThat(texts(view.get("catalog"), "key")).contains("cache", "actuator", "openapi-ui", "json-path", "mapstruct", "resilience4j");
        assertThat(view.get("chosen")).isEmpty();

        assertThat(put(url, map("libraries", List.of("cache", "nope", "bad coordinates:x y"))).expect(400).errorFields())
                .containsExactly("libraries[1]", "libraries[2]");

        JsonNode saved = put(url, map("libraries", List.of("Cache", "actuator", "openapi-ui", "org.apache.commons:commons-lang3:3.17.0",
                "org.springframework.boot:spring-boot-starter-validation", "cache"))).expect(200).json();
        assertThat(texts(saved.get("chosen"), null)).containsExactly("cache", "actuator", "openapi-ui",
                "org.apache.commons:commons-lang3:3.17.0", "org.springframework.boot:spring-boot-starter-validation");
        assertThat(texts(saved.get("required"), "coordinates")).contains("org.apache.commons:commons-lang3:3.17.0",
                "com.github.ben-manes.caffeine:caffeine");

        String pom = file(p, "pom.xml");
        assertThat(pom).contains("<artifactId>spring-boot-starter-cache</artifactId>", "<artifactId>caffeine</artifactId>",
                "<artifactId>spring-boot-starter-actuator</artifactId>", "<springdoc.version>",
                "<artifactId>commons-lang3</artifactId>", "<version>3.17.0</version>");
        // Validation was already there: it is not added twice.
        assertThat(pom.split("spring-boot-starter-validation", -1)).hasSize(2);
        assertThat(file(p, "Application.java")).contains("@EnableCaching");
        assertThat(file(p, "/client/CustomerServiceClient.java")).contains("@Cacheable(cacheNames = \"customer-service.createOrderEnrichCustomer\")");
        assertThat(file(p, "application.yml")).contains("caffeine:", "include: health,info", "swagger-ui:");

        // Export and import keep them.
        JsonNode export = get("/api/projects/" + p + "/export").json();
        assertThat(texts(export.at("/project/libraries"), null)).contains("cache");
        String copy = post("/api/projects/import", export).expect(201).json().get("project").get("id").asString();
        track(copy);
        assertThat(texts(get("/api/projects/" + copy + "/code-libraries").json().get("chosen"), null)).contains("cache", "actuator");
    }

    @Test
    void theBundleHoldsTheSpecSchemasDependenciesAndCode() throws Exception {
        String p = sample();
        String createOrder = ids("/api/projects/" + p + "/endpoints").get("createOrder");
        Map<String, String> files = unzip("/api/projects/" + p + "/generate/endpoints/" + createOrder + "/bundle.zip");
        assertThat(files).containsKeys("README.md", "dependencies.json", "spec/openapi.yaml", "spec/openapi.json",
                "schemas/CreateOrderRequest.schema.json", "schemas/OrderItem.schema.json");
        // Each schema is complete on its own.
        assertThat(files.get("schemas/CreateOrderRequest.schema.json")).contains("\"$defs\"", "\"OrderItem\"", "\"Address\"")
                .doesNotContain("#/components/");
        // The spec has this endpoint only.
        assertThat(files.get("spec/openapi.yaml")).contains("/orders:").doesNotContain("/orders/{orderId}");
        String pom = files.keySet().stream().filter(k -> k.startsWith("code/") && k.endsWith("/pom.xml")).findFirst().orElseThrow();
        assertThat(pom).isEqualTo("code/order-service-createorder/pom.xml");
        assertThat(files.keySet()).anyMatch(k -> k.endsWith("/client/CustomerServiceClient.java"));
        assertThat(files.keySet()).noneMatch(k -> k.contains("PaymentCompleted"));
        assertThat(files.get("README.md")).contains("# createOrder", "customer-service", "## Libraries");

        Map<String, String> noCode = unzip("/api/projects/" + p + "/generate/endpoints/" + createOrder + "/bundle.zip?code=false");
        assertThat(noCode.keySet()).noneMatch(k -> k.startsWith("code/"));
    }

    private Map<String, String> unzip(String url) throws Exception {
        MvcResult result = mvc.perform(MockMvcRequestBuilders.get(url)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Content-Disposition")).contains("-bundle.zip");
        Path zip = Files.createTempFile("bundle", ".zip");
        Files.write(zip, result.getResponse().getContentAsByteArray());
        Map<String, String> files = new HashMap<>();
        try (SeekableByteChannel channel = Files.newByteChannel(zip);
             ZipFile z = ZipFile.builder().setSeekableByteChannel(channel).get()) {
            Enumeration<ZipArchiveEntry> entries = z.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry e = entries.nextElement();
                files.put(e.getName(), new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8));
            }
        } finally {
            Files.deleteIfExists(zip);
        }
        return files;
    }

    /** The content of the generated file whose path ends with {@code suffix}. */
    private String file(String p, String suffix) {
        List<String> paths = new ArrayList<>();
        for (JsonNode f : get("/api/projects/" + p + "/code").json().get("files")) {
            paths.add(f.get("path").asString());
            if (f.get("path").asString().endsWith(suffix)) return f.get("content").asString();
        }
        throw new AssertionError("no generated file ending with " + suffix + " in " + paths);
    }
}
