package dev.specbuilder.versions;

import dev.specbuilder.changes.ProjectDiff;
import dev.specbuilder.domain.Project;
import dev.specbuilder.importexport.ProjectImportExportService;
import dev.specbuilder.repository.ProjectRepository;
import dev.specbuilder.validation.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * Versions of capabilities, endpoints, objects, field-inventory entries and error codes. {@link #record} compares a live
 * project's items with their latest versions: a new item gets version 1, a changed one its next version, a removed one a
 * last version marked removed. It is called when a change is approved (one new version per item it touched, however
 * often the maker saved) and after each direct edit of a live project. Working copies are never versioned.
 */
@Service
public class VersionService {

    /** An item's current version. {@code removed}: its last version records that it was removed. */
    public record Current(ItemKind kind, String key, int version, boolean removed, Instant changedAt, String changedBy, UUID changeId,
                          String note) {
    }

    /** The versions of a project's items; for a working copy, those of its live project ({@code liveProjectId}). */
    public record Versions(UUID liveProjectId, boolean workingCopy, List<Current> items) {
    }

    public record HistoryEntry(int version, boolean removed, Instant changedAt, String changedBy, UUID changeId, String note, JsonNode content) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ItemVersionRepository versions;
    private final ProjectRepository projects;
    private final ProjectImportExportService importExport;

    private final dev.specbuilder.security.Access access;

    public VersionService(ItemVersionRepository versions, ProjectRepository projects, ProjectImportExportService importExport,
                          dev.specbuilder.security.Access access) {
        this.access = access;
        this.versions = versions;
        this.projects = projects;
        this.importExport = importExport;
    }

    /** Gives every new or changed item of a live project its next version. Returns how many versions were made. */
    @Transactional
    public int record(UUID projectId, String by, UUID changeId, String note) {
        Project p = projects.findById(projectId).orElse(null);
        if (p == null || p.isDraft()) return 0;
        Map<String, Map<String, JsonNode>> now = ProjectDiff.sections(importExport.export(projectId));
        Map<ItemKind, Map<String, ItemVersion>> latest = latest(projectId);
        int made = 0;
        for (ItemKind kind : ItemKind.values()) {
            Map<String, JsonNode> items = now.getOrDefault(kind.section(), Map.of());
            Map<String, ItemVersion> last = latest.getOrDefault(kind, Map.of());
            for (Map.Entry<String, JsonNode> e : items.entrySet()) {
                String content = JSON.writeValueAsString(e.getValue());
                String hash = hash(content);
                ItemVersion before = last.get(e.getKey());
                if (before != null && !before.isRemoved() && before.getContentHash().equals(hash)) continue;
                int next = before == null ? 1 : before.getVersion() + 1;
                versions.save(new ItemVersion(projectId, kind, e.getKey(), next, false, content, hash, by, changeId, note));
                made++;
            }
            Set<String> present = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            present.addAll(items.keySet());
            for (ItemVersion before : last.values()) {
                if (before.isRemoved() || present.contains(before.getItemKey())) continue;
                versions.save(new ItemVersion(projectId, kind, before.getItemKey(), before.getVersion() + 1, true, before.getContent(),
                        before.getContentHash(), by, changeId, note));
                made++;
            }
        }
        return made;
    }

    /** The current version of each item (removed items included, marked). For a working copy, its live project's. */
    @Transactional(readOnly = true)
    public Versions current(UUID projectId) {
        Project p = projects.findById(projectId).orElseThrow(() -> new NotFoundException("Project", projectId));
        UUID live = p.isDraft() ? p.getDraftOf() : p.getId();
        List<Current> out = new ArrayList<>();
        if (live != null) {
            latest(live).forEach((kind, items) -> items.values().forEach(v -> out.add(new Current(kind, v.getItemKey(), v.getVersion(),
                    v.isRemoved(), v.getChangedAt(), v.getChangedBy(), v.getChangeId(), v.getNote()))));
        }
        out.sort(Comparator.comparing(Current::kind).thenComparing(Current::key, String.CASE_INSENSITIVE_ORDER));
        return new Versions(live, p.isDraft(), out);
    }

    /** Every version of one item, newest first, with its content. */
    @Transactional(readOnly = true)
    public List<HistoryEntry> history(UUID projectId, ItemKind kind, String key) {
        Project p = projects.findById(projectId).orElseThrow(() -> new NotFoundException("Project", projectId));
        UUID live = p.isDraft() ? p.getDraftOf() : p.getId();
        if (live == null) return List.of();
        return versions.findByProjectIdAndKindOrderByVersionDesc(live, kind).stream()
                .filter(v -> v.getItemKey().equalsIgnoreCase(key))
                .map(v -> new HistoryEntry(v.getVersion(), v.isRemoved(), v.getChangedAt(), v.getChangedBy(), v.getChangeId(), v.getNote(),
                        v.getContent() == null ? null : JSON.readTree(v.getContent())))
                .toList();
    }

    /** The diff's items with the version each has live, and the one approving the change gives it. */
    @Transactional(readOnly = true)
    public List<ProjectDiff.Item> annotate(UUID liveProjectId, List<ProjectDiff.Item> items) {
        Map<ItemKind, Map<String, ItemVersion>> latest = liveProjectId == null ? Map.of() : latest(liveProjectId);
        return items.stream().map(i -> {
            ItemKind kind = ItemKind.ofSection(i.section());
            if (kind == null || (kind == ItemKind.CAPABILITY && i.key().equals("Level names"))) return i;
            ItemVersion last = latest.getOrDefault(kind, Map.of()).get(i.key());
            Integer from = last == null || last.isRemoved() ? null : last.getVersion();
            int next = last == null ? 1 : last.getVersion() + 1;
            return i.withVersions(from, next);
        }).toList();
    }

    /** Makes version 1 of everything in a live project that has no versions yet. */
    @Transactional
    public void baseline(UUID projectId, String by) {
        if (!versions.existsByProjectId(projectId)) record(projectId, by != null ? by : access.username(), null, "first version");
    }

    private Map<ItemKind, Map<String, ItemVersion>> latest(UUID projectId) {
        Map<ItemKind, Map<String, ItemVersion>> out = new EnumMap<>(ItemKind.class);
        for (ItemVersion v : versions.findByProjectIdOrderByKindAscItemKeyAscVersionAsc(projectId)) {
            out.computeIfAbsent(v.getKind(), k -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER)).put(v.getItemKey(), v);
        }
        return out;
    }

    private static String hash(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
