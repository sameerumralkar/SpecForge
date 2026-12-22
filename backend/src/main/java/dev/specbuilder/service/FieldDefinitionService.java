package dev.specbuilder.service;

import dev.specbuilder.api.dto.FieldDefinitionView;
import dev.specbuilder.api.dto.FieldDto;
import dev.specbuilder.domain.*;
import dev.specbuilder.intel.registry.CanonicalField;
import dev.specbuilder.intel.registry.CanonicalFields;
import dev.specbuilder.intel.registry.Definitions;
import dev.specbuilder.repository.FieldDefinitionRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.Duplicates;
import dev.specbuilder.validation.Duplicates.Duplicate;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * The project's field inventory: plain fields (scalars and arrays of scalars) with their constraints and
 * error codes, ready to copy into payloads. Objects belong in the object inventory instead.
 */
@Service
@Transactional
public class FieldDefinitionService {

    private final ProjectService projectService;
    private final FieldDefinitionRepository definitions;
    private final PayloadRepository payloads;
    private final ErrorCodeService errorCodes;
    private final CanonicalFields canonicalFields;

    public FieldDefinitionService(ProjectService projectService, FieldDefinitionRepository definitions, PayloadRepository payloads,
                                  ErrorCodeService errorCodes, CanonicalFields canonicalFields) {
        this.projectService = projectService;
        this.definitions = definitions;
        this.payloads = payloads;
        this.errorCodes = errorCodes;
        this.canonicalFields = canonicalFields;
    }

    /**
     * What a field inventory entry says, for telling whether a canonical copy was changed in the project: its name,
     * type and checks. Whether it is required and its error codes are the project's own, so they don't count.
     */
    public static String canonicalHash(FieldDto f) {
        return Definitions.sha(String.join("|", String.valueOf(f.name()), String.valueOf(f.type()), String.valueOf(f.itemType()),
                String.valueOf(f.format()), String.valueOf(f.description()), String.valueOf(f.example()), String.valueOf(f.minLength()),
                String.valueOf(f.maxLength()), String.valueOf(f.minimum()), String.valueOf(f.maximum()), String.valueOf(f.pattern()),
                String.valueOf(f.enumValues() == null || f.enumValues().isEmpty() ? null : f.enumValues())));
    }

    @Transactional(readOnly = true)
    public List<FieldDefinitionView> list(UUID projectId) {
        projectService.require(projectId);
        Map<String, List<String>> usedIn = usedIn(projectId);
        return definitions.findByProjectId(projectId).stream()
                .sorted(Comparator.comparing((FieldDefinition d) -> d.getField().getName(), String.CASE_INSENSITIVE_ORDER))
                .map(d -> view(d, usedIn))
                .toList();
    }

    @Transactional(readOnly = true)
    public FieldDefinitionView get(UUID projectId, UUID id) {
        return view(require(projectId, id), usedIn(projectId));
    }

    public FieldDefinitionView create(UUID projectId, FieldDto request) {
        return create(projectId, request, true);
    }

    /** {@code allowDuplicate} false: refuse (409) a field with the same type and checks as another, unless confirmed. */
    public FieldDefinitionView create(UUID projectId, FieldDto request, boolean allowDuplicate) {
        Project project = projectService.require(projectId);
        FieldDefinition definition = new FieldDefinition(project);
        apply(definition, request, allowDuplicate);
        definitions.save(definition);
        project.touch();
        return view(definition, usedIn(projectId));
    }

    public FieldDefinitionView update(UUID projectId, UUID id, FieldDto request) {
        return update(projectId, id, request, true);
    }

    public FieldDefinitionView update(UUID projectId, UUID id, FieldDto request, boolean allowDuplicate) {
        FieldDefinition definition = require(projectId, id);
        apply(definition, request, allowDuplicate);
        definition.getProject().touch();
        return view(definition, usedIn(projectId));
    }

    public void delete(UUID projectId, UUID id) {
        FieldDefinition definition = require(projectId, id);
        definition.getProject().touch();
        definitions.delete(definition);
        if (definition.getProject().isLibrary()) {
            definitions.unlinkLibrary(id);
        }
    }

    FieldDefinition require(UUID projectId, UUID id) {
        return definitions.findByIdAndProjectId(id, projectId).orElseThrow(() -> new NotFoundException("Field definition", id));
    }

