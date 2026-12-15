package dev.specbuilder.service;

import dev.specbuilder.domain.Endpoint;
import dev.specbuilder.domain.EndpointKind;
import dev.specbuilder.domain.HttpMethod;
import dev.specbuilder.domain.Payload;
import dev.specbuilder.domain.ResponseDefinition;
import dev.specbuilder.domain.rule.EnrichConfig;
import dev.specbuilder.domain.rule.PersistConfig;
import dev.specbuilder.domain.rule.PublishEventConfig;
import dev.specbuilder.domain.rule.RuleConfig;
import dev.specbuilder.domain.rule.SplitAggregateConfig;
import dev.specbuilder.domain.rule.TransformConfig;
import dev.specbuilder.generator.GeneratedFile;
import dev.specbuilder.generator.GenerationResult;
import dev.specbuilder.generator.Problem;
import dev.specbuilder.generator.ProjectSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.EndpointSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.ErrorCodeSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.FieldSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.PayloadSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.ResponseSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.RuleSnapshot;
import dev.specbuilder.generator.SnapshotService;
import dev.specbuilder.generator.code.CodeGenerator;
import dev.specbuilder.generator.code.CodeModel;
import dev.specbuilder.generator.spec.AsyncApiGenerator;
import dev.specbuilder.generator.spec.OpenApiGenerator;
import dev.specbuilder.generator.spec.SpecWriter;
import dev.specbuilder.generator.spec.StandaloneSchemas;
import dev.specbuilder.repository.EndpointRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.validation.NotFoundException;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.*;

/**
 * Everything one endpoint depends on: the objects of its request and responses (and every object inside them), the
 * objects its steps use, the error codes it can answer with, the services its enrich steps call and the libraries its
 * code needs; with what is missing. The same set makes the endpoint's bundle: its spec, self-contained schemas and a
 * project of its own code.
 */
