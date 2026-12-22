package dev.specbuilder.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * A field's basic validation rules, each of which can fail with its own error code wherever the field is used. Rules
 * beyond these are processing rules (Validate checks) on an API, with their own codes.
 */
public enum FieldConstraint {
    REQUIRED("is required"),
    MIN_LENGTH("is too short"),
    MAX_LENGTH("is too long"),
    PATTERN("is not in the expected format"),
    MINIMUM("is too small"),
    MAXIMUM("is too large"),
    ALLOWED_VALUES("is not one of the allowed values"),
    FORMAT("is not a valid value of its format");

    private final String failure;

    FieldConstraint(String failure) {
        this.failure = failure;
    }

    /** The default English message for a field: "customerId is required". */
    public String message(PayloadField f) {
        return f.getName() + " " + switch (this) {
            case MIN_LENGTH -> "is shorter than " + f.getMinLength();
            case MAX_LENGTH -> "is longer than " + f.getMaxLength();
            case MINIMUM -> "is less than " + plain(f.getMinimum());
            case MAXIMUM -> "is more than " + plain(f.getMaximum());
            case ALLOWED_VALUES -> "must be one of " + String.join(", ", f.getEnumValues());
            case FORMAT -> "is not a valid " + f.getFormat();
            default -> failure;
        };
    }

    /** Whether the field has this rule at all (a code for a rule it doesn't have is never used). */
    public boolean appliesTo(PayloadField f) {
        return switch (this) {
            case REQUIRED -> f.isRequired();
            case MIN_LENGTH -> f.getMinLength() != null;
            case MAX_LENGTH -> f.getMaxLength() != null;
            case PATTERN -> f.getPattern() != null && !f.getPattern().isBlank();
            case MINIMUM -> f.getMinimum() != null;
            case MAXIMUM -> f.getMaximum() != null;
            case ALLOWED_VALUES -> !f.getEnumValues().isEmpty();
            case FORMAT -> f.getFormat() != null && !f.getFormat().isBlank();
        };
    }

    public static List<FieldConstraint> of(PayloadField f) {
        List<FieldConstraint> out = new ArrayList<>();
        for (FieldConstraint c : values()) if (c.appliesTo(f)) out.add(c);
        return out;
    }

    private static String plain(Double d) {
        return d == null ? "" : d == Math.rint(d) ? String.valueOf(d.longValue()) : String.valueOf(d);
    }
}
