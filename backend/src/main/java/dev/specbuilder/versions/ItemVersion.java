package dev.specbuilder.versions;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One version of one item of a project. */
@Entity
@Table(name = "item_version")
public class ItemVersion {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ItemKind kind;

    @Column(name = "item_key", nullable = false, length = 2000)
    private String itemKey;

    @Column(nullable = false)
    private int version;

    /** This version records the item's removal (its content is the last content it had). */
    @Column(nullable = false)
    private boolean removed;

    @Column(length = 1000000)
    private String content;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt = Instant.now();

    @Column(name = "changed_by", length = 100)
    private String changedBy;

    @Column(name = "change_id")
    private UUID changeId;

    @Column(length = 500)
    private String note;

    protected ItemVersion() {
    }

    ItemVersion(UUID projectId, ItemKind kind, String itemKey, int version, boolean removed, String content, String contentHash,
                String changedBy, UUID changeId, String note) {
        this.projectId = projectId;
        this.kind = kind;
        this.itemKey = itemKey;
        this.version = version;
        this.removed = removed;
        this.content = content;
        this.contentHash = contentHash;
        this.changedBy = changedBy;
        this.changeId = changeId;
        this.note = note == null || note.length() <= 500 ? note : note.substring(0, 500);
    }

    public UUID getId() { return id; }
    public UUID getProjectId() { return projectId; }
    public ItemKind getKind() { return kind; }
    public String getItemKey() { return itemKey; }
    public int getVersion() { return version; }
    public boolean isRemoved() { return removed; }
    public String getContent() { return content; }
    public String getContentHash() { return contentHash; }
    public Instant getChangedAt() { return changedAt; }
    public String getChangedBy() { return changedBy; }
    public UUID getChangeId() { return changeId; }
    public String getNote() { return note; }
}
