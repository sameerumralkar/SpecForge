package dev.specbuilder.generator;

import dev.specbuilder.domain.*;
import dev.specbuilder.domain.rule.RuleConfig;
import dev.specbuilder.domain.rule.RuleType;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * An immutable, ordered copy of a project for the generators. Payloads are sorted by name and
 * endpoints by name, so generators that walk it in order produce the same output every time.
 */
public record ProjectSnapshot(
        UUID id,
        String name,
        String basePackage,
        String version,
        String description,
        ImplementationStyle defaultImplementationStyle,
        List<PayloadSnapshot> payloads,
        List<EndpointSnapshot> endpoints,
        List<ErrorCodeSnapshot> errorCodes,
        CodeStyle codeStyle,
        List<FlowSnapshot> flows,
        dev.specbuilder.database.DbModel.Design database) {

    /** Before the database design. */
    public ProjectSnapshot(UUID id, String name, String basePackage, String version, String description,
                           ImplementationStyle defaultImplementationStyle, List<PayloadSnapshot> payloads, List<EndpointSnapshot> endpoints,
                           List<ErrorCodeSnapshot> errorCodes, CodeStyle codeStyle, List<FlowSnapshot> flows) {
        this(id, name, basePackage, version, description, defaultImplementationStyle, payloads, endpoints, errorCodes, codeStyle, flows,
                new dev.specbuilder.database.DbModel.Design(null, List.of(), List.of()));
    }

    /** Before flows. */
    public ProjectSnapshot(UUID id, String name, String basePackage, String version, String description,
                           ImplementationStyle defaultImplementationStyle, List<PayloadSnapshot> payloads, List<EndpointSnapshot> endpoints,
                           List<ErrorCodeSnapshot> errorCodes, CodeStyle codeStyle) {
        this(id, name, basePackage, version, description, defaultImplementationStyle, payloads, endpoints, errorCodes, codeStyle, List.of());
    }

    /** A journey across the APIs: its steps in order, by endpoint name. */
    public record FlowSnapshot(String name, String description, List<FlowStepSnapshot> steps, boolean callsOnly) {
        public FlowSnapshot(String name, String description, List<FlowStepSnapshot> steps) {
            this(name, description, steps, false);
        }
    }

    /** {@code actor}: who calls the API (or receives the message it sends); null for the default. */
    public record FlowStepSnapshot(String endpoint, String actor, String note) {
    }

    public ProjectSnapshot(UUID id, String name, String basePackage, String version, String description,
                           ImplementationStyle defaultImplementationStyle, List<PayloadSnapshot> payloads, List<EndpointSnapshot> endpoints) {
        this(id, name, basePackage, version, description, defaultImplementationStyle, payloads, endpoints, List.of(), CodeStyle.DEFAULT);
    }

    public ProjectSnapshot(UUID id, String name, String basePackage, String version, String description,
                           ImplementationStyle defaultImplementationStyle, List<PayloadSnapshot> payloads, List<EndpointSnapshot> endpoints,
                           List<ErrorCodeSnapshot> errorCodes) {
        this(id, name, basePackage, version, description, defaultImplementationStyle, payloads, endpoints, errorCodes, CodeStyle.DEFAULT);
    }

    /**
     * How the generated value classes look: {@code dtoSuffix} is added to every payload's class name (null for none),
     * {@code dtoPackage} is their package under the base package, {@code dtoStyle} classes or records.
     */
    public record CodeStyle(String dtoSuffix, String dtoPackage, DtoStyle dtoStyle, List<String> libraries) {
        public static final CodeStyle DEFAULT = new CodeStyle(null, "dto", DtoStyle.CLASS);

        public CodeStyle {
            libraries = libraries == null ? List.of() : List.copyOf(libraries);
        }

        /** Without extra libraries. */
        public CodeStyle(String dtoSuffix, String dtoPackage, DtoStyle dtoStyle) {
            this(dtoSuffix, dtoPackage, dtoStyle, List.of());
        }

        public boolean records() {
            return dtoStyle == DtoStyle.RECORD;
        }
    }

    public ProjectSnapshot withCodeStyle(CodeStyle style) {
        return new ProjectSnapshot(id, name, basePackage, version, description, defaultImplementationStyle, payloads, endpoints, errorCodes, style, flows, database);
    }

    /**
     * The same project with every payload renamed for the generated code (Order → OrderVO), and every reference
     * to it: fields, request and message bodies, responses. Rules refer to payloads by id, so they follow.
     */
    public ProjectSnapshot withPayloadNamesForCode() {
        String suffix = codeStyle.dtoSuffix();
        if (suffix == null || suffix.isEmpty()) {
            return this;
        }
        Function<String, String> rename = n -> n == null ? null : n + suffix;
        List<PayloadSnapshot> renamedPayloads = payloads.stream().map(p -> new PayloadSnapshot(p.id(), rename.apply(p.name()), p.description(),
                p.example(), p.fields().stream().map(f -> new FieldSnapshot(f.name(), f.type(), f.itemType(), rename.apply(f.refPayload()),
                        f.required(), f.format(), f.description(), f.example(), f.minLength(), f.maxLength(), f.minimum(), f.maximum(),
                        f.pattern(), f.enumValues(), f.errorCodes(), f.constraintErrorCodes(), f.label(), f.translations())).toList())).toList();
        List<EndpointSnapshot> renamedEndpoints = endpoints.stream().map(e -> new EndpointSnapshot(e.id(), e.kind(), e.name(), e.summary(),
                e.description(), e.tags(), e.implementationStyle(), e.parameters(), e.httpMethod(), e.path(), rename.apply(e.requestPayload()),
                e.responses().stream().map(r -> new ResponseSnapshot(r.statusCode(), r.description(), rename.apply(r.payload()))).toList(),
                e.security(), e.channel(), e.operation(), e.protocol(), rename.apply(e.messagePayload()), e.rules(), e.application(),
                e.repository(), e.errorPrefix())).toList();
        return new ProjectSnapshot(id, name, basePackage, version, description, defaultImplementationStyle, renamedPayloads,
                renamedEndpoints, errorCodes, codeStyle, flows, database);
    }

    /** An entry of the error-code inventory; {@code status} is the effective HTTP status. Sorted by code. */
    /** {@code translations}: the message and description in other languages, {"th": {"message": "..."}}. */
    public record ErrorCodeSnapshot(UUID id, String code, String message, int status, ErrorCategory category, String description,
                                    Map<String, Map<String, String>> translations) {
        public ErrorCodeSnapshot(UUID id, String code, String message, int status, ErrorCategory category, String description) {
            this(id, code, message, status, category, description, Map.of());
        }

        /** The message in every language: English first ("en"), then the translations. */
        public Map<String, String> messages() {
            Map<String, String> out = new LinkedHashMap<>();
            out.put(dev.specbuilder.domain.Languages.MAIN, message);
            out.putAll(dev.specbuilder.domain.Languages.property(translations, "message"));
            return out;
        }
    }

    public record PayloadSnapshot(UUID id, String name, String description, String example, List<FieldSnapshot> fields) {
    }

    /** {@code refPayload} is the referenced payload's name, for OBJECT fields and arrays of OBJECT; {@code errorCodes} are codes. */
    public record FieldSnapshot(
            String name, FieldType type, FieldType itemType, String refPayload, boolean required,
            String format, String description, String example,
            Integer minLength, Integer maxLength, Double minimum, Double maximum, String pattern, List<String> enumValues,
            List<String> errorCodes, Map<dev.specbuilder.domain.FieldConstraint, String> constraintErrorCodes,
            String label, Map<String, Map<String, String>> translations) {

        public FieldSnapshot(String name, FieldType type, FieldType itemType, String refPayload, boolean required,
                             String format, String description, String example, Integer minLength, Integer maxLength,
                             Double minimum, Double maximum, String pattern, List<String> enumValues, List<String> errorCodes,
                             Map<dev.specbuilder.domain.FieldConstraint, String> constraintErrorCodes) {
            this(name, type, itemType, refPayload, required, format, description, example, minLength, maxLength, minimum, maximum,
                    pattern, enumValues, errorCodes, constraintErrorCodes, null, Map.of());
        }

        public FieldSnapshot(String name, FieldType type, FieldType itemType, String refPayload, boolean required,
                             String format, String description, String example, Integer minLength, Integer maxLength,
                             Double minimum, Double maximum, String pattern, List<String> enumValues) {
            this(name, type, itemType, refPayload, required, format, description, example, minLength, maxLength, minimum, maximum,
                    pattern, enumValues, List.of());
        }

        public FieldSnapshot(String name, FieldType type, FieldType itemType, String refPayload, boolean required,
                             String format, String description, String example, Integer minLength, Integer maxLength,
                             Double minimum, Double maximum, String pattern, List<String> enumValues, List<String> errorCodes) {
            this(name, type, itemType, refPayload, required, format, description, example, minLength, maxLength, minimum, maximum,
                    pattern, enumValues, errorCodes, Map.of());
        }

        /** The error code (base code) a basic validation rule of this field fails with, if one is set. */
        public Optional<String> constraintCode(dev.specbuilder.domain.FieldConstraint c) {
            return Optional.ofNullable(constraintErrorCodes == null ? null : constraintErrorCodes.get(c));
        }

        /** The type of the value, or of each item for arrays. */
        public FieldType valueType() {
            return type == FieldType.ARRAY ? itemType : type;
        }
    }

    public record ParameterSnapshot(String name, ParameterLocation location, FieldType type, boolean required, String description) {
    }

    public record ResponseSnapshot(String statusCode, String description, String payload) {
    }

    /** {@code errorCodes} are the codes linked to the step, e.g. PAY-001. */
    public record RuleSnapshot(RuleType type, String name, String condition, RuleConfig config, List<String> errorCodes) {

        public RuleSnapshot(RuleType type, String name, String condition, RuleConfig config) {
            this(type, name, condition, config, List.of());
        }
    }

    public record EndpointSnapshot(
            UUID id, EndpointKind kind, String name, String summary, String description, List<String> tags,
            ImplementationStyle implementationStyle, List<ParameterSnapshot> parameters,
            HttpMethod httpMethod, String path, String requestPayload, List<ResponseSnapshot> responses, List<SecurityScheme> security,
            String channel, AsyncOperation operation, MessagingProtocol protocol, String messagePayload,
            List<RuleSnapshot> rules, String application, String repository, String errorPrefix) {

        public EndpointSnapshot(UUID id, EndpointKind kind, String name, String summary, String description, List<String> tags,
                                ImplementationStyle implementationStyle, List<ParameterSnapshot> parameters,
                                HttpMethod httpMethod, String path, String requestPayload, List<ResponseSnapshot> responses,
                                List<SecurityScheme> security, String channel, AsyncOperation operation, MessagingProtocol protocol,
                                String messagePayload, List<RuleSnapshot> rules) {
            this(id, kind, name, summary, description, tags, implementationStyle, parameters, httpMethod, path, requestPayload, responses,
                    security, channel, operation, protocol, messagePayload, rules, null, null, null);
        }

        public boolean isRest() {
            return kind == EndpointKind.REST;
        }

        /**
         * An error code as this API answers with it: Application code + Repository + Error code (PAY-SGQR-E1001), from
         * the error code prefixes of the API's application and repository; the base code alone when it has neither.
         */
        public String fullCode(String code) {
            return code == null || errorPrefix == null ? code : errorPrefix + "-" + code;
        }
    }

    public Optional<PayloadSnapshot> payload(String name) {
        return payloads.stream().filter(p -> p.name().equals(name)).findFirst();
    }

    public Optional<ErrorCodeSnapshot> errorCode(String code) {
        return errorCodes.stream().filter(c -> c.code().equals(code)).findFirst();
    }

    public Optional<ErrorCodeSnapshot> errorCode(UUID id) {
        return id == null ? Optional.empty() : errorCodes.stream().filter(c -> c.id().equals(id)).findFirst();
    }

    public Map<String, PayloadSnapshot> payloadsByName() {
        return payloads.stream().collect(Collectors.toMap(PayloadSnapshot::name, Function.identity(), (a, b) -> a, TreeMap::new));
    }

    public List<EndpointSnapshot> restEndpoints() {
        return endpoints.stream().filter(EndpointSnapshot::isRest).toList();
    }

    public List<EndpointSnapshot> asyncEndpoints() {
        return endpoints.stream().filter(e -> !e.isRest()).toList();
    }

    /** The given payloads plus everything their fields refer to, transitively, sorted by name. */
    public SortedSet<String> reachableFrom(Collection<String> roots) {
        Map<String, PayloadSnapshot> byName = payloadsByName();
        SortedSet<String> seen = new TreeSet<>();
        Deque<String> todo = new ArrayDeque<>(roots.stream().filter(Objects::nonNull).sorted().toList());
        while (!todo.isEmpty()) {
            String name = todo.pop();
            PayloadSnapshot p = byName.get(name);
            if (p == null || !seen.add(name)) {
                continue;
            }
            p.fields().stream().map(FieldSnapshot::refPayload).filter(Objects::nonNull).sorted().forEach(todo::push);
        }
        return seen;
    }
}
