package dev.specbuilder.intel.analysis;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What the matchers compare: a discovered field or object with the context it sits in. */
public final class Profiles {

    private Profiles() {
    }

    /**
     * A field: its own facts, and its object's name, domain and API usage ("request" / "response") as context.
     * {@code evidenceKey} changes whenever any of these change, so a rejected match comes back only on new evidence.
     */
    public record FieldProfile(UUID id, String name, String serializedName, String normalizedType, String itemType, String refTypeName,
                               Integer lengthMin, Integer lengthMax, Integer precision, Integer scale, boolean required, Boolean nullable,
                               Map<String, Object> constraints, List<String> enumValues, String description, UUID objectId,
                               String objectName, String domain, UUID repositoryId, Set<String> usage, String evidenceKey) {
    }

    public record ObjectProfile(UUID id, String name, String objectType, String domain, UUID repositoryId, String description,
                                List<String> enumValues, List<FieldProfile> fields, Set<String> references, String evidenceKey) {
    }
}
