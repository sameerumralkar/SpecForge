package dev.specbuilder.validation;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Duplicate checks shared by objects, inventory fields, processing rules and error codes.
 * <ul>
 *   <li>{@link #key}: names and codes that differ only in letter case, spaces, '_', '-' or '.' are the same name.
 *       Saving one of those is refused like any other invalid value.</li>
 *   <li>{@link Duplicate}: something that looks like a copy of what is already there (the same fields, the same
 *       checks, the same step, the same message). Saving it answers 409 with the look-alikes, unless the request
 *       says {@code allowDuplicate=true}: the person has seen the warning and wants it anyway.</li>
 * </ul>
 */
public final class Duplicates {

    private Duplicates() {
    }

    /** "customer_id", "customerId" and "Customer-ID" all give "customerid". */
    public static String key(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** A message compared for duplicates: letter case, spacing and closing punctuation ignored. */
    public static String text(String message) {
        return message == null ? "" : message.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceAll("[\\s.!;:,]+$", "").trim();
    }

    /** What the new or changed item looks like a copy of: {@code field} is the part of the request it concerns. */
    public record Duplicate(String field, String message, UUID existingId, String existingName) {
    }

    /** Refuses a save that looks like a duplicate, listing the look-alikes; resend with allowDuplicate=true to save anyway. */
    public static class DuplicateException extends RuntimeException {

        private final transient List<Duplicate> duplicates;

        public DuplicateException(String what, List<Duplicate> duplicates) {
            super(what + " looks like a duplicate: " + duplicates.stream().map(Duplicate::message).reduce((a, b) -> a + "; " + b).orElse(""));
            this.duplicates = List.copyOf(duplicates);
        }

        public List<Duplicate> duplicates() {
            return duplicates;
        }
    }

    /** Throws when {@code found} is not empty and the request did not allow duplicates. */
    public static void refuseUnlessAllowed(String what, List<Duplicate> found, boolean allowDuplicate) {
        if (!allowDuplicate && !found.isEmpty()) {
            throw new DuplicateException(what, found);
        }
    }
}
