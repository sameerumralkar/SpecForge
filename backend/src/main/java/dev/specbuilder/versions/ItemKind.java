package dev.specbuilder.versions;

/** What can be versioned, and the section of the project export (and the change diff) it lives in. */
public enum ItemKind {
    CAPABILITY("Capabilities"), ENDPOINT("Endpoints"), OBJECT("Payloads"), FIELD("Field inventory"), ERROR_CODE("Error codes"),
    TABLE("Tables"), VIEW("Views");

    private final String section;

    ItemKind(String section) {
        this.section = section;
    }

    public String section() {
        return section;
    }

    public static ItemKind ofSection(String section) {
        for (ItemKind k : values()) if (k.section.equals(section)) return k;
        return null;
    }
}
