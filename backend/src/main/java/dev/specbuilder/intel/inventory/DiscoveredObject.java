package dev.specbuilder.intel.inventory;

import jakarta.persistence.*;

import java.util.UUID;

/**
 * An object as a repository defines it (a Java class, an OpenAPI schema, …): one row per repository + file + qualified
 * name, holding its current definition; never changed by standardization. {@code removedInScanId} is set when a scan
 * no longer finds it. What changed, scan by scan, is in {@link DiscoveredChange}.
 */
@Entity
@Table(name = "discovered_objects")
public class DiscoveredObject {

    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;
    @Column(name = "artifact_id", nullable = false)
    private UUID artifactId;
    @Column(name = "object_key", nullable = false, length = 1000)
    private String objectKey;
    @Column(nullable = false, length = 300)
    private String name;
    @Column(name = "qualified_name", nullable = false, length = 1000)
    private String qualifiedName;
    @Column(name = "object_type", nullable = false, length = 30)
    private String objectType;
    @Column(nullable = false, length = 30)
    private String technology;
    @Column(length = 500)
    private String namespace;
    @Column(name = "business_domain", length = 100)
    private String businessDomain;
    /** CONFIGURED (the repository's domain), DECLARED (stated in the source) or INFERRED (from a package or path). */
    @Column(name = "domain_source", length = 20)
    private String domainSource;
    @Column(length = 4000)
    private String description;
    @Column(name = "parent_name", length = 500)
    private String parentName;
    @Column(name = "enclosing_name", length = 500)
    private String enclosingName;
    @Column(name = "line_start")
    private Integer lineStart;
    @Column(name = "line_end")
    private Integer lineEnd;
    @Column(name = "source_commit", length = 64)
    private String sourceCommit;
    @Column(length = 4000)
    private String annotations;
    @Column(length = 100000)
    private String metadata;
    @Column(length = 1000000)
    private String definition;
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;
    @Column(name = "first_scan_id", nullable = false)
    private UUID firstScanId;
    @Column(name = "changed_scan_id", nullable = false)
    private UUID changedScanId;
    @Column(name = "removed_in_scan_id")
    private UUID removedInScanId;

    protected DiscoveredObject() {
    }

    public DiscoveredObject(UUID repositoryId, UUID artifactId, String objectKey, UUID scanId) {
        this.repositoryId = repositoryId;
        this.artifactId = artifactId;
        this.objectKey = objectKey;
        this.firstScanId = scanId;
        this.changedScanId = scanId;
    }

    public UUID getId() { return id; }
    public UUID getRepositoryId() { return repositoryId; }
    public UUID getArtifactId() { return artifactId; }
    public String getObjectKey() { return objectKey; }
    public String getName() { return name; }
    public void setName(String name) { this.name = cut(name, 300); }
    public String getQualifiedName() { return qualifiedName; }
    public void setQualifiedName(String qualifiedName) { this.qualifiedName = cut(qualifiedName, 1000); }
    public String getObjectType() { return objectType; }
    public void setObjectType(String objectType) { this.objectType = objectType; }
    public String getTechnology() { return technology; }
    public void setTechnology(String technology) { this.technology = technology; }
    public String getNamespace() { return namespace; }
    public void setNamespace(String namespace) { this.namespace = cut(namespace, 500); }
    public String getBusinessDomain() { return businessDomain; }
    public void setBusinessDomain(String businessDomain) { this.businessDomain = cut(businessDomain, 100); }
    public String getDomainSource() { return domainSource; }
    public void setDomainSource(String domainSource) { this.domainSource = domainSource; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = cut(description, 4000); }
    public String getParentName() { return parentName; }
    public void setParentName(String parentName) { this.parentName = cut(parentName, 500); }
    public String getEnclosingName() { return enclosingName; }
    public void setEnclosingName(String enclosingName) { this.enclosingName = cut(enclosingName, 500); }
    public Integer getLineStart() { return lineStart; }
    public void setLineStart(Integer lineStart) { this.lineStart = lineStart; }
    public Integer getLineEnd() { return lineEnd; }
    public void setLineEnd(Integer lineEnd) { this.lineEnd = lineEnd; }
    public String getSourceCommit() { return sourceCommit; }
    public void setSourceCommit(String sourceCommit) { this.sourceCommit = sourceCommit; }
    public String getAnnotations() { return annotations; }
    public void setAnnotations(String annotations) { this.annotations = cut(annotations, 4000); }
    public String getMetadata() { return metadata; }
    public void setMetadata(String metadata) { this.metadata = cut(metadata, 100000); }
    public String getDefinition() { return definition; }
    public void setDefinition(String definition) { this.definition = cut(definition, 1000000); }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public UUID getFirstScanId() { return firstScanId; }
    public UUID getChangedScanId() { return changedScanId; }
    public void setChangedScanId(UUID changedScanId) { this.changedScanId = changedScanId; }
    public UUID getRemovedInScanId() { return removedInScanId; }
    public void setRemovedInScanId(UUID removedInScanId) { this.removedInScanId = removedInScanId; }

    static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
