package dev.specbuilder.domain;

/** The databases a design's DDL (and the generated code's migration) can be written for. */
public enum DbDialect {
    POSTGRESQL("PostgreSQL"), ORACLE("Oracle"), MYSQL("MySQL"), MARIADB("MariaDB");

    private final String label;

    DbDialect(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
