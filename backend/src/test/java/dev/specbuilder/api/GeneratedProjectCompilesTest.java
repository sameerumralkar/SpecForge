package dev.specbuilder.api;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Generates projects, unzips them and builds each with Maven ({@code mvn verify}): the generated code must
 * compile, pass its own tests and start (the application test is switched on, with no brokers running) with no
 * edits. Runs {@code mvn} from the PATH, or the command named by -Dcodegen.mvn. Needs
 * network access the first time (Maven downloads dependencies). Skip with -Dcodegen.compile.skip=true.
 */
@DisabledIfSystemProperty(named = "codegen.compile.skip", matches = "true")
class GeneratedProjectCompilesTest extends ApiTestSupport {

    @Test
    void theSampleCompiles() throws Exception {
        String p = sample();
        compile(p, "sample");
    }

    @Test
    void everyStyleProtocolAndRuleTypeCompiles() throws Exception {
        compile(kitchenSink(), "kitchen-sink");
    }

    /** The same project, with Java records as value classes, a VO suffix and a vo package. */
    @Test
    void everyStyleProtocolAndRuleTypeCompilesWithRecords() throws Exception {
        String p = kitchenSink();
        useRecords(p);
        String order = file(p, "/vo/OrderVO.java");
        assertThat(order).contains("package com.example.orders.vo;", "public record OrderVO(", "public OrderVO withStatus(");
        assertThat(file(p, "/web/OrdersController.java")).contains("import com.example.orders.vo.*;", "OrderVO");
        compile(p, "kitchen-sink-records");
    }

    /** Value classes as records, named OrderVO, in the vo package. */
    private void useRecords(String p) {
        JsonNode project = get("/api/projects/" + p).json();
        Map<String, Object> request = map("name", project.get("name").asString(), "basePackage", project.get("basePackage").asString(),
                "version", project.get("version").asString(), "defaultImplementationStyle", project.get("defaultImplementationStyle").asString(),
                "allowCircularReferences", project.get("allowCircularReferences").asBoolean(),
                "dtoSuffix", "VO", "dtoPackage", "vo", "dtoStyle", "RECORD");
        put("/api/projects/" + p, request).expect(200);
    }

    /** The content of the generated file whose path ends with {@code suffix}. */
    private String file(String p, String suffix) {
        for (JsonNode f : get("/api/projects/" + p + "/code").json().get("files")) {
            if (f.get("path").asString().endsWith(suffix)) return f.get("content").asString();
        }
        throw new AssertionError("no generated file ending with " + suffix);
    }

