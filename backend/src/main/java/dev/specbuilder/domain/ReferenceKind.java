package dev.specbuilder.domain;

/**
 * The kinds of reference data admins maintain: channels, segments and entities classify capabilities; applications and
 * repositories say which application an endpoint belongs to and where its code lives.
 */
public enum ReferenceKind {
    CHANNEL("Channel"), SEGMENT("Segment"), ENTITY("Entity"), APPLICATION("Application"), REPOSITORY("Repository");

    private final String label;

    ReferenceKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Capabilities hold channels, segments and entities; endpoints hold an application and a repository. */
    public boolean forEndpoints() {
        return this == APPLICATION || this == REPOSITORY;
    }
}
