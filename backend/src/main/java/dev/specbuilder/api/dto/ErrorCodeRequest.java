package dev.specbuilder.api.dto;

import dev.specbuilder.domain.ErrorCategory;

/**
 * Create or replace an error code. {@code httpStatus} left out means the category's default. {@code translations}: the
 * message and description in other languages (th, id, ms, zh-CN, vi), {"th": {"message": "...", "description": "..."}};
 * left out (null) keeps them.
 */
public record ErrorCodeRequest(String code, String message, Integer httpStatus, ErrorCategory category, String description,
                               java.util.Map<String, java.util.Map<String, String>> translations) {
    public ErrorCodeRequest(String code, String message, Integer httpStatus, ErrorCategory category, String description) {
        this(code, message, httpStatus, category, description, null);
    }
}
