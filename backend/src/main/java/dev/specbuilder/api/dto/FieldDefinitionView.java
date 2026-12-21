package dev.specbuilder.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * An entry of the field inventory. {@code usedIn} lists the payload fields with the same name
 * ("Money.currency"): the places the definition was most likely added to. {@code canonical}: the approved canonical
 * field version it was copied from, if it is such a copy.
 */
public record FieldDefinitionView(UUID id, UUID projectId, FieldDto field, List<String> usedIn, UUID libraryId, CanonicalLink canonical) {

    public FieldDefinitionView(UUID id, UUID projectId, FieldDto field, List<String> usedIn, UUID libraryId) {
        this(id, projectId, field, usedIn, libraryId, null);
    }

    /**
     * The canonical field and version an entry was copied from; {@code latestVersion}: its approved version now;
     * {@code modified}: the entry was changed in the project since it was copied.
     */
    public record CanonicalLink(UUID fieldId, String name, int version, Integer latestVersion, boolean modified) {
    }
}