    private void apply(FieldDefinition target, FieldDto request, boolean allowDuplicate) {
        ValidationErrors errors = new ValidationErrors();
        if (request == null) {
            throw ValidationErrors.single("field", "is required");
        }
        UUID projectId = target.getProject().getId();
        if (request.type() == FieldType.OBJECT || (request.type() == FieldType.ARRAY && request.itemType() == FieldType.OBJECT)) {
            throw ValidationErrors.single("type", "the field inventory holds plain fields; put objects in the object inventory");
        }
        PayloadField field = PayloadService.field(request, "", Map.of(), errors);
        List<FieldDefinition> others = definitions.findByProjectId(projectId).stream().filter(d -> !d.getId().equals(target.getId())).toList();
        if (field.getName() != null) {
            others.stream()
                    .filter(d -> Duplicates.key(d.getField().getName()).equals(Duplicates.key(field.getName())))
                    .findFirst()
                    .ifPresent(d -> errors.add("name", d.getField().getName().equalsIgnoreCase(field.getName())
                            ? "the field inventory already has '" + d.getField().getName() + "'"
                            : "is the same name as '" + d.getField().getName() + "' (names may not differ only in letter case, '_' or '-')"));
        }
        if (request.errorCodeIds() == null) {
            field.setErrorCodeIds(target.getField().getErrorCodeIds());
        } else {
            errorCodes.checkIds(projectId, request.errorCodeIds(), "errorCodeIds", errors);
            field.setErrorCodeIds(request.errorCodeIds());
        }
        if (request.constraintErrorCodeIds() == null) {
            field.setConstraintErrorCodeIds(target.getField().getConstraintErrorCodeIds());
        } else {
            errorCodes.checkIds(projectId, request.constraintErrorCodeIds().values(), "constraintErrorCodeIds", errors);
            field.setConstraintErrorCodeIds(request.constraintErrorCodeIds());
        }
        field.setConstraintErrorCodeIds(PayloadService.applicable(field));
        if (request.label() == null) field.setLabel(target.getField().getLabel());
        if (request.translations() == null) field.setTranslations(target.getField().getTranslations());
        errors.throwIfAny();

        // Look-alikes: another entry with the same type and the same checks, under another name. Plain fields with
        // no checks at all aren't compared: many fields are just text.
        String checks = checks(field);
        boolean changed = target.getField().getName() == null || !checks.equals(checks(target.getField()));
        if (changed && hasChecks(field)) {
            List<Duplicate> same = others.stream()
                    .filter(d -> checks(d.getField()).equals(checks))
                    .map(d -> new Duplicate("name", "has the same type and checks as '" + d.getField().getName() + "'",
                            d.getId(), d.getField().getName()))
                    .toList();
            Duplicates.refuseUnlessAllowed("Field " + field.getName(), same, allowDuplicate);
        }
        target.setField(field);
    }

    private FieldDefinitionView view(FieldDefinition d, Map<String, List<String>> usedIn) {
        FieldDto field = Views.field(d.getField());
        FieldDefinitionView.CanonicalLink canonical = null;
        if (d.getCanonicalFieldId() != null) {
            CanonicalField c = canonicalFields.findById(d.getCanonicalFieldId()).orElse(null);
            canonical = new FieldDefinitionView.CanonicalLink(d.getCanonicalFieldId(), c == null ? null : c.getName(),
                    d.getCanonicalVersion() == null ? 0 : d.getCanonicalVersion(), c == null ? null : c.getCurrentVersion(),
                    !canonicalHash(field).equals(d.getCanonicalHash()));
        }
        return new FieldDefinitionView(d.getId(), d.getProject().getId(), field,
                usedIn.getOrDefault(d.getField().getName().toLowerCase(Locale.ROOT), List.of()), d.getLibraryId(), canonical);
    }

    /** "currency" → ["Money.currency", "Fee.currency"]: payload fields by lower-case name. */
    private Map<String, List<String>> usedIn(UUID projectId) {
        Map<String, List<String>> result = new HashMap<>();
        payloads.findByProjectId(projectId).stream()
                .sorted(Comparator.comparing(Payload::getName, String.CASE_INSENSITIVE_ORDER))
                .forEach(p -> p.getFields().forEach(f -> result.computeIfAbsent(f.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                        .add(p.getName() + "." + f.getName())));
        return result;
    }

    /** A field's type and checks, its name aside. */
    static String checks(PayloadField f) {
        return String.join("|", String.valueOf(f.getType()), String.valueOf(f.getItemType()), String.valueOf(f.getFormat()),
                String.valueOf(f.getMinLength()), String.valueOf(f.getMaxLength()), String.valueOf(f.getMinimum()),
                String.valueOf(f.getMaximum()), String.valueOf(f.getPattern()),
                f.getEnumValues().stream().sorted().collect(java.util.stream.Collectors.joining(",")));
    }

    static boolean hasChecks(PayloadField f) {
        return f.getFormat() != null || f.getMinLength() != null || f.getMaxLength() != null || f.getMinimum() != null
                || f.getMaximum() != null || f.getPattern() != null || !f.getEnumValues().isEmpty();
    }
}
