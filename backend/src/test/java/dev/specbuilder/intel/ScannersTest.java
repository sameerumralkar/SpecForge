package dev.specbuilder.intel;

import dev.specbuilder.intel.scan.*;
import dev.specbuilder.intel.scan.Extraction.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The scanners on the test repositories in examples/repositories. */
class ScannersTest {

    static final Path REPOS = Path.of("../examples/repositories");

    static SourceFile file(String repo, String path) throws Exception {
        String content = Files.readString(REPOS.resolve(repo).resolve(path));
        return new SourceFile(path, content, TechnologyDetector.detect(path, content.substring(0, Math.min(8192, content.length()))));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static List<ExtractedObject> objects(RepositoryScanner scanner, SourceFile f) throws Exception {
        RepositoryScanner.Discovery d = scanner.discover(f);
        return scanner.extractObjects(d);
    }

    static ExtractedObject named(List<ExtractedObject> objects, String name) {
        return objects.stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    static ExtractedField field(ExtractedObject o, String name) {
        return o.fields().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    @Test
    void detectsEveryTechnologyAndMixedRepositories() throws Exception {
        assertThat(file("customer-service-java", "pom.xml").technologies()).contains(Technology.MAVEN, Technology.SPRING_BOOT);
        assertThat(file("customer-service-java", "src/main/java/com/acme/customer/web/CustomerController.java").technologies())
                .contains(Technology.JAVA, Technology.SPRING_BOOT);
        assertThat(file("customer-service-java", "src/main/resources/openapi/customer-api.yaml").technologies())
                .contains(Technology.YAML, Technology.OPENAPI);
        assertThat(file("customer-service-java", "web/src/types/customer.ts").technologies()).containsExactly(Technology.TYPESCRIPT);
        assertThat(file("crm-schemas", "schemas/customer/customer.schema.json").technologies()).contains(Technology.JSON, Technology.JSON_SCHEMA);
        assertThat(file("legacy-mainframe", "qcpysrc/CUSTMAST.cpy").technologies()).containsExactly(Technology.COBOL);
        assertThat(file("legacy-mainframe", "qrpglesrc/CUSTDS.rpgle").technologies()).containsExactly(Technology.RPG);
        assertThat(file("legacy-mainframe", "qddssrc/CUSTPF.pf").technologies()).containsExactly(Technology.IBM_I);
        assertThat(file("legacy-mainframe", "sql/customer.sql").technologies()).containsExactly(Technology.SQL);
        assertThat(file("legacy-mainframe", "xsd/customer.xsd").technologies()).containsExactly(Technology.XSD);
        assertThat(file("legacy-mainframe", "proto/customer.proto").technologies()).containsExactly(Technology.PROTOBUF);
        assertThat(file("legacy-mainframe", "kotlin/Customer.kt").technologies()).containsExactly(Technology.KOTLIN);
    }

    @Test
    void onlyImplementedScannersAreReportedAsExtracting() {
        ScannerRegistry registry = new ScannerRegistry(List.of(new JavaScanner(), new OpenApiScanner(), new JsonSchemaScanner()));
        Set<Technology> extracted = registry.capabilities().stream().filter(ScannerRegistry.Capability::extracted)
                .map(ScannerRegistry.Capability::technology).collect(Collectors.toSet());
        assertThat(extracted).containsExactlyInAnyOrder(Technology.JAVA, Technology.SPRING_BOOT, Technology.OPENAPI, Technology.SWAGGER,
                Technology.JSON_SCHEMA);
        assertThat(registry.extracted(Technology.COBOL)).isFalse();
        assertThat(registry.extracted(Technology.TYPESCRIPT)).isFalse();
    }

    @Test
    void javaDtosRecordsEnumsAndEntities() throws Exception {
        JavaScanner java = new JavaScanner();
        ExtractedObject details = named(objects(java, file("customer-service-java", "src/main/java/com/acme/customer/dto/CustomerDetails.java")), "CustomerDetails");
        assertThat(details.qualifiedName()).isEqualTo("com.acme.customer.dto.CustomerDetails");
        assertThat(details.objectType()).isEqualTo("JAVA_CLASS");
        assertThat(details.description()).isEqualTo("A retail customer as the customer service returns it.");
        assertThat(details.inferred()).containsKey("dataClassReason");
        assertThat(details.inferred().get("businessDomain").toString()).contains("customer");
        assertThat(details.definition()).contains("public class CustomerDetails");

        ExtractedField id = field(details, "customerId");
        assertThat(id.normalizedType()).isEqualTo(NormalizedType.STRING);
        assertThat(id.required()).isTrue();
        assertThat(id.lengthMax()).isEqualTo(12);
        assertThat(id.constraints()).containsEntry("pattern", "[0-9]{12}").containsEntry("notBlank", true);
        assertThat(id.description()).isEqualTo("The bank-wide customer number (CIF).");
        ExtractedField mobile = field(details, "mobileNumber");
        assertThat(mobile.serializedName()).isEqualTo("mobile_number");
        assertThat(mobile.required()).isFalse();
        assertThat(field(details, "emailAddress").constraints()).containsEntry("format", "email");
        assertThat(field(details, "dateOfBirth").normalizedType()).isEqualTo(NormalizedType.DATE);
        assertThat(field(details, "status").defaultValue()).isEqualTo("CustomerStatus.ACTIVE");
        ExtractedField others = field(details, "otherAddresses");
        assertThat(others.normalizedType()).isEqualTo(NormalizedType.ARRAY);
        assertThat(others.itemType()).isEqualTo(NormalizedType.OBJECT);
        assertThat(others.refTypeName()).isEqualTo("Address");
        assertThat(others.constraints()).containsEntry("maxItems", 5);

        ExtractedObject address = named(objects(java, file("customer-service-java", "src/main/java/com/acme/customer/dto/Address.java")), "Address");
        assertThat(address.objectType()).isEqualTo("JAVA_RECORD");
        assertThat(address.fields()).extracting(ExtractedField::name).containsExactly("line1", "line2", "city", "postalCode", "countryCode");
        assertThat(field(address, "countryCode").lengthMin()).isEqualTo(2);

        ExtractedObject status = named(objects(java, file("customer-service-java", "src/main/java/com/acme/customer/dto/CustomerStatus.java")), "CustomerStatus");
        assertThat(status.objectType()).isEqualTo("JAVA_ENUM");
        assertThat(status.metadata().get("enumValues")).isEqualTo(List.of("PROSPECT", "ACTIVE", "DORMANT", "CLOSED"));

        ExtractedObject entity = named(objects(java, file("customer-service-java", "src/main/java/com/acme/customer/domain/CustomerEntity.java")), "CustomerEntity");
        assertThat(entity.objectType()).isEqualTo("JPA_ENTITY");
        assertThat(entity.metadata()).containsEntry("table", "CUSTOMER");
        ExtractedField limit = field(entity, "creditLimit");
        assertThat(limit.normalizedType()).isEqualTo(NormalizedType.DECIMAL);
        assertThat(limit.precision()).isEqualTo(15);
        assertThat(limit.scale()).isEqualTo(2);
        assertThat(field(entity, "customerId").constraints()).containsEntry("identifier", true).containsEntry("column", "CUST_ID");
        assertThat(field(entity, "version").nullable()).isFalse();
        assertThat(field(entity, "externalRef").normalizedType()).isEqualTo(NormalizedType.UUID);
    }

    @Test
    void javaRelationshipsAndWhatIsSkipped() throws Exception {
        JavaScanner java = new JavaScanner();
        SourceFile details = file("customer-service-java", "src/main/java/com/acme/customer/dto/CustomerDetails.java");
        RepositoryScanner.Discovery<com.github.javaparser.ast.CompilationUnit> d = java.discover(details);
        List<ExtractedRelationship> rels = java.extractRelationships(d);
        assertThat(rels).extracting(ExtractedRelationship::type, ExtractedRelationship::toName, ExtractedRelationship::viaField)
                .contains(org.assertj.core.groups.Tuple.tuple("COMPOSES", "Address", "homeAddress"),
                        org.assertj.core.groups.Tuple.tuple("ARRAY_OF", "Address", "otherAddresses"),
                        org.assertj.core.groups.Tuple.tuple("COMPOSES", "CustomerDetails", "referredBy"));
        SourceFile account = file("customer-service-java", "src/main/java/com/acme/customer/domain/AccountEntity.java");
        assertThat(java.extractRelationships(java.discover(account))).extracting(ExtractedRelationship::type, ExtractedRelationship::cardinality)
                .contains(org.assertj.core.groups.Tuple.tuple("REFERENCES", "1"));

        // Services and controllers carry no data.
        assertThat(objects(java, file("customer-service-java", "src/main/java/com/acme/customer/service/CustomerService.java"))).isEmpty();
        assertThat(objects(java, file("customer-service-java", "src/main/java/com/acme/customer/web/CustomerController.java"))).isEmpty();
        // A generic field is reported, not guessed.
        SourceFile page = file("customer-service-java", "src/main/java/com/acme/customer/common/PageResponse.java");
        RepositoryScanner.Discovery<com.github.javaparser.ast.CompilationUnit> pd = java.discover(page);
        ExtractedObject p = java.extractObjects(pd).getFirst();
        assertThat(field(p, "first").normalizedType()).isEqualTo(NormalizedType.UNKNOWN);
        assertThat(pd.unsupported()).extracting(Unsupported::construct).contains("generic type variable");
        // Broken Java is refused with a reason, not half-read.
        assertThatThrownBy(() -> java.discover(new SourceFile("X.java", "class X { int ", Set.of(Technology.JAVA))))
                .isInstanceOf(RepositoryScanner.ScanException.class).hasMessageContaining("Java syntax");
    }

    @Test
    void openApiSchemasUsageAndInlineBodies() throws Exception {
        OpenApiScanner openapi = new OpenApiScanner();
        SourceFile f = file("customer-profile-api", "customer-profile.openapi.yaml");
        RepositoryScanner.Discovery<tools.jackson.databind.JsonNode> d = openapi.discover(f);
        List<ExtractedObject> objects = openapi.extractObjects(d);
        assertThat(objects).extracting(ExtractedObject::name).contains("CustomerProfile", "PremiumProfile", "Segment", "PostalAddress",
                "ContactPoint", "Preferences", "CreateProfileRequest");
        ExtractedObject profile = named(objects, "CustomerProfile");
        assertThat(profile.namespace()).isEqualTo("Customer profile API 2.1.0");
        assertThat(profile.metadata().get("apiUsage").toString()).contains("POST /profiles (response 201)", "GET /profiles/{custId} (response 200)");
        ExtractedField cust = field(profile, "custId");
        assertThat(cust.required()).isTrue();
        assertThat(cust.lengthMax()).isEqualTo(12);
        assertThat(cust.constraints()).containsEntry("pattern", "^[0-9]{12}$").containsEntry("example", "000123456789");
        assertThat(field(profile, "phoneNo").nullable()).isTrue();
        assertThat(field(profile, "birthDate").normalizedType()).isEqualTo(NormalizedType.DATE);
        assertThat(field(profile, "segment").refTypeName()).isEqualTo("Segment");
        assertThat(field(profile, "relatedProfiles").refTypeName()).isEqualTo("CustomerProfile"); // circular: kept by name
        assertThat(named(objects, "PremiumProfile").parentName()).isEqualTo("CustomerProfile");
        assertThat(named(objects, "Segment").metadata().get("enumValues")).isEqualTo(List.of("RETAIL", "PREMIER", "PRIVATE"));
        assertThat(named(objects, "Preferences").enclosingName()).isEqualTo("CustomerProfile");
        assertThat(field(named(objects, "Preferences"), "language").defaultValue()).isEqualTo("en");
        assertThat(named(objects, "CreateProfileRequest").metadata().get("apiUsage").toString()).contains("POST /profiles (request)");

        List<ExtractedRelationship> rels = openapi.extractRelationships(d);
        assertThat(rels).extracting(ExtractedRelationship::type).contains("INHERITS", "COMPOSES", "ARRAY_OF", "NESTED_IN", "ONE_OF");
        assertThat(d.unsupported()).extracting(Unsupported::construct).contains("oneOf");
    }

    @Test
    void jsonSchemaFilesAndDefinitions() throws Exception {
        JsonSchemaScanner js = new JsonSchemaScanner();
        SourceFile f = file("crm-schemas", "schemas/customer/customer.schema.json");
        RepositoryScanner.Discovery<tools.jackson.databind.JsonNode> d = js.discover(f);
        List<ExtractedObject> objects = js.extractObjects(d);
        assertThat(objects).extracting(ExtractedObject::name).containsExactlyInAnyOrder("Customer", "AccountRef");
        ExtractedObject customer = named(objects, "Customer");
        assertThat(field(customer, "customerIdentifier").required()).isTrue();
        assertThat(field(customer, "phone").nullable()).isTrue();
        assertThat(field(customer, "phone").normalizedType()).isEqualTo(NormalizedType.STRING);
        assertThat(field(customer, "creditLimit").scale()).isEqualTo(2);
        assertThat(field(customer, "address").refTypeName()).isEqualTo("address");
        assertThat(field(customer, "accounts").refTypeName()).isEqualTo("AccountRef");
        assertThat(d.unsupported()).extracting(Unsupported::construct).contains("non-object definition");
        assertThat(named(js.extractObjects(js.discover(file("crm-schemas", "schemas/common/address.schema.json"))), "Address").fields())
                .hasSize(4);
    }
}