    private String kitchenSink() {
        String p = sample();
        String base = "/api/projects/" + p;
        Map<String, String> payloads = ids(get(base + "/payloads").json());
        Map<String, String> endpoints = ids(get(base + "/endpoints").json());

        // REST endpoint as a Camel route, with more rule types.
        String routed = duplicate(p, endpoints.get("createOrder"), e -> e.put("implementationStyle", "PROCESSING_ROUTE"));
        addRule(p, routed, "SPLIT_AGGREGATE", "Collect items", null, map("collectionField", "items", "parallel", true));
        addRule(p, routed, "SPLIT_AGGREGATE", "Count items", null, map("collectionField", "items", "aggregation", "COUNT"));
        addRule(p, routed, "SPLIT_AGGREGATE", "Total price", null, map("collectionField", "items", "aggregation", "SUM", "sumField", "unitPrice"));
        addRule(p, routed, "ENRICH", "Notify audit", "status == 'PENDING'", map("serviceName", "audit-service", "httpMethod", "POST", "url", "/audit"));
        addRule(p, routed, "CONDITIONAL_ROUTE", "Big orders", "sum(items[].quantity) > 0", map("branches",
                List.of(map("name", "bigOrder", "condition", "total > 1000 and not isEmpty(items)", "description", "flag it"))));
        addRule(p, routed, "ERROR_HANDLING", "Default on failure", null, map("on", List.of("PERSISTENCE"),
                "fallback", map("type", "DEFAULT_RESPONSE")));

        // The same rules in implementation-class style.
        String impl = endpoints.get("createOrder");
        addRule(p, impl, "SPLIT_AGGREGATE", "Total price", null, map("collectionField", "items", "aggregation", "SUM", "sumField", "unitPrice"));
        addRule(p, impl, "SPLIT_AGGREGATE", "Each item", null, map("collectionField", "items", "aggregation", "NONE"));
        addRule(p, impl, "CONDITIONAL_ROUTE", "Big orders", "sum(items[].quantity) > 0", map("branches",
                List.of(map("name", "bigOrder", "condition", "total > 1000"), map("name", "smallOrder", "condition", "total <= 10"))));
        addRule(p, impl, "VALIDATE", "Custom check", null, map("checks", List.of(
                map("field", "status", "kind", "CUSTOM", "value", "oneOf(status, 'PENDING', 'PAID')"),
                map("field", "items[].sku", "kind", "MAX_LENGTH", "value", "20"))));
        addRule(p, impl, "ERROR_HANDLING", "Whole chain", null, map("on", List.of("ANY"),
                "retry", map("maxAttempts", 2), "fallback", map("type", "DEFAULT_RESPONSE")));

        // Async receive as an implementation class on JMS, and as a route on AMQP.
        duplicate(p, endpoints.get("handlePaymentCompleted"), e -> {
            e.put("implementationStyle", "IMPLEMENTATION_CLASS");
            e.put("protocol", "JMS");
            e.put("channel", "payments.jms");
        });
        duplicate(p, endpoints.get("handlePaymentCompleted"), e -> {
            e.put("protocol", "AMQP");
            e.put("channel", "payments.amqp");
        });
        // Async send as a route (Camel gateway) on JMS.
        String routedSend = duplicate(p, endpoints.get("orderCreated"), e -> {
            e.put("implementationStyle", "PROCESSING_ROUTE");
            e.put("protocol", "JMS");
        });
        addRule(p, routedSend, "VALIDATE", "Check event", null, map("checks", List.of(map("field", "orderId", "kind", "REQUIRED"))));

        // Deletes, in both styles.
        String delete = post(base + "/endpoints", map("kind", "REST", "name", "deleteOrder", "httpMethod", "DELETE",
                "path", "/orders/{orderId}", "tags", List.of("Orders"),
                "parameters", List.of(param("orderId", "PATH", "UUID")),
                "responses", List.of(map("statusCode", "204")))).expect(201).id();
        addRule(p, delete, "PERSIST", "Delete order", null, map("entityName", "OrderEntity", "operation", "DELETE", "idField", "orderId"));
        duplicate(p, delete, e -> e.put("implementationStyle", "PROCESSING_ROUTE"));

        for (JsonNode e : get(base + "/endpoints").json()) {
            JsonNode chain = get(base + "/endpoints/" + e.get("id").asString() + "/rules").json();
            assertThat(chain.get("warnings").size()).as(e.get("name") + " warnings: " + chain.get("warnings")).isZero();
        }
        assertThat(payloads).containsKey("Order");
        return p;
    }

