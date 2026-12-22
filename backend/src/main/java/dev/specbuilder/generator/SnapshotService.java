package dev.specbuilder.generator;

import dev.specbuilder.domain.*;
import dev.specbuilder.generator.ProjectSnapshot.*;
import dev.specbuilder.repository.EndpointRepository;
import dev.specbuilder.repository.ErrorCodeRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.service.ProjectService;
import dev.specbuilder.service.RuleConfigCodec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Reads a project from the database into a {@link ProjectSnapshot}. */
@Service
public class SnapshotService {

    private final ProjectService projects;
    private final PayloadRepository payloads;
    private final EndpointRepository endpoints;
    private final RuleConfigCodec codec;
    private final ErrorCodeRepository errorCodes;

    private final dev.specbuilder.repository.FlowRepository flows;
    @org.springframework.beans.factory.annotation.Autowired
    private dev.specbuilder.repository.DbTableRepository dbTables;
    @org.springframework.beans.factory.annotation.Autowired
    private dev.specbuilder.repository.DbViewRepository dbViews;
    /** Applications' and repositories' error code prefixes (nomenclature: Application + Repository + Error code). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private dev.specbuilder.repository.ReferenceValueRepository referenceValues;
    private static final tools.jackson.databind.json.JsonMapper DB_JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    public SnapshotService(ProjectService projects, PayloadRepository payloads, EndpointRepository endpoints, RuleConfigCodec codec,
                           ErrorCodeRepository errorCodes, dev.specbuilder.repository.FlowRepository flows) {
        this.flows = flows;
        this.errorCodes = errorCodes;
        this.projects = projects;
        this.payloads = payloads;
        this.endpoints = endpoints;
        this.codec = codec;
    }

    @Transactional(readOnly = true)
    public ProjectSnapshot load(UUID projectId) {
        Project p = projects.require(projectId);
        List<ErrorCodeSnapshot> codes = errorCodes.findByProjectId(projectId).stream()
                .sorted(Comparator.comparing(ErrorCode::getCode))
                .map(c -> new ErrorCodeSnapshot(c.getId(), c.getCode(), c.getMessage(), c.effectiveStatus(), c.getCategory(), c.getDescription(),
                        c.getTranslations()))
                .toList();
        Map<UUID, String> codeOf = new HashMap<>();
        codes.forEach(c -> codeOf.put(c.id(), c.code()));
        Map<String, String> appPrefixes = prefixes(dev.specbuilder.domain.ReferenceKind.APPLICATION);
        Map<String, String> repoPrefixes = prefixes(dev.specbuilder.domain.ReferenceKind.REPOSITORY);
        List<PayloadSnapshot> payloadSnapshots = payloads.findByProjectId(projectId).stream()
                .sorted(Comparator.comparing(Payload::getName))
                .map(x -> payload(x, codeOf))
                .toList();
        List<Endpoint> all = endpoints.findByProjectId(projectId);
        Map<UUID, Endpoint> byId = new HashMap<>();
        all.forEach(e -> byId.put(e.getId(), e));
        List<EndpointSnapshot> endpointSnapshots = all.stream()
                .sorted(Comparator.comparing(Endpoint::getName))
                .map(e -> endpoint(e, codeOf, byId, appPrefixes, repoPrefixes))
                .toList();
        return new ProjectSnapshot(p.getId(), p.getName(), p.getBasePackage(), p.getVersion(), p.getDescription(),
                p.getDefaultImplementationStyle(), payloadSnapshots, endpointSnapshots, codes,
                new ProjectSnapshot.CodeStyle(p.getDtoSuffix(), p.getDtoPackage(), p.getDtoStyle(), p.getCodeLibraries()), flows(projectId), database(p));
    }

    private List<ProjectSnapshot.FlowSnapshot> flows(UUID projectId) {
        Map<UUID, String> names = new HashMap<>();
        endpoints.findByProjectId(projectId).forEach(e -> names.put(e.getId(), e.getName()));
        return flows.findByProjectIdOrderByPositionAscNameAsc(projectId).stream()
                .map(f -> new ProjectSnapshot.FlowSnapshot(f.getName(), f.getDescription(), f.getSteps().stream()
                        .filter(s -> names.containsKey(s.getEndpointId()))
                        .map(s -> new ProjectSnapshot.FlowStepSnapshot(names.get(s.getEndpointId()), s.getActor(), s.getNote())).toList(),
                        f.getDetail() == dev.specbuilder.domain.Flow.Detail.CALLS))
                .toList();
    }

    private dev.specbuilder.database.DbModel.Design database(Project p) {
        return new dev.specbuilder.database.DbModel.Design(p.getDbDialect(),
                dbTables.findByProjectIdOrderByPositionAscNameAsc(p.getId()).stream()
                        .map(t -> DB_JSON.readValue(t.getDefinition(), dev.specbuilder.database.DbModel.TableDef.class)).toList(),
                dbViews.findByProjectIdOrderByPositionAscNameAsc(p.getId()).stream()
                        .map(v -> DB_JSON.readValue(v.getDefinition(), dev.specbuilder.database.DbModel.ViewDef.class)).toList());
    }

    private static List<String> codes(List<UUID> ids, Map<UUID, String> codeOf) {
        return ids.stream().map(codeOf::get).filter(Objects::nonNull).toList();
    }

    private static PayloadSnapshot payload(Payload p, Map<UUID, String> codeOf) {
        return new PayloadSnapshot(p.getId(), p.getName(), p.getDescription(), p.getExample(),
                p.getFields().stream().map(f -> new FieldSnapshot(f.getName(), f.getType(), f.getItemType(), name(f.getRefPayload()),
                        f.isRequired(), f.getFormat(), f.getDescription(), f.getExample(), f.getMinLength(), f.getMaxLength(),
                        f.getMinimum(), f.getMaximum(), f.getPattern(), List.copyOf(f.getEnumValues()),
                        codes(f.getErrorCodeIds(), codeOf), constraintCodes(f.getConstraintErrorCodeIds(), codeOf), f.getLabel(),
                        f.getTranslations())).toList());
    }

    private static Map<dev.specbuilder.domain.FieldConstraint, String> constraintCodes(Map<dev.specbuilder.domain.FieldConstraint, UUID> ids,
                                                                                    Map<UUID, String> codeOf) {
        Map<dev.specbuilder.domain.FieldConstraint, String> out = new EnumMap<>(dev.specbuilder.domain.FieldConstraint.class);
        ids.forEach((k, v) -> { if (codeOf.get(v) != null) out.put(k, codeOf.get(v)); });
        return out;
    }

    /** "PAY-SGQR": the API's application's and repository's error code prefixes, those that are set; null when neither is. */
    public static String errorPrefix(String application, String repository, Map<String, String> appPrefixes, Map<String, String> repoPrefixes) {
        List<String> parts = new ArrayList<>();
        if (application != null && appPrefixes.get(application) != null) parts.add(appPrefixes.get(application));
        if (repository != null && repoPrefixes.get(repository) != null) parts.add(repoPrefixes.get(repository));
        return parts.isEmpty() ? null : String.join("-", parts);
    }

