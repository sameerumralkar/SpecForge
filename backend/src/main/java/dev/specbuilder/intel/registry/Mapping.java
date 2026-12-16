package dev.specbuilder.intel.registry;

import java.time.Instant;
import java.util.UUID;

/** A field or object mapping. */
public interface Mapping {

    /** EQUIVALENT: the same thing. TRANSFORMED: maps onto it with a conversion (described). PARTIAL: covers part of it. */
    enum Type { EQUIVALENT, TRANSFORMED, PARTIAL }

    enum Status { PROPOSED, APPROVED, REJECTED }

    UUID getId();
    UUID getDiscoveredId();
    UUID getCanonicalId();
    Type getMappingType();
    String getTransformation();
    Status getStatus();
    void setStatus(Status status);
    String getCreatedBy();
    Instant getCreatedAt();
    String getDecidedBy();
    Instant getDecidedAt();
    String getDecisionComment();
    void decided(String by, String comment);
}
