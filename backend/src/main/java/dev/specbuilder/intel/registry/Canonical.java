package dev.specbuilder.intel.registry;

import java.time.Instant;
import java.util.UUID;

/** What canonical fields and objects have in common: an identity with an approved version and an open one. */
public interface Canonical {

    /** DRAFT: never approved. ACTIVE: has an approved version. */
    enum Status { DRAFT, ACTIVE }

    UUID getId();
    UUID getDomainId();
    String getName();
    Status getStatus();
    void setStatus(Status status);
    Integer getCurrentVersion();
    void setCurrentVersion(Integer version);
    Integer getOpenVersion();
    void setOpenVersion(Integer version);
    String getCreatedBy();
    Instant getCreatedAt();
    String getUpdatedBy();
    Instant getUpdatedAt();
    void touch(String by);
}