    /** Error code prefixes by application (or repository) code. */
    public Map<String, String> prefixes(dev.specbuilder.domain.ReferenceKind kind) {
        Map<String, String> out = new HashMap<>();
        if (referenceValues == null) return out;
        referenceValues.findByKindOrderByPositionAscCodeAsc(kind).forEach(v -> { if (v.getErrorPrefix() != null) out.put(v.getCode(), v.getErrorPrefix()); });
        return out;
    }

    private EndpointSnapshot endpoint(Endpoint e, Map<UUID, String> codeOf, Map<UUID, Endpoint> byId, Map<String, String> appPrefixes,
                                      Map<String, String> repoPrefixes) {
        return new EndpointSnapshot(e.getId(), e.getKind(), e.getName(), e.getSummary(), e.getDescription(), List.copyOf(e.getTags()),
                e.effectiveImplementationStyle(),
                e.getParameters().stream().map(x -> new ParameterSnapshot(x.getName(), x.getLocation(), x.getType(), x.isRequired(), x.getDescription())).toList(),
                e.getHttpMethod(), e.getPath(), name(e.getRequestPayload()),
                e.getResponses().stream().map(r -> new ResponseSnapshot(r.getStatusCode(), r.getDescription(), name(r.getPayload()))).toList(),
                List.copyOf(e.getSecurity()), e.getChannel(), e.getAsyncOperation(), e.getProtocol(), name(e.getMessagePayload()),
                e.getRules().stream().map(r -> new RuleSnapshot(r.getType(), r.getName(), r.getCondition(), resolve(codec.read(r.getType(), r.getConfig()), byId),
                        codes(r.getErrorCodeIds(), codeOf))).toList(),
                e.getApplication(), e.getRepository(), errorPrefix(e.getApplication(), e.getRepository(), appPrefixes, repoPrefixes));
    }

    /** An enrich step that calls one of the project's APIs gets that API's method, path, request and response objects. */
    public static dev.specbuilder.domain.rule.RuleConfig resolve(dev.specbuilder.domain.rule.RuleConfig config, Map<UUID, Endpoint> byId) {
        if (!(config instanceof dev.specbuilder.domain.rule.EnrichConfig en) || en.endpointId() == null) return config;
        Endpoint api = byId.get(en.endpointId());
        if (api == null || api.getHttpMethod() == null) return config;
        UUID response = api.getResponses().stream()
                .filter(r -> r.getStatusCode() != null && r.getStatusCode().startsWith("2") && r.getPayload() != null)
                .map(r -> r.getPayload().getId()).findFirst().orElse(null);
        UUID request = api.getRequestPayload() == null ? null : api.getRequestPayload().getId();
        return en.resolvedWith(api.getHttpMethod(), api.getPath(), request, response);
    }

    private static String name(Payload p) {
        return p == null ? null : p.getName();
    }
}
