package dev.specbuilder.versions;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Item versions: the current version of each item of a project, and one item's history. */
@RestController
@RequestMapping("/api/projects/{projectId}/versions")
public class VersionController {

    private final VersionService versions;

    public VersionController(VersionService versions) {
        this.versions = versions;
    }

    @GetMapping
    public VersionService.Versions current(@PathVariable UUID projectId) {
        return versions.current(projectId);
    }

    /** {@code kind}: capability, endpoint, object, field or error-code; {@code key}: its name (a capability's path, "A › B"). */
    @GetMapping("/{kind}/history")
    public List<VersionService.HistoryEntry> history(@PathVariable UUID projectId, @PathVariable String kind, @RequestParam String key) {
        return versions.history(projectId, ItemKind.valueOf(kind.toUpperCase(Locale.ROOT).replace('-', '_')), key);
    }
}
