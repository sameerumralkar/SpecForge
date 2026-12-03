package dev.specbuilder.api.dto;

import dev.specbuilder.domain.ImplementationStyle;

import java.time.Instant;
import java.util.UUID;

public record ProjectView(
        UUID id,
        String name,
        String basePackage,
        String version,
        String description,
        ImplementationStyle defaultImplementationStyle,
        boolean allowCircularReferences,
        boolean library,
        String dtoSuffix,
        String dtoPackage,
        dev.specbuilder.domain.DtoStyle dtoStyle,
        long payloadCount,
        long endpointCount,
        Instant createdAt,
        Instant updatedAt,
        boolean draft,
        UUID draftOf,
        OpenChange openChange) {

    /** Before four-eyes approval (and for callers that don't know about it). */
    public ProjectView(UUID id, String name, String basePackage, String version, String description,
                       ImplementationStyle defaultImplementationStyle, boolean allowCircularReferences, boolean library,
                       String dtoSuffix, String dtoPackage, dev.specbuilder.domain.DtoStyle dtoStyle, long payloadCount,
                       long endpointCount, Instant createdAt, Instant updatedAt) {
        this(id, name, basePackage, version, description, defaultImplementationStyle, allowCircularReferences, library, dtoSuffix,
                dtoPackage, dtoStyle, payloadCount, endpointCount, createdAt, updatedAt, false, null, null);
    }

    /**
     * The change open on this project (or, for a working copy, its change): who is making it and where it stands.
     * {@code libraryDraft}: the working copy is of the shared library.
     */
    public record OpenChange(UUID id, String kind, String status, String maker, String title, UUID draftId, UUID projectId,
                             boolean libraryDraft) {
    }

    public ProjectView withChange(boolean draft, UUID draftOf, OpenChange openChange) {
        return new ProjectView(id, name, basePackage, version, description, defaultImplementationStyle, allowCircularReferences, library,
                dtoSuffix, dtoPackage, dtoStyle, payloadCount, endpointCount, createdAt, updatedAt, draft, draftOf, openChange);
    }
}