@Service
public class EndpointDependencyService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EndpointDependencyService.class);

    /** {@code usedAs}: why the endpoint needs it, e.g. "request body", "inside Order (items)". */
    public record ObjectDependency(UUID id, String name, String role, boolean fromLibrary, int fieldCount, List<String> usedAs) {
    }

    public record ErrorCodeDependency(UUID id, String code, int status, String message, List<String> usedAs) {
    }

    /** A call made by an enrich step; {@code endpointId}/{@code endpointName}: the API it is linked to, if any. */
    public record ServiceDependency(String step, String serviceName, String httpMethod, String url, UUID endpointId, String endpointName,
                                    String requestObject, String responseObject, String targetField, String clientClass) {
    }

    /**
     * Something missing or worth a look. {@code fix} says where it is fixed: "io" (request and response), "rules",
     * "error-responses" (can be added automatically), or null.
     */
    public record Issue(String severity, String message, String fix) {
    }

    public record DependenciesView(UUID endpointId, String endpointName, List<ObjectDependency> objects,
                                   List<ErrorCodeDependency> errorCodes, List<ServiceDependency> services,
                                   List<CodeLibraryService.Required> libraries, List<String> missingErrorStatuses,
                                   boolean codeReady, List<Issue> issues) {
    }

    private static final FileTime FIXED_TIME = FileTime.fromMillis(315532800000L);

    private final SnapshotService snapshots;
    private final EndpointRepository endpoints;
    private final PayloadRepository payloads;
    private final CodeGenerator codeGenerator;
    private final CodeService codeService;
    private final OpenApiGenerator openApi;
    private final AsyncApiGenerator asyncApi;

    public EndpointDependencyService(SnapshotService snapshots, EndpointRepository endpoints, PayloadRepository payloads,
                                     CodeGenerator codeGenerator, CodeService codeService, OpenApiGenerator openApi,
                                     AsyncApiGenerator asyncApi) {
        this.snapshots = snapshots;
        this.endpoints = endpoints;
        this.payloads = payloads;
        this.codeGenerator = codeGenerator;
        this.codeService = codeService;
        this.openApi = openApi;
        this.asyncApi = asyncApi;
    }

    // ================================================================== the dependencies

    @Transactional(readOnly = true)
    public DependenciesView dependencies(UUID projectId, UUID endpointId) {
        ProjectSnapshot project = snapshots.load(projectId);
        EndpointSnapshot e = endpoint(project, endpointId);
        return view(project, e, slice(project, e));
    }

    private DependenciesView view(ProjectSnapshot project, EndpointSnapshot e, ProjectSnapshot slice) {
        Map<UUID, String> payloadNames = new HashMap<>();
        project.payloads().forEach(p -> payloadNames.put(p.id(), p.name()));
        Map<UUID, Payload> stored = new HashMap<>();
        payloads.findByProjectId(project.id()).forEach(p -> stored.put(p.getId(), p));

        // Objects, with why each is needed: first the endpoint's own, then the steps', then what is inside them.
        Map<String, List<String>> usedAs = new LinkedHashMap<>();
        if (e.requestPayload() != null) add(usedAs, e.requestPayload(), "request body");
        for (ResponseSnapshot r : e.responses()) {
            if (r.payload() != null) add(usedAs, r.payload(), "response " + r.statusCode());
        }
        if (e.messagePayload() != null) add(usedAs, e.messagePayload(), "message");
        for (RuleSnapshot r : e.rules()) {
            for (UUID ref : r.config().payloadRefs()) {
                String name = payloadNames.get(ref);
                if (name != null) add(usedAs, name, stepUse(r, ref));
            }
        }
        Deque<String> todo = new ArrayDeque<>(usedAs.keySet());
        Set<String> seen = new HashSet<>(usedAs.keySet());
        while (!todo.isEmpty()) {
            String name = todo.poll();
            PayloadSnapshot p = project.payload(name).orElse(null);
            if (p == null) continue;
            for (FieldSnapshot f : p.fields()) {
                if (f.refPayload() == null) continue;
                add(usedAs, f.refPayload(), "inside " + name + " (" + f.name() + ")");
                if (seen.add(f.refPayload())) todo.add(f.refPayload());
            }
        }
        List<ObjectDependency> objects = new ArrayList<>();
        usedAs.forEach((name, uses) -> project.payload(name).ifPresent(p -> {
            Payload s = stored.get(p.id());
            objects.add(new ObjectDependency(p.id(), name, s == null ? null : s.getRole().name(), s != null && s.getLibraryId() != null,
                    p.fields().size(), uses));
        }));

        // Error codes: those of the fields of these objects, and of the steps.
        Map<String, List<String>> codeUses = new TreeMap<>();
        for (String name : usedAs.keySet()) {
            project.payload(name).ifPresent(p -> p.fields().forEach(f -> f.errorCodes()
                    .forEach(c -> add(codeUses, c, "field " + name + "." + f.name()))));
        }
        for (RuleSnapshot r : e.rules()) {
            r.errorCodes().forEach(c -> add(codeUses, c, "step '" + r.name() + "'"));
            r.config().errorCodeRefs().forEach(id -> project.errorCode(id).ifPresent(c -> add(codeUses, c.code(), "step '" + r.name() + "'")));
        }
        List<ErrorCodeDependency> codes = new ArrayList<>();
        codeUses.forEach((code, uses) -> project.errorCode(code).ifPresent(c ->
                codes.add(new ErrorCodeDependency(c.id(), c.code(), c.status(), c.message(), uses))));

        // Services called, and the APIs they are linked to.
        Map<UUID, String> endpointNames = new HashMap<>();
        project.endpoints().forEach(x -> endpointNames.put(x.id(), x.name()));
        CodeModel sliceModel = codeGenerator.model(slice);
        Map<String, String> clientClasses = new HashMap<>();
        sliceModel.clients().forEach(c -> clientClasses.put(c.serviceName(), c.className()));
        List<ServiceDependency> services = new ArrayList<>();
        List<Issue> issues = new ArrayList<>();
        for (RuleSnapshot r : e.rules()) {
            if (!(r.config() instanceof EnrichConfig en)) continue;
            String linked = en.endpointId() == null ? null : endpointNames.get(en.endpointId());
            services.add(new ServiceDependency(r.name(), en.serviceName(), en.httpMethod().name(), en.url(), en.endpointId(), linked,
                    payloadNames.get(en.requestPayloadId()), payloadNames.get(en.responsePayloadId()), en.targetField(),
                    clientClasses.get(en.serviceName())));
            if (en.endpointId() != null && linked == null) {
                issues.add(new Issue("ERROR", "Step '" + r.name() + "' calls an API that no longer exists.", "rules"));
            } else if (en.responsePayloadId() == null) {
                issues.add(new Issue("WARNING", "Step '" + r.name() + "' has no response object: the answer of " + en.serviceName()
                        + " is read as plain text. Choose a response object, or link the API being called.", "rules"));
            }
            boolean sendsBody = en.httpMethod() == HttpMethod.POST || en.httpMethod() == HttpMethod.PUT || en.httpMethod() == HttpMethod.PATCH;
            if (sendsBody && en.requestPayloadId() == null) {
                issues.add(new Issue("INFO", "Step '" + r.name() + "' sends the current object as it is; choose a request object to send"
                        + " a different one (built from the current one by field name).", "rules"));
            }
        }

        // What the endpoint itself is missing.
        List<String> missingStatuses = new ArrayList<>();
        if (e.isRest()) {
            HttpMethod m = e.httpMethod();
            if ((m == HttpMethod.POST || m == HttpMethod.PUT || m == HttpMethod.PATCH) && e.requestPayload() == null) {
                issues.add(new Issue("WARNING", "There is no request object: a " + m + " usually has a body.", "io"));
            }
            boolean success = e.responses().stream().anyMatch(r -> r.statusCode().startsWith("2"));
            if (!success) {
                issues.add(new Issue("WARNING", "There is no success (2xx) response.", "io"));
            } else if (m == HttpMethod.GET && e.responses().stream().noneMatch(r -> r.statusCode().startsWith("2") && r.payload() != null)) {
                issues.add(new Issue("WARNING", "The success response has no object: a GET usually answers with one.", "io"));
            }
            Set<String> documented = new HashSet<>();
            e.responses().forEach(r -> documented.add(r.statusCode()));
            new TreeSet<>(codes.stream().map(c -> String.valueOf(c.status())).toList()).stream()
                    .filter(s -> !documented.contains(s) && !documented.contains("default")).forEach(missingStatuses::add);
            if (!missingStatuses.isEmpty()) {
                issues.add(new Issue("WARNING", "Its error codes can answer " + String.join(", ", missingStatuses)
                        + ", which the responses do not list.", "error-responses"));
            }
        } else if (e.messagePayload() == null) {
            issues.add(new Issue("WARNING", "There is no message object.", "io"));
        }

        // The code of this endpoint alone: what blocks it, and the libraries it needs.
        List<Problem> problems = new ArrayList<>(codeService.ruleProblems(slice));
        problems.addAll(codeGenerator.render(slice).result().problems());
        Set<String> said = new HashSet<>();
        for (Problem p : problems) {
            if (p.severity() == Problem.Severity.INFO) continue;
            String text = (p.location() == null || p.location().isBlank() ? "" : p.location() + ": ") + p.message();
            if (said.add(text)) issues.add(new Issue(p.severity().name(), "Code: " + text, "rules"));
        }
        boolean ready = problems.stream().noneMatch(p -> p.severity() == Problem.Severity.ERROR);
        return new DependenciesView(e.id(), e.name(), objects, codes, services, CodeLibraryService.required(sliceModel),
                missingStatuses, ready, issues);
    }

    private static String stepUse(RuleSnapshot r, UUID ref) {
        String step = "step '" + r.name() + "'";
        return switch (r.config()) {
            case EnrichConfig en when ref.equals(en.responsePayloadId()) -> step + " (answer of " + en.serviceName() + ")";
            case EnrichConfig en when ref.equals(en.requestPayloadId()) -> step + " (sent to " + en.serviceName() + ")";
            case TransformConfig t -> step + " (mapped to)";
            case PublishEventConfig p -> step + " (event)";
            case PersistConfig p -> step + " (stored)";
            case SplitAggregateConfig s -> step + " (aggregated)";
            default -> step;
        };
    }

    private static void add(Map<String, List<String>> map, String key, String use) {
        List<String> uses = map.computeIfAbsent(key, k -> new ArrayList<>());
        if (!uses.contains(use)) uses.add(use);
    }

    private static EndpointSnapshot endpoint(ProjectSnapshot project, UUID endpointId) {
        return project.endpoints().stream().filter(x -> x.id().equals(endpointId)).findFirst()
                .orElseThrow(() -> new NotFoundException("endpoint", endpointId));
    }

    /**
     * The project cut down to one endpoint and what it needs: the objects it reaches, the error codes they and its steps
     * use, and the database design if it stores data. No flows.
     */
    static ProjectSnapshot slice(ProjectSnapshot project, EndpointSnapshot e) {
        Map<UUID, String> names = new HashMap<>();
        project.payloads().forEach(p -> names.put(p.id(), p.name()));
        List<String> roots = new ArrayList<>();
        roots.add(e.requestPayload());
        e.responses().forEach(r -> roots.add(r.payload()));
        roots.add(e.messagePayload());
        e.rules().forEach(r -> r.config().payloadRefs().forEach(id -> roots.add(names.get(id))));
        Set<String> reachable = project.reachableFrom(roots.stream().filter(Objects::nonNull).toList());
        List<PayloadSnapshot> slicePayloads = project.payloads().stream().filter(p -> reachable.contains(p.name())).toList();

        Set<String> codes = new HashSet<>();
        slicePayloads.forEach(p -> p.fields().forEach(f -> codes.addAll(f.errorCodes())));
        for (RuleSnapshot r : e.rules()) {
            codes.addAll(r.errorCodes());
            r.config().errorCodeRefs().forEach(id -> project.errorCode(id).ifPresent(c -> codes.add(c.code())));
        }
        List<ErrorCodeSnapshot> sliceCodes = project.errorCodes().stream().filter(c -> codes.contains(c.code())).toList();

        boolean stores = e.rules().stream().anyMatch(r -> r.config() instanceof PersistConfig);
        var database = stores ? project.database() : new dev.specbuilder.database.DbModel.Design(
                project.database() == null ? null : project.database().dialect(), List.of(), List.of());
        return new ProjectSnapshot(project.id(), project.name() + " " + e.name(), project.basePackage(), project.version(),
                e.summary() != null ? e.summary() : project.description(), project.defaultImplementationStyle(), slicePayloads, List.of(e),
                sliceCodes, project.codeStyle(), List.of(), database);
    }

    // ================================================================== the bundle

    /** The file name of the bundle, e.g. "orders-create-order-bundle.zip". */
    @Transactional(readOnly = true)
    public String bundleName(UUID projectId, UUID endpointId) {
        ProjectSnapshot project = snapshots.load(projectId);
        return CodeService.slug(project.name() + " " + endpoint(project, endpointId).name()) + "-bundle.zip";
    }

    /**
     * The endpoint with everything it depends on, as a zip: README.md, dependencies.json, its spec (OpenAPI or AsyncAPI),
     * a self-contained JSON Schema per object, and (with {@code code}, when it has no errors) a Maven project of its code.
     */
    @Transactional(readOnly = true)
    public byte[] bundle(UUID projectId, UUID endpointId, boolean code) {
        ProjectSnapshot project = snapshots.load(projectId);
        EndpointSnapshot e = endpoint(project, endpointId);
        ProjectSnapshot slice = slice(project, e);
        DependenciesView view = view(project, e, slice);

        Map<String, String> files = new TreeMap<>();
        GenerationResult spec = e.isRest() ? openApi.generate(slice) : asyncApi.generate(slice);
        for (GeneratedFile f : spec.files()) files.put("spec/" + f.path(), f.content());
        for (PayloadSnapshot p : slice.payloads()) {
            String schema = StandaloneSchemas.schema(slice, p.name());
            if (schema != null) files.put("schemas/" + p.name() + ".schema.json", schema);
        }
        files.put("dependencies.json", SpecWriter.json(view));
        String folder = "code/" + CodeService.slug(slice.name()) + "/";
        boolean withCode = code && view.codeReady();
        Set<String> executables = new HashSet<>();
        if (withCode) {
            for (GeneratedFile f : codeGenerator.render(slice).result().files()) {
                files.put(folder + f.path(), f.content());
                if (CodeGenerator.EXECUTABLE.equals(f.mediaType())) executables.add(folder + f.path());
            }
        }
        files.put("README.md", readme(project, e, view, code, withCode, folder));
        log.info("Bundle of '{}' in '{}': {} objects, {} error codes, {} services, code {}", e.name(), project.name(), view.objects().size(),
                view.errorCodes().size(), view.services().size(), withCode ? "included" : code ? "left out (it has errors)" : "not asked for");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes)) {
            for (Map.Entry<String, String> f : files.entrySet()) {
                ZipArchiveEntry entry = new ZipArchiveEntry(f.getKey());
                entry.setLastModifiedTime(FIXED_TIME);
                entry.setUnixMode(executables.contains(f.getKey()) ? 0100755 : 0100644);
                zip.putArchiveEntry(entry);
                zip.write(f.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeArchiveEntry();
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return bytes.toByteArray();
    }

    private static String readme(ProjectSnapshot project, EndpointSnapshot e, DependenciesView v, boolean codeAsked, boolean withCode,
                                 String folder) {
        StringBuilder md = new StringBuilder();
        String title = e.isRest() ? e.httpMethod() + " " + e.path() : e.operation() + " " + e.channel();
        md.append("# ").append(e.name()).append(" — with its dependencies\n\n");
        md.append("`").append(title).append("` from the project **").append(project.name()).append("** (version ")
                .append(project.version()).append(").");
        if (e.summary() != null) md.append(" ").append(e.summary());
        md.append("\n\n## What is in this bundle\n\n");
        md.append("- `spec/`: the ").append(e.isRest() ? "OpenAPI" : "AsyncAPI").append(" description of this endpoint alone.\n");
        md.append("- `schemas/`: one JSON Schema per object, each complete on its own (the objects inside it are in its `$defs`).\n");
        md.append("- `dependencies.json`: everything below, for tools.\n");
        if (withCode) {
            md.append("- `").append(folder).append("`: a Spring Boot project with this endpoint's code only; build it with `mvn verify`.\n");
        } else if (codeAsked) {
            md.append("- No code: generating it has errors (see Things to check).\n");
        }
        md.append("\n## Objects (").append(v.objects().size()).append(")\n\n");
        if (v.objects().isEmpty()) md.append("None.\n");
        for (ObjectDependency o : v.objects()) {
            md.append("- **").append(o.name()).append("**").append(o.fromLibrary() ? " (shared library)" : "").append(": ")
                    .append(String.join("; ", o.usedAs())).append("\n");
        }
        md.append("\n## Error codes (").append(v.errorCodes().size()).append(")\n\n");
        if (v.errorCodes().isEmpty()) md.append("None.\n");
        for (ErrorCodeDependency c : v.errorCodes()) {
            md.append("- `").append(c.code()).append("` ").append(c.status()).append(" — ").append(c.message()).append(" (")
                    .append(String.join("; ", c.usedAs())).append(")\n");
        }
        md.append("\n## Services it calls (").append(v.services().size()).append(")\n\n");
        if (v.services().isEmpty()) md.append("None.\n");
        for (ServiceDependency s : v.services()) {
            md.append("- **").append(s.serviceName()).append("** `").append(s.httpMethod()).append(" ").append(s.url() == null ? "?" : s.url())
                    .append("`").append(s.endpointName() == null ? "" : " (the " + s.endpointName() + " API)")
                    .append(" in step '").append(s.step()).append("'");
            if (s.requestObject() != null) md.append(", sends ").append(s.requestObject());
            if (s.responseObject() != null) md.append(", answers ").append(s.responseObject());
            if (s.targetField() != null && !s.targetField().isBlank()) md.append(", stored in ").append(s.targetField());
            md.append(". Base URL: property `clients.").append(s.serviceName()).append(".base-url`.\n");
        }
        md.append("\n## Libraries\n\n");
        for (CodeLibraryService.Required r : v.libraries()) {
            md.append("- `").append(r.coordinates()).append("` — ").append(r.reason()).append("\n");
        }
        if (!v.issues().isEmpty()) {
            md.append("\n## Things to check\n\n");
            for (Issue i : v.issues()) md.append("- ").append(i.severity().toLowerCase(Locale.ROOT)).append(": ").append(i.message()).append("\n");
        }
        return md.toString();
    }

    // ================================================================== enriching the responses

    /**
     * Adds a response for each status its error codes can answer with that the endpoint does not list yet, described by
     * those codes. Returns the statuses added.
     */
    @Transactional
    public List<String> addErrorResponses(UUID projectId, UUID endpointId) {
        DependenciesView v = dependencies(projectId, endpointId);
        Endpoint endpoint = endpoints.findByIdAndProjectId(endpointId, projectId)
                .orElseThrow(() -> new NotFoundException("endpoint", endpointId));
        if (endpoint.getKind() != EndpointKind.REST) return List.of();
        for (String status : v.missingErrorStatuses()) {
            List<String> parts = v.errorCodes().stream().filter(c -> String.valueOf(c.status()).equals(status))
                    .map(c -> c.code() + ": " + c.message()).toList();
            String description = String.join("; ", parts);
            if (description.length() > 2000) description = description.substring(0, 1997) + "...";
            endpoint.getResponses().add(new ResponseDefinition(status, description, null));
        }
        endpoint.getResponses().sort(Comparator.comparing(ResponseDefinition::getStatusCode));
        endpoint.getProject().touch();
        log.info("Endpoint '{}': error responses added for {}", endpoint.getName(), v.missingErrorStatuses());
        return v.missingErrorStatuses();
    }
}
