package dev.specbuilder.intel.registry;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** A business domain (customer, payments, …) that canonical fields and objects belong to. */
@Entity
@Table(name = "canonical_domains")
public class CanonicalDomain {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(nullable = false, length = 100)
    private String name;
    @Column(name = "name_key", nullable = false, length = 100)
    private String nameKey;
    @Column(length = 2000)
    private String description;
    @Column(length = 200)
    private String owner;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_by", length = 100)
    private String updatedBy;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected CanonicalDomain() {
    }

    public CanonicalDomain(String name, String createdBy) {
        setName(name);
        this.createdBy = createdBy;
        this.updatedBy = createdBy;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; this.nameKey = name.toLowerCase(Locale.ROOT); }
    public String getNameKey() { return nameKey; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public String getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch(String by) { this.updatedBy = by; this.updatedAt = Instant.now(); }
}
