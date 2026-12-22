package dev.specbuilder.importexport;

import dev.specbuilder.api.dto.ParameterDto;
import dev.specbuilder.domain.*;
import dev.specbuilder.domain.rule.RuleType;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * A whole project as one portable JSON document. Payloads are referred to by name everywhere
 * (fields, bodies, rule configs), so the file reads well and imports into any instance.
 * In rule configs, a "...PayloadId" setting becomes "...Payload" holding the payload's name.
 * Error codes are referred to by their code. {@code fieldInventory} holds the reusable field definitions;
 * {@code capabilities} the capability tree, and {@code capabilityLevels} the level names if not the defaults.
 */
public record ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads,
                            List<EndpointData> endpoints, List<ErrorCodeData> errorCodes, List<FieldData> fieldInventory,
                            List<String> capabilityLevels, List<CapabilityData> capabilities, List<FlowData> flows,
                            dev.specbuilder.database.DbModel.Design database, List<CanonicalFieldRefData> canonicalFields) {

    /** Before canonical field links. */
    public ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads, List<EndpointData> endpoints,
                         List<ErrorCodeData> errorCodes, List<FieldData> fieldInventory, List<String> capabilityLevels,
                         List<CapabilityData> capabilities, List<FlowData> flows, dev.specbuilder.database.DbModel.Design database) {
        this(format, version, project, payloads, endpoints, errorCodes, fieldInventory, capabilityLevels, capabilities, flows, database, null);
    }

    /** Before the database design. */
    public ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads, List<EndpointData> endpoints,
                         List<ErrorCodeData> errorCodes, List<FieldData> fieldInventory, List<String> capabilityLevels,
                         List<CapabilityData> capabilities, List<FlowData> flows) {
        this(format, version, project, payloads, endpoints, errorCodes, fieldInventory, capabilityLevels, capabilities, flows, null);
    }

    public ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads, List<EndpointData> endpoints,
                         List<ErrorCodeData> errorCodes, List<FieldData> fieldInventory, List<String> capabilityLevels,
                         List<CapabilityData> capabilities) {
        this(format, version, project, payloads, endpoints, errorCodes, fieldInventory, capabilityLevels, capabilities, null);
    }

    /** A journey across the APIs, each step by endpoint name, with who calls it and an optional note. */
    /** {@code detail}: CALLS for calls between parties only; left out, every step. */
    public record FlowData(String name, String description, List<FlowStepData> steps, dev.specbuilder.domain.Flow.Detail detail) {
        public FlowData(String name, String description, List<FlowStepData> steps) {
            this(name, description, steps, null);
        }
    }

    public record FlowStepData(String endpoint, String actor, String note) {
    }

    public ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads, List<EndpointData> endpoints,
                         List<ErrorCodeData> errorCodes, List<FieldData> fieldInventory) {
        this(format, version, project, payloads, endpoints, errorCodes, fieldInventory, null, null);
    }

    public ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads, List<EndpointData> endpoints) {
        this(format, version, project, payloads, endpoints, null, null, null, null);
    }

    public ProjectExport(String format, Integer version, ProjectData project, List<PayloadData> payloads, List<EndpointData> endpoints,
                         List<ErrorCodeData> errorCodes) {
        this(format, version, project, payloads, endpoints, errorCodes, null, null, null);
    }

    /**
     * A functional capability, with the capabilities below it nested in {@code children} (up to eight levels)
     * and the APIs linked to it by endpoint name.
     */
    public record CapabilityData(String name, String code, String description, List<String> apis, List<CapabilityData> children,
                                 List<String> channels, List<String> segments, List<String> entities) {
        public CapabilityData(String name, String code, String description, List<String> apis, List<CapabilityData> children) {
            this(name, code, description, apis, children, null, null, null);
        }
    }

    /** An entry of the error-code inventory. Fields, rules and checks refer to it by {@code code}. */
    public record ErrorCodeData(String code, String message, Integer httpStatus, ErrorCategory category, String description,
                                java.util.Map<String, java.util.Map<String, String>> translations) {
        public ErrorCodeData(String code, String message, Integer httpStatus, ErrorCategory category, String description) {
            this(code, message, httpStatus, category, description, null);
        }
    }

    public static final String FORMAT = "spec-builder/project";
    public static final int VERSION = 1;

    /**
     * {@code dtoSuffix}, {@code dtoPackage} and {@code dtoStyle}: how the generated value classes look (left out: the defaults).
     * {@code libraries}: libraries added to the generated code, catalogue keys or Maven coordinates (left out: none).
     */
    public record ProjectData(String name, String basePackage, String version, String description,
                              ImplementationStyle defaultImplementationStyle, Boolean allowCircularReferences,
                              String dtoSuffix, String dtoPackage, dev.specbuilder.domain.DtoStyle dtoStyle, List<String> libraries) {
        public ProjectData(String name, String basePackage, String version, String description,
                           ImplementationStyle defaultImplementationStyle, Boolean allowCircularReferences) {
            this(name, basePackage, version, description, defaultImplementationStyle, allowCircularReferences, null, null, null, null);
        }

        public ProjectData(String name, String basePackage, String version, String description,
                           ImplementationStyle defaultImplementationStyle, Boolean allowCircularReferences,
                           String dtoSuffix, String dtoPackage, dev.specbuilder.domain.DtoStyle dtoStyle) {
            this(name, basePackage, version, description, defaultImplementationStyle, allowCircularReferences, dtoSuffix, dtoPackage, dtoStyle, null);
        }
    }

    /** {@code role} may be left out (older exports): payloads other payloads use as a field type become OBJECTs. */
    public record PayloadData(String name, String description, String example, List<FieldData> fields, PayloadRole role,
                              CanonicalRefData canonical) {

        public PayloadData(String name, String description, String example, List<FieldData> fields) {
            this(name, description, example, fields, null, null);
        }

        public PayloadData(String name, String description, String example, List<FieldData> fields, PayloadRole role) {
            this(name, description, example, fields, role, null);
        }
    }

    /**
     * A project object that is a copy of a canonical object version: which one, and the hash of what was copied (so a
     * change made in the project since still shows). Restored on import only where the registry has the object.
     */
    public record CanonicalRefData(java.util.UUID objectId, String name, Integer version, String contentHash) {
    }

    /**
     * A field inventory entry that is a copy of a canonical field version: the entry's name, the canonical field and
     * version, and the hash of what was copied. Restored on import only where the registry has the field.
     */
    public record CanonicalFieldRefData(String field, java.util.UUID fieldId, String name, Integer version, String contentHash) {
    }

    public record FieldData(String name, FieldType type, FieldType itemType, String refPayload, Boolean required,
                            String format, String description, String example, Integer minLength, Integer maxLength,
                            Double minimum, Double maximum, String pattern, List<String> enumValues, List<String> errorCodes,
                            java.util.Map<dev.specbuilder.domain.FieldConstraint, String> constraintErrorCodes,
                            String label, java.util.Map<String, java.util.Map<String, String>> translations) {

        public FieldData(String name, FieldType type, FieldType itemType, String refPayload, Boolean required,
                         String format, String description, String example, Integer minLength, Integer maxLength,
                         Double minimum, Double maximum, String pattern, List<String> enumValues, List<String> errorCodes,
                         java.util.Map<dev.specbuilder.domain.FieldConstraint, String> constraintErrorCodes) {
            this(name, type, itemType, refPayload, required, format, description, example, minLength, maxLength, minimum, maximum,
                    pattern, enumValues, errorCodes, constraintErrorCodes, null, null);
        }

        public FieldData(String name, FieldType type, FieldType itemType, String refPayload, Boolean required,
                         String format, String description, String example, Integer minLength, Integer maxLength,
                         Double minimum, Double maximum, String pattern, List<String> enumValues, List<String> errorCodes) {
            this(name, type, itemType, refPayload, required, format, description, example, minLength, maxLength, minimum, maximum,
                    pattern, enumValues, errorCodes, null);
        }

        public FieldData(String name, FieldType type, FieldType itemType, String refPayload, Boolean required,
                         String format, String description, String example, Integer minLength, Integer maxLength,
                         Double minimum, Double maximum, String pattern, List<String> enumValues) {
            this(name, type, itemType, refPayload, required, format, description, example, minLength, maxLength, minimum, maximum,
                    pattern, enumValues, null);
        }
    }

    public record ResponseData(String statusCode, String description, String payload) {
    }

    /** In {@code config}, a check's "errorCodeId" becomes "errorCode" holding the code. */
    public record RuleData(RuleType type, String name, String condition, JsonNode config, List<String> errorCodes) {

        public RuleData(RuleType type, String name, String condition, JsonNode config) {
            this(type, name, condition, config, null);
        }
    }

    public record EndpointData(EndpointKind kind, String name, String summary, String description, List<String> tags,
                               ImplementationStyle implementationStyle, List<ParameterDto> parameters,
                               HttpMethod httpMethod, String path, String requestPayload, List<ResponseData> responses,
                               List<SecurityScheme> security, String channel, AsyncOperation operation,
                               MessagingProtocol protocol, String messagePayload, List<RuleData> rules, String application,
                               String repository) {

        public EndpointData(EndpointKind kind, String name, String summary, String description, List<String> tags,
                            ImplementationStyle implementationStyle, List<ParameterDto> parameters, HttpMethod httpMethod, String path,
                            String requestPayload, List<ResponseData> responses, List<SecurityScheme> security, String channel,
                            AsyncOperation operation, MessagingProtocol protocol, String messagePayload, List<RuleData> rules) {
            this(kind, name, summary, description, tags, implementationStyle, parameters, httpMethod, path, requestPayload, responses,
                    security, channel, operation, protocol, messagePayload, rules, null, null);
        }
    }
}