    /**
     * The SGQR example: a FIND_BY_ID into a field, plusSeconds, the two QR types, balance and limit checks
     * in an implementation class, and a Camel route.
     */
    @Test
    void theSgqrExampleCompiles() throws Exception {
        String example = Files.readString(Path.of("../examples/sgqr-paynow-payments.specbuilder.json"));
        Response imported = post("/api/projects/import", JSON.readTree(example)).expect(201);
        String p = imported.json().at("/project/id").asString();
        track(p);
        assertThat(imported.json().get("warnings").size()).isZero();
        for (JsonNode e : get("/api/projects/" + p + "/endpoints").json()) {
            JsonNode chain = get("/api/projects/" + p + "/endpoints/" + e.get("id").asString() + "/rules").json();
            assertThat(chain.get("warnings").size()).as(e.get("name") + " warnings: " + chain.get("warnings")).isZero();
        }
        JsonNode code = get("/api/projects/" + p + "/code").json();
        String service = null;
        String request = null;
        String catalog = null;
        for (JsonNode f : code.get("files")) {
            if (f.get("path").asString().endsWith("/service/PaymentsServiceImpl.java")) service = f.get("content").asString();
            if (f.get("path").asString().endsWith("/error/ErrorCatalog.java")) catalog = f.get("content").asString();
            if (f.get("path").asString().endsWith("/dto/PaymentRequest.java")) request = f.get("content").asString();
        }
        // Restructured around inventory objects: Money{value, currency} and Payer{accountId, name}.
        assertThat(request).contains("private Money amount;", "private Payer payer;").doesNotContain("payerAccountId");
        assertThat(get("/api/projects/" + p + "/payloads?role=OBJECT").json().toString()).contains("\"Money\"", "\"Payer\"", "\"Merchant\"");
        assertThat(service)
                .contains("QrCode loaded = qrCodeEntityStore.findById(", "current.setQr(loaded);")
                .contains("throw new RuleViolationException(422, \"SGQR-2011\", \"This QR has expired\");")
                .contains("throw new RuleViolationException(422, \"SGQR-3003\", \"Insufficient funds\");")
                .contains("getAvailableBalance()).map($v -> $v.getValue())");
        // Error codes: a check's own message wins over the code's; without one, the field's code gives the message.
        assertThat(service)
                .contains("throw new RuleViolationException(400, \"SGQR-1005\", \"Not a valid account number\");")
                .contains("throw new RuleViolationException(400, \"SGQR-1003\", \"The amount must be from 0.01 to 999,999.99\");")
                .contains("throw new RuleViolationException(503, \"SGQR-5002\", \"Cannot check your balance right now, please try again\");")
                .contains("Fails with SGQR-4001.");
        assertThat(catalog).contains("SGQR_1003(\"SGQR-1003\", 400, \"The amount must be from 0.01 to 999,999.99\")",
                "SGQR_6004(\"SGQR-6004\", 500,");
        assertThat(get("/api/projects/" + p + "/error-codes").json().size()).isEqualTo(35);
        compile(p, "sgqr");
    }

