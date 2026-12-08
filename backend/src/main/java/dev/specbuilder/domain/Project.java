package dev.specbuilder.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "project")
public class Project {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "base_package", nullable = false)
    private String basePackage;

    @Column(nullable = false, length = 50)
    private String version;

    @Column(length = 4000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_implementation_style", nullable = false, length = 30)
    private ImplementationStyle defaultImplementationStyle = ImplementationStyle.IMPLEMENTATION_CLASS;

    @Column(name = "allow_circular_references", nullable = false)
    private boolean allowCircularReferences;

    /** Added to the name of every generated value class: "VO" gives OrderVO. Null for none. */
    @Column(name = "dto_suffix", length = 30)
    private String dtoSuffix;

    /** The package of the generated value classes, under the base package; null means "dto". */
    @Column(name = "dto_package", length = 60)
    private String dtoPackage;

    @Enumerated(EnumType.STRING)
    @Column(name = "dto_style", nullable = false, length = 10)
    private DtoStyle dtoStyle = DtoStyle.CLASS;

    /** The central library: holds only the shared inventories, and never appears as a project. */
    @Column(name = "is_library", nullable = false)
    private boolean library;

    /** A working copy of a live project (or a new project) under four-eyes approval; never listed as a project. */
    @Column(name = "is_draft", nullable = false)
    private boolean draft;

    /** For a working copy of a live project: that project. Null for a new project waiting for approval. */
    @Column(name = "draft_of")
    private java.util.UUID draftOf;

    /** The database the design's DDL and the generated code's migration are written for. */
    @Enumerated(EnumType.STRING)
    @Column(name = "db_dialect", nullable = false, length = 20)
    private DbDialect dbDialect = DbDialect.POSTGRESQL;

    /** Libraries added to the generated code: catalogue keys (e.g. cache) or Maven coordinates. */
    @Convert(converter = StringListConverter.class)
    @Column(name = "code_libraries", length = 4000)
    private java.util.List<String> codeLibraries = new java.util.ArrayList<>();

    public java.util.List<String> getCodeLibraries() { return codeLibraries == null ? java.util.List.of() : codeLibraries; }
    public void setCodeLibraries(java.util.List<String> codeLibraries) {
        this.codeLibraries = new java.util.ArrayList<>(codeLibraries == null ? java.util.List.of() : codeLibraries);
    }

    public DbDialect getDbDialect() { return dbDialect; }
    public void setDbDialect(DbDialect dbDialect) { this.dbDialect = dbDialect; }

    public boolean isDraft() { return draft; }
    public void setDraft(boolean draft) { this.draft = draft; }
    public java.util.UUID getDraftOf() { return draftOf; }
    public void setDraftOf(java.util.UUID draftOf) { this.draftOf = draftOf; }

    /** The names of capability levels L1 to L8; empty means the defaults. */
    @Convert(converter = StringListConverter.class)
    @Column(name = "capability_levels", length = 2000)
    private List<String> capabilityLevels = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    /** Marks the project as changed; called whenever anything inside it changes. */
    public List<String> getCapabilityLevels() { return capabilityLevels == null ? List.of() : capabilityLevels; }

    public void setCapabilityLevels(List<String> levels) { this.capabilityLevels = new ArrayList<>(levels); }

    public void touch() {
        updatedAt = Instant.now();
    }

    public String getDtoSuffix() { return dtoSuffix; }
    public void setDtoSuffix(String dtoSuffix) { this.dtoSuffix = dtoSuffix; }
    public String getDtoPackage() { return dtoPackage == null ? "dto" : dtoPackage; }
    public void setDtoPackage(String dtoPackage) { this.dtoPackage = dtoPackage; }
    public DtoStyle getDtoStyle() { return dtoStyle == null ? DtoStyle.CLASS : dtoStyle; }
    public void setDtoStyle(DtoStyle dtoStyle) { this.dtoStyle = dtoStyle; }
    public boolean isLibrary() { return library; }
    public void setLibrary(boolean library) { this.library = library; }
    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getBasePackage() { return basePackage; }
    public void setBasePackage(String basePackage) { this.basePackage = basePackage; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public ImplementationStyle getDefaultImplementationStyle() { return defaultImplementationStyle; }
    public void setDefaultImplementationStyle(ImplementationStyle style) { this.defaultImplementationStyle = style; }
    public boolean isAllowCircularReferences() { return allowCircularReferences; }
    public void setAllowCircularReferences(boolean allow) { this.allowCircularReferences = allow; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
