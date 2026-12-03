package dev.specbuilder.database;

import dev.specbuilder.domain.DbDialect;

import java.util.List;

/**
 * A database design, as stored, exported and generated from. Names are SQL identifiers; a column may link to a field
 * of the table's object (so the generated entity maps it), and may reference a column of another table (a foreign key).
 */
public final class DbModel {

    private DbModel() {
    }

    /** Portable column types; the DDL writer turns them into each database's own. */
    public enum ColumnType { VARCHAR, CHAR, TEXT, SMALLINT, INTEGER, BIGINT, DECIMAL, BOOLEAN, DATE, TIME, TIMESTAMP, UUID, BLOB, JSON }

    public enum OnDelete { NO_ACTION, CASCADE, SET_NULL, RESTRICT }

    public enum JoinType { INNER, LEFT }

    /**
     * {@code length}: characters for VARCHAR/CHAR, precision for DECIMAL; {@code scale}: DECIMAL's digits after the point.
     * {@code field}: the field of the table's object this column stores. {@code references}/{@code referencesColumn}: the
     * table and column it points to (the column defaults to that table's primary key).
     */
    public record ColumnDef(String name, ColumnType type, Integer length, Integer scale, Boolean nullable, Boolean primaryKey,
                            Boolean unique, String defaultValue, String description, String field, String references,
                            String referencesColumn, OnDelete onDelete) {
        public boolean isNullable() { return !Boolean.FALSE.equals(nullable) && !isPrimaryKey(); }
        public boolean isPrimaryKey() { return Boolean.TRUE.equals(primaryKey); }
        public boolean isUnique() { return Boolean.TRUE.equals(unique); }
        public boolean isForeignKey() { return references != null && !references.isBlank(); }
    }

    public record IndexDef(String name, List<String> columns, Boolean unique) {
        public boolean isUnique() { return Boolean.TRUE.equals(unique); }
    }

    /** {@code object}: the object (payload) whose records the table stores, if any. */
    public record TableDef(String name, String description, String object, List<ColumnDef> columns, List<IndexDef> indexes) {
        public TableDef {
            columns = columns == null ? List.of() : columns;
            indexes = indexes == null ? List.of() : indexes;
        }

        public List<ColumnDef> primaryKey() {
            return columns.stream().filter(ColumnDef::isPrimaryKey).toList();
        }
    }

    /** Joins {@code table} with {@code type}, on {@code leftColumn} (a table already in the view, "table.column") = {@code rightColumn} (a column of {@code table}). */
    public record JoinDef(JoinType type, String table, String leftColumn, String rightColumn) {
    }

    /** {@code expression}: "table.column", or any SQL expression; {@code alias}: its name in the view. */
    public record ViewColumnDef(String expression, String alias) {
    }

    /** Built from {@code from}, {@code joins}, {@code columns} and {@code where}; or, when {@code sql} is given, that SELECT as written. */
    public record ViewDef(String name, String description, String from, List<JoinDef> joins, List<ViewColumnDef> columns, String where, String sql) {
        public ViewDef {
            joins = joins == null ? List.of() : joins;
            columns = columns == null ? List.of() : columns;
        }

        public boolean custom() {
            return sql != null && !sql.isBlank();
        }
    }

    public record Design(DbDialect dialect, List<TableDef> tables, List<ViewDef> views) {
        public Design {
            dialect = dialect == null ? DbDialect.POSTGRESQL : dialect;
            tables = tables == null ? List.of() : tables;
            views = views == null ? List.of() : views;
        }

        public boolean isEmpty() {
            return tables.isEmpty() && views.isEmpty();
        }

        public TableDef table(String name) {
            return name == null ? null : tables.stream().filter(t -> t.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        }
    }
}