    /**
     * Error code nomenclature (Application code + Repository + Error code): the SGQR example with its APIs in an
     * application and repository that have error code prefixes, and fields whose basic rules have their own codes, in
     * both implementation styles. The annotations carry the field rules' codes; failures answer with the full code.
     */
    @Test
    void errorCodesNamedByApplicationAndRepositoryCompile() throws Exception {
        String tag = Long.toString(System.nanoTime(), 36).toUpperCase().replaceAll("[^A-Z]", "X");
        String app = "Payments " + tag, repo = "payments/sgqr-" + tag.toLowerCase();
        String appPrefix = "P" + tag.substring(0, Math.min(5, tag.length())), repoPrefix = "Q" + tag.substring(0, Math.min(5, tag.length()));
        post("/api/reference-data/application", map("code", app, "errorPrefix", appPrefix)).expect(201);
        post("/api/reference-data/repositories", map("code", repo, "application", app, "errorPrefix", repoPrefix)).expect(201);
        ObjectNode example = (ObjectNode) JSON.readTree(Files.readString(Path.of("../examples/sgqr-paynow-payments.specbuilder.json")));
        for (JsonNode e : example.get("endpoints")) {
            ((ObjectNode) e).put("application", app);
            ((ObjectNode) e).put("repository", repo);
            if (e.get("name").asString().equals("createQrCode")) ((ObjectNode) e).put("implementationStyle", "PROCESSING_ROUTE");
        }
        Map<String, Map<String, Map<String, String>>> codes = Map.of(
                "CreateQrCodeRequest", Map.of("merchantId", Map.of("REQUIRED", "SGQR-1000")),
                "Merchant", Map.of("name", Map.of("MAX_LENGTH", "SGQR-1004"), "merchantId", Map.of("REQUIRED", "SGQR-1001")),
                "PaymentRequest", Map.of("qrId", Map.of("REQUIRED", "SGQR-1002")));
        for (JsonNode pl : example.get("payloads")) {
            Map<String, Map<String, String>> byField = codes.get(pl.get("name").asString());
            if (byField == null) continue;
            for (JsonNode f : pl.get("fields")) {
                Map<String, String> c = byField.get(f.get("name").asString());
                if (c != null) ((ObjectNode) f).set("constraintErrorCodes", JSON.valueToTree(c));
            }
        }
        // Text in other languages: a code's message, a check's message, a field's label.
        for (JsonNode c : example.get("errorCodes")) {
            if (c.get("code").asString().equals("SGQR-2011")) {
                ((ObjectNode) c).set("translations", JSON.valueToTree(Map.of("th", Map.of("message", "QR นี้หมดอายุแล้ว"),
                        "zh_cn", Map.of("message", "此二维码已过期"))));
            }
        }
        for (JsonNode e : example.get("endpoints")) {
            for (JsonNode r : e.get("rules")) {
                if (!r.get("type").asString().equals("VALIDATE")) continue;
                for (JsonNode c : r.at("/config/checks")) {
                    if ("This QR has expired".equals(c.path("message").asString(null))) {
                        ((ObjectNode) c).set("messages", JSON.valueToTree(Map.of("vi", "Mã QR này đã hết hạn")));
                    }
                }
            }
        }
        for (JsonNode pl : example.get("payloads")) {
            if (!pl.get("name").asString().equals("Merchant")) continue;
            for (JsonNode f : pl.get("fields")) {
                if (f.get("name").asString().equals("name")) {
                    ((ObjectNode) f).put("label", "Merchant name");
                    ((ObjectNode) f).set("translations", JSON.valueToTree(Map.of("ms", Map.of("label", "Nama peniaga"))));
                }
            }
        }
        Response imported = post("/api/projects/import", example).expect(201);
        String p = imported.json().at("/project/id").asString();
        track(p);
        String full = appPrefix + "-" + repoPrefix + "-";
        assertThat(file(p, "/error/ErrorCatalog.java")).contains("SGQR_2011(\"SGQR-2011\", 422, \"This QR has expired\", java.util.Map.of(\"th\", ",
                "\"zh-CN\", ");
        assertThat(file(p, "/error/ApiExceptionHandler.java")).contains("e.getMessage(LocaleContextHolder.getLocale())");
        assertThat(file(p, "/service/PaymentsServiceImpl.java")).contains("\"This QR has expired\", java.util.Map.of(\"vi\", ");
        assertThat(file(p, "/dto/CreateQrCodeRequest.java")).contains("@NotNull(message = \"SGQR-1000\")");
        assertThat(file(p, "/dto/Merchant.java")).contains("@Size(max = 25, message = \"SGQR-1004\")");
        assertThat(file(p, "/error/ErrorCatalog.java")).contains("public static java.util.Optional<ErrorCatalog> find(String code)");
        assertThat(file(p, "/service/PaymentsServiceImpl.java"))
                .contains("throw $code.get().violationFor(\"" + appPrefix + "-" + repoPrefix + "\");")
                .contains("\"" + full + "SGQR-2011\"");
        String spec = get("/api/projects/" + p + "/specs").json().toString();
        assertThat(spec).contains(full + "SGQR-1002", "baseCode", "x-validation-errors", "title: Merchant name", "x-translations",
                "Nama peniaga", "en: This QR has expired");
        compile(p, "error-nomenclature");
    }

    /** The SGQR example with record value classes: steps that store into a field make a changed copy. */
    @Test
    void theSgqrExampleCompilesWithRecords() throws Exception {
        String example = Files.readString(Path.of("../examples/sgqr-paynow-payments.specbuilder.json"));
        String p = post("/api/projects/import", JSON.readTree(example)).expect(201).json().at("/project/id").asString();
        track(p);
        useRecords(p);
        assertThat(file(p, "/vo/PaymentRequestVO.java")).contains("public record PaymentRequestVO(", "MoneyVO amount", "PayerVO payer",
                "public PaymentRequestVO withAmount(MoneyVO amount)");
        assertThat(file(p, "/service/PaymentsServiceImpl.java"))
                .contains("QrCodeVO loaded = qrCodeEntityStore.findById(", "current = current.withQr(loaded);")
                .contains("availableBalance()).map($v -> $v.value())")
                .doesNotContain("current.setQr(", "getAvailableBalance()");
        assertThat(file(p, "/persistence/QrCodeEntityStore.java")).contains("return new QrCodeVO(entity.");
        compile(p, "sgqr-records");
    }

