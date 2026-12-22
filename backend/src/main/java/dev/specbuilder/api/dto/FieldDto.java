package dev.specbuilder.api.dto;

import dev.specbuilder.domain.FieldType;

import java.util.List;
import java.util.UUID;

/**
 * A payload field. {@code refPayloadName} is filled in on responses and ignored on requests.
 * {@code errorCodeIds} left out (null) on a request keeps the codes the same-named field had.
 * {@code constraintErrorCodeIds}: the error code of each basic validation rule (required, lengths, pattern, range,
 * allowed values, format), used wherever the field is; left out (null) keeps them. Codes for rules the field doesn't have are dropped.
 */
public record FieldDto(
        String name,
        FieldType type,
        FieldType itemType,
        UUID refPayloadId,
        String refPayloadName,
        Boolean required,
        String format,
        String description,
        String example,
        Integer minLength,
        Integer maxLength,
        Double minimum,
        Double maximum,
        String pattern,
        List<String> enumValues,
        List<UUID> errorCodeIds,
        java.util.Map<dev.specbuilder.domain.FieldConstraint, UUID> constraintErrorCodeIds) {

    public FieldDto(String name, FieldType type, FieldType itemType, UUID refPayloadId, String refPayloadName, Boolean required,
                    String format, String description, String example, Integer minLength, Integer maxLength, Double minimum,
                    Double maximum, String pattern, List<String> enumValues) {
        this(name, type, itemType, refPayloadId, refPayloadName, required, format, description, example, minLength, maxLength,
                minimum, maximum, pattern, enumValues, null, null);
    }

    public FieldDto(String name, FieldType type, FieldType itemType, UUID refPayloadId, String refPayloadName, Boolean required,
                    String format, String description, String example, Integer minLength, Integer maxLength, Double minimum,
                    Double maximum, String pattern, List<String> enumValues, List<UUID> errorCodeIds) {
        this(name, type, itemType, refPayloadId, refPayloadName, required, format, description, example, minLength, maxLength,
                minimum, maximum, pattern, enumValues, errorCodeIds, null);
    }
}
