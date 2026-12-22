package dev.specbuilder.api.dto;

import dev.specbuilder.domain.ErrorCategory;

import java.util.List;
import java.util.UUID;

/** {@code status} is the effective one: {@code httpStatus}, or the category's default when that is null. */
/** {@code translations}: the message and description in other languages, {"th": {"message": "...", "description": "..."}}. */
public record ErrorCodeView(UUID id, UUID projectId, String code, String message, Integer httpStatus, int status,
                            ErrorCategory category, String description, List<ErrorLink> links, UUID libraryId,
                            java.util.Map<String, java.util.Map<String, String>> translations) {
    public ErrorCodeView(UUID id, UUID projectId, String code, String message, Integer httpStatus, int status,
                         ErrorCategory category, String description, List<ErrorLink> links, UUID libraryId) {
        this(id, projectId, code, message, httpStatus, status, category, description, links, libraryId, java.util.Map.of());
    }
}