    /** The SGQR example with a database design (Oracle): designed tables and columns, Flyway, the Oracle driver. */
    @Test
    void theSgqrExampleWithADatabaseDesignCompiles() throws Exception {
        String example = Files.readString(Path.of("../examples/sgqr-paynow-payments.specbuilder.json"));
        String p = post("/api/projects/import", JSON.readTree(example)).expect(201).json().at("/project/id").asString();
        track(p);
        post("/api/projects/" + p + "/database/from-objects", map()).expect(201);
        put("/api/projects/" + p + "/database/dialect", map("dialect", "ORACLE")).expect(200);
        assertThat(file(p, "/persistence/QrCodeEntity.java")).contains("@jakarta.persistence.Table(name = \"qr_code\")");
        compile(p, "sgqr-oracle");
    }

    // ------------------------------------------------------------------ helpers

    private String sample() {
        String id = post("/api/projects/samples/order-service", null).expect(201).id();
        track(id);
        return id;
    }

    private static Map<String, String> ids(JsonNode list) {
        Map<String, String> ids = new java.util.HashMap<>();
        list.forEach(n -> ids.put(n.get("name").asString(), n.get("id").asString()));
        return ids;
    }

    /** Duplicates an endpoint, applies changes to the copy and saves it. Returns the copy's id. */
    private String duplicate(String p, String endpointId, java.util.function.Consumer<ObjectNode> change) {
        String base = "/api/projects/" + p + "/endpoints/";
        JsonNode copy = post(base + endpointId + "/duplicate", null).expect(201).json();
        ObjectNode body = (ObjectNode) copy;
        change.accept(body);
        put(base + copy.get("id").asString(), body).expect(200);
        return copy.get("id").asString();
    }

    private void addRule(String p, String endpointId, String type, String name, String condition, Object config) {
        Map<String, Object> rule = rule(type, name, config);
        rule.put("condition", condition);
        post("/api/projects/" + p + "/endpoints/" + endpointId + "/rules", rule).expect(201);
    }

    /**
     * Every library of the catalogue, and an enrich step linked to a POST API, sending a request object built from the
     * current one; then the bundle of that endpoint alone.
     */
    @Test
    void librariesALinkedApiAndAnEndpointBundleCompile() throws Exception {
        String p = sample();
        String base = "/api/projects/" + p;
        put(base + "/code-libraries", map("libraries", List.of("cache", "json-path", "mapstruct", "resilience4j", "actuator", "openapi-ui",
                "org.apache.commons:commons-lang3:3.17.0"))).expect(200);
        Map<String, String> payloads = ids(get(base + "/payloads").json());
        String lookup = payload(p, "CustomerLookup", field("customerId", "UUID", "required", true), field("status", "STRING"));
        String api = post(base + "/endpoints", rest("lookupCustomer", "POST", "/customers/lookup", lookup, payloads.get("Customer")))
                .expect(201).id();
        String createOrder = ids(get(base + "/endpoints").json()).get("createOrder");
        String rules = base + "/endpoints/" + createOrder + "/rules";
        for (JsonNode r : get(rules).json().get("rules")) {
            if (r.get("type").asString().equals("ENRICH")) {
                put(rules + "/" + r.get("id").asString(), map("type", "ENRICH", "name", r.get("name").asString(), "config",
                        map("serviceName", "customer-service", "endpointId", api, "targetField", "customer", "timeoutMs", 2000))).expect(200);
            }
        }
        compile(p, "libraries");
        compileZip("/api/projects/" + p + "/generate/endpoints/" + createOrder + "/bundle.zip", "bundle", "code/");
    }

    private void compile(String projectId, String label) throws Exception {
        compileZip("/api/projects/" + projectId + "/generate/code.zip", label, "");
    }

