package dev.specbuilder.service;

import dev.specbuilder.domain.Project;
import dev.specbuilder.generator.SnapshotService;
import dev.specbuilder.generator.code.CodeGenerator;
import dev.specbuilder.generator.code.CodeLibraries;
import dev.specbuilder.generator.code.CodeModel;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The libraries of a project's generated code: those its design needs (web, validation, JPA, messaging, Camel, …),
 * and those the project adds from the catalogue or by Maven coordinates.
 */
@Service
public class CodeLibraryService {

    /** A library the generated pom includes, and why. */
    public record Required(String coordinates, String reason) {
    }

    /** {@code chosen}: what the project added (catalogue keys or coordinates); {@code required}: what the design brings in. */
    public record LibrariesView(List<String> chosen, List<CodeLibraries.Library> catalog, List<Required> required) {
    }

    public record LibrariesRequest(List<String> libraries) {
    }

    private final ProjectService projects;
    private final SnapshotService snapshots;
    private final CodeGenerator generator;

    public CodeLibraryService(ProjectService projects, SnapshotService snapshots, CodeGenerator generator) {
        this.projects = projects;
        this.snapshots = snapshots;
        this.generator = generator;
    }

    @Transactional(readOnly = true)
    public LibrariesView view(UUID projectId) {
        Project p = projects.require(projectId);
        CodeModel model = generator.model(snapshots.load(projectId));
        return new LibrariesView(List.copyOf(p.getCodeLibraries()), CodeLibraries.CATALOG, required(model));
    }

    @Transactional
    public LibrariesView set(UUID projectId, LibrariesRequest request) {
        ValidationErrors errors = new ValidationErrors();
        List<String> cleaned = CodeLibraries.clean(request == null ? null : request.libraries(), errors);
        errors.throwIfAny();
        Project p = projects.require(projectId);
        p.setCodeLibraries(cleaned);
        p.touch();
        return view(projectId);
    }

    /** Replaces the list as it is (import, approval): entries that are no longer valid are dropped. */
    @Transactional
    public void load(UUID projectId, List<String> libraries) {
        Project p = projects.require(projectId);
        p.setCodeLibraries(CodeLibraries.clean(libraries, new ValidationErrors()));
    }

    /** Every library the generated pom has, with the reason; those the project added come last. */
    public static List<Required> required(CodeModel model) {
        CodeModel.Features f = model.features();
        List<Required> out = new ArrayList<>();
        String boot = "org.springframework.boot:";
        out.add(new Required(boot + "spring-boot-starter-webmvc", "REST controllers and the HTTP server"));
        out.add(new Required(boot + "spring-boot-starter-validation", "Jakarta Validation of requests (@Valid, @NotNull, @Size, …)"));
        out.add(new Required(boot + "spring-boot-starter-jackson", "JSON reading and writing"));
        if (f.jpa()) {
            out.add(new Required(boot + "spring-boot-starter-data-jpa", "PERSIST steps: entities and repositories"));
            out.add(new Required("com.h2database:h2", "In-memory database for local runs"));
            if (model.database() != null) {
                out.add(new Required(boot + "spring-boot-starter-flyway", "The database design's migration"));
                out.add(new Required("org.flywaydb:" + model.database().flywayModule(), "Flyway support for " + model.database().label()));
                out.add(new Required(model.database().driverGroupId() + ":" + model.database().driverArtifactId(), model.database().label() + " driver"));
            }
        }
        if (f.springKafka()) out.add(new Required(boot + "spring-boot-starter-kafka", "Kafka listeners and publishing"));
        if (f.jms()) out.add(new Required(boot + "spring-boot-starter-artemis", "JMS listeners and publishing"));
        if (f.amqp()) out.add(new Required(boot + "spring-boot-starter-amqp", "RabbitMQ listeners and publishing"));
        if (f.camel()) {
            out.add(new Required("org.apache.camel.springboot:camel-spring-boot-starter", "Camel routes (processing-route endpoints and steps)"));
            out.add(new Required("org.apache.camel.springboot:camel-direct-starter", "Camel direct: endpoints between routes"));
            out.add(new Required("org.apache.camel.springboot:camel-bean-starter", "Camel bean calls"));
            out.add(new Required("org.apache.camel.springboot:camel-bean-validator-starter", "Validation inside routes"));
        }
        if (f.camelKafka()) out.add(new Required("org.apache.camel.springboot:camel-kafka-starter", "Camel Kafka endpoints"));
        if (f.camelJms()) out.add(new Required("org.apache.camel.springboot:camel-jms-starter", "Camel JMS endpoints"));
        if (f.camelAmqp()) out.add(new Required("org.apache.camel.springboot:camel-spring-rabbitmq-starter", "Camel RabbitMQ endpoints"));
        if (f.mapstruct()) out.add(new Required("org.mapstruct:mapstruct", "Mapping between objects (transform, enrich and publish steps, responses)"));
        if (f.retry()) out.add(new Required("io.github.resilience4j:resilience4j-retry", "Retrying calls (error-handling steps)"));
        if (f.clients()) out.add(new Required("(Spring RestClient, in spring-web)", "Calls to other services (enrich steps)"));
        for (CodeLibraries.MavenDependency d : model.libraries().dependencies()) {
            out.add(new Required(d.coordinates() + (d.scope() == null ? "" : " (" + d.scope() + ")"), "Added for this project"));
        }
        out.add(new Required(boot + "spring-boot-starter-test", "Tests (JUnit 5, Mockito, AssertJ)"));
        return out;
    }
}
