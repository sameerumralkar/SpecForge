package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * A canonical object's identity: its name, its domain, and which of its versions is approved and which is open (a draft,
 * submitted or rejected). What it says is in its {@link CanonicalVersion}s.
 */
@Entity
@Table(name = "canonical_objects")
public class CanonicalObject implements Canonical {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "domain_id")
    private UUID domainId;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(name = "scope_key", nullable = false, length = 300)
    private String scopeKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    @Column(name = "current_version")
    private Integer currentVersion;
    @Column(name = "open_version")
    private Integer openVersion;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_by", length = 100)
    private String updatedBy;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected CanonicalObject() {
    }

    public CanonicalObject(String name, UUID domainId, String createdBy) {
        this.domainId = domainId;
        setName(name);
        this.createdBy = createdBy;
        this.updatedBy = createdBy;
    }

    /** Names are unique within a domain (or among those with none), case aside. */
    public static String scopeKey(UUID domainId, String name) {
        return (domainId == null ? "-" : domainId.toString()) + "|" + name.toLowerCase(Locale.ROOT);
    }

    @Override public UUID getId() { return id; }
    @Override public UUID getDomainId() { return domainId; }
    public void setDomainId(UUID domainId) { this.domainId = domainId; this.scopeKey = scopeKey(domainId, name); }
    @Override public String getName() { return name; }
    public void setName(String name) { this.name = name; this.scopeKey = scopeKey(domainId, name); }
    @Override public Status getStatus() { return status; }
    @Override public void setStatus(Status status) { this.status = status; }
    @Override public Integer getCurrentVersion() { return currentVersion; }
    @Override public void setCurrentVersion(Integer currentVersion) { this.currentVersion = currentVersion; }
    @Override public Integer getOpenVersion() { return openVersion; }
    @Override public void setOpenVersion(Integer openVersion) { this.openVersion = openVersion; }
    @Override public String getCreatedBy() { return createdBy; }
    @Override public Instant getCreatedAt() { return createdAt; }
    @Override public String getUpdatedBy() { return updatedBy; }
    @Override public Instant getUpdatedAt() { return updatedAt; }
    @Override public void touch(String by) { this.updatedBy = by; this.updatedAt = Instant.now(); }
}
