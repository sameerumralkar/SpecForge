package dev.specbuilder.domain;

/** How the generated value classes (one per payload) are written. */
public enum DtoStyle {
    /** Classes with private fields, a no-argument constructor, getters and setters. */
    CLASS,
    /** Immutable Java records, with a {@code withX(...)} copy method per field. */
    RECORD
}
