package dev.specbuilder.library;

import java.util.List;
import java.util.UUID;

/** The shapes of the shared library API. */
public final class Library {

    private Library() {
    }

    /** Which items to copy: objects (payloads), field-inventory entries and error codes, by id. */
    public record Selection(List<UUID> objectIds, List<UUID> fieldIds, List<UUID> errorCodeIds) {
        public List<UUID> objects() { return objectIds == null ? List.of() : objectIds; }
        public List<UUID> fields() { return fieldIds == null ? List.of() : fieldIds; }
        public List<UUID> codes() { return errorCodeIds == null ? List.of() : errorCodeIds; }
    }

    /**
     * What a copy did: {@code created} new items, {@code reused} items already there with the same content (linked,
     * not copied again), and {@code renamed} items copied under a new name because a different one had the name.
     */
    public record CopyResult(List<String> created, List<String> reused, List<String> renamed) {
    }

    public record ProjectRef(UUID id, String name) {
    }

    /** The projects that hold a copy of one library item. */
    public record Usage(UUID libraryId, List<ProjectRef> projects) {
    }

    /** The library: its project id (its items are read with the usual project APIs), counts, uses and its history. */
    public record LibraryView(UUID projectId, String name, long objects, long fields, long errorCodes, List<Usage> usage, String note) {
    }
}
