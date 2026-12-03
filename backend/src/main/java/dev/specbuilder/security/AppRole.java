package dev.specbuilder.security;

import jakarta.persistence.*;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** A role, and the features it allows. The four system roles (Viewer, SA Maker, SA Checker, Admin) can't be deleted or renamed. */
@Entity
@Table(name = "app_role")
public class AppRole {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(name = "system_role", nullable = false)
    private boolean systemRole;

    @Column(nullable = false)
    private int position;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "role_feature", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "feature", nullable = false, length = 60)
    @Enumerated(EnumType.STRING)
    private Set<Feature> features = EnumSet.noneOf(Feature.class);

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public boolean isSystemRole() { return systemRole; }
    public void setSystemRole(boolean systemRole) { this.systemRole = systemRole; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public Set<Feature> getFeatures() { return features; }

    public void setFeatures(Set<Feature> features) {
        this.features.clear();
        this.features.addAll(features);
    }
}