    /** Builds the Maven project in the zip at {@code url}; {@code under}: the folder holding it, e.g. "code/" ("" for the top). */
    private void compileZip(String url, String label, String under) throws Exception {
        MvcResult result = mvc.perform(MockMvcRequestBuilders.get(url)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        Path dir = Files.createTempDirectory("codegen-" + label);
        Path zip = dir.resolve("code.zip");
        Files.write(zip, result.getResponse().getContentAsByteArray());
        Path project = under.isEmpty() ? unzip(zip, dir) : onlyFolder(extract(zip, dir).resolve(under));
        assertNoUnusedImports(project);
        enableApplicationTest(project);

        Process mvn = new ProcessBuilder(System.getProperty("codegen.mvn", "mvn"), "-q", "-B", "-ntp", "verify")
                .directory(project.toFile())
                .redirectErrorStream(true)
                .redirectOutput(dir.resolve("build.log").toFile())
                .start();
        boolean finished = mvn.waitFor(15, TimeUnit.MINUTES);
        String log = Files.readString(dir.resolve("build.log"), StandardCharsets.UTF_8);
        assertThat(finished).as("Maven did not finish in time").isTrue();
        assertThat(mvn.exitValue()).as("generated project (" + project + ") failed to build, test or start:\n" + tail(log)).isZero();
    }

    /** Every single-class import of every generated Java file is used: its simple name appears in the file. */
    private static void assertNoUnusedImports(Path project) throws IOException {
        java.util.regex.Pattern single = java.util.regex.Pattern.compile("(?m)^import\\s+(?:static\\s+)?[\\w.]*\\.(\\w+)\\s*;\\s*$");
        List<String> unused = new java.util.ArrayList<>();
        try (var files = Files.walk(project.resolve("src"))) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                String source = Files.readString(f);
                String body = source.replaceAll("(?m)^import\\s.*$", "");
                var imports = single.matcher(source);
                while (imports.find()) {
                    if (!java.util.regex.Pattern.compile("\\b" + imports.group(1) + "\\b").matcher(body).find()) {
                        unused.add(project.relativize(f) + ": " + imports.group().trim());
                    }
                }
            }
        }
        assertThat(unused).as("unused imports in the generated code").isEmpty();
    }

    /** Switches on the generated test that starts the whole application: it must start even with no brokers running. */
    private static void enableApplicationTest(Path project) throws IOException {
        try (var files = Files.walk(project.resolve("src/test/java"))) {
            Path test = files.filter(f -> f.toString().endsWith("Tests.java")).findFirst()
                    .orElseThrow(() -> new AssertionError("no application test is generated"));
            String source = Files.readString(test);
            assertThat(source).contains("@SpringBootTest");
            Files.writeString(test, source.replaceAll("(?m)^@Disabled\\(.*\\)\\R", ""));
        }
    }

    private static Path onlyFolder(Path parent) throws IOException {
        try (var children = Files.list(parent)) {
            List<Path> folders = children.filter(Files::isDirectory).toList();
            assertThat(folders).as("one project folder in " + parent).hasSize(1);
            return folders.getFirst();
        }
    }

    /** Unzips, keeping the executable bit; returns the single top folder, which must hold the Maven project. */
    private static Path unzip(Path zip, Path into) throws IOException {
        extract(zip, into);
        Path top = onlyFolder(into);
        assertThat(new File(top.toFile(), "pom.xml")).as("the project has a pom.xml").exists();
        assertThat(new File(top.toFile(), "mvnw")).as("no Maven wrapper is generated").doesNotExist();
        return top;
    }

    /** Unzips everything into {@code into}, keeping the executable bit; returns {@code into}. */
    private static Path extract(Path zip, Path into) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(zip);
             ZipFile file = ZipFile.builder().setSeekableByteChannel(channel).get()) {
            Enumeration<ZipArchiveEntry> entries = file.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                Path target = into.resolve(entry.getName()).normalize();
                assertThat(target.startsWith(into)).as("zip entry stays inside the folder").isTrue();
                Files.createDirectories(target.getParent());
                try (InputStream in = file.getInputStream(entry)) {
                    Files.copy(in, target);
                }
                if ((entry.getUnixMode() & 0100) != 0) {
                    Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rwxr-xr-x"));
                }
            }
        }
        return into;
    }

    private static String tail(String log) {
        List<String> lines = log.lines().toList();
        return String.join("\n", lines.subList(Math.max(0, lines.size() - 60), lines.size()));
    }
}
