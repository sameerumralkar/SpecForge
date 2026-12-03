package dev.specbuilder.capabilities;

import java.util.List;
import java.util.UUID;

/**
 * One capability in an import draft. {@code key} identifies it within the draft, {@code parentKey} places it
 * (null: top level of the import). {@code apis} are endpoint names. {@code resolution} says what applying does:
 * create a new capability, merge into the existing {@code mergeTargetId}, or skip it and everything below it.
 * {@code sourceRow} is the row (or item) of the file it came from.
 */
public record ImportNode(String key, String parentKey, String name, String code, String description, List<String> apis,
                         Resolution resolution, java.util.UUID mergeTargetId, Integer sourceRow,
                         List<String> channels, List<String> segments, List<String> entities) {

    public enum Resolution { CREATE, MERGE, SKIP }

    /** Without classification (channels, segments, entities): none. */
    public ImportNode(String key, String parentKey, String name, String code, String description, List<String> apis,
                      Resolution resolution, UUID mergeTargetId, Integer sourceRow) {
        this(key, parentKey, name, code, description, apis, resolution, mergeTargetId, sourceRow, List.of(), List.of(), List.of());
    }

    public ImportNode {
        channels = channels == null ? List.of() : channels;
        segments = segments == null ? List.of() : segments;
        entities = entities == null ? List.of() : entities;
    }

    public ImportNode with(Resolution resolution, UUID mergeTargetId) {
        return new ImportNode(key, parentKey, name, code, description, apis, resolution, mergeTargetId, sourceRow, channels, segments, entities);
    }

    public ImportNode withClassification(List<String> channels, List<String> segments, List<String> entities) {
        return new ImportNode(key, parentKey, name, code, description, apis, resolution, mergeTargetId, sourceRow, channels, segments, entities);
    }
}
