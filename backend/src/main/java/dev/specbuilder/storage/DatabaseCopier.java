package dev.specbuilder.storage;

import java.nio.ByteBuffer;
import java.sql.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Consumer;

/**
 * Copies every SpecForge table from one database to another, e.g. from the H2 file of a desktop install to Oracle.
 * The target must already have the schema (SpecForge's migrations make it at startup) at the same version as the
 * source. Values are converted to the target's types: UUIDs to RAW(16), true/false to 1/0, text to CLOB, instants to
 * TIMESTAMP WITH TIME ZONE, and back. Everything is copied in one transaction: if anything fails, the target is left
 * as it was.
 */
public final class DatabaseCopier {

    /** Rows of one table in each database after the copy. */
    public record TableCount(String table, long source, long target) {
    }

    public static final class CopyRefused extends RuntimeException {
        public CopyRefused(String message) {
            super(message);
        }
    }

    private static final String HISTORY = "flyway_schema_history";
    private static final int BATCH = 200;

    private final Connection source;
    private final Connection target;
    private final Consumer<String> log;

    public DatabaseCopier(Connection source, Connection target, Consumer<String> log) {
        this.source = source;
        this.target = target;
        this.log = log;
    }

    /**
     * Copies everything. {@code replace}: the target may already hold projects or users, which are deleted first;
     * without it, a target with any is refused (the rows SpecForge's migrations add on their own are always replaced).
     */
    public List<TableCount> copy(boolean replace) throws SQLException {
        String from = version(source, "source");
        String to = version(target, "target");
        if (!from.equals(to)) {
            throw new CopyRefused("the source database is at schema version " + from + " and the target at " + to
                    + ". Start the same SpecForge version on the source once (it updates its database), stop it, then copy.");
        }
        Map<String, String> targetTables = tables(target);
        Map<String, String> sourceTables = tables(source);
        targetTables.remove(HISTORY);
        List<String> missing = targetTables.keySet().stream().filter(t -> !sourceTables.containsKey(t)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new CopyRefused("the source database has no table " + String.join(", ", missing) + ": is it a SpecForge database?");
        }
        if (!replace) {
            for (String busy : List.of("project", "app_user")) {
                if (targetTables.containsKey(busy) && count(target, targetTables.get(busy)) > 0) {
                    throw new CopyRefused("the target database already has " + (busy.equals("project") ? "projects" : "users")
                            + ". Copy into an empty schema, or add --specforge.copy-from.replace=true to delete them first.");
                }
            }
        }

        List<String> order = parentsFirst(targetTables);
        boolean autoCommit = target.getAutoCommit();
        target.setAutoCommit(false);
        List<TableCount> counts = new ArrayList<>();
        try {
            List<String> reversed = new ArrayList<>(order);
            Collections.reverse(reversed);
            for (String t : reversed) {
                try (Statement st = target.createStatement()) {
                    st.executeUpdate("delete from " + quote(target, targetTables.get(t)));
                }
            }
            for (String t : order) {
                long copied = copyTable(sourceTables.get(t), targetTables.get(t));
                log.accept(String.format("  %-24s %8d rows", t, copied));
            }
            for (String t : order) {
                counts.add(new TableCount(t, count(source, sourceTables.get(t)), count(target, targetTables.get(t))));
            }
            List<TableCount> wrong = counts.stream().filter(c -> c.source() != c.target()).toList();
            if (!wrong.isEmpty()) {
                throw new SQLException("row counts differ after the copy: " + wrong);
            }
            target.commit();
        } catch (SQLException | RuntimeException e) {
            target.rollback();
            throw e;
        } finally {
            target.setAutoCommit(autoCommit);
        }
        return counts;
    }

    // ------------------------------------------------------------------ one table

    private long copyTable(String sourceTable, String targetTable) throws SQLException {
        List<Column> columns = columns(target, targetTable);
        Map<String, String> sourceColumns = new HashMap<>();
        try (ResultSet rs = source.getMetaData().getColumns(null, schema(source), sourceTable, null)) {
            while (rs.next()) sourceColumns.put(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT), rs.getString("COLUMN_NAME"));
        }
        List<String> select = new ArrayList<>();
        for (Column c : columns) {
            String name = sourceColumns.get(c.name());
            if (name == null) name = sourceColumns.get(sourceName(c.name()));
            if (name == null) throw new CopyRefused("the source table " + sourceTable + " has no column " + c.name());
            select.add(quote(source, name));
        }
        List<String> selfKeys = selfReferences(targetTable);
        List<String> names = new ArrayList<>();
        for (Column c : columns) names.add(quote(target, c.raw()));
        String insert = "insert into " + quote(target, targetTable) + " (" + String.join(", ", names) + ") values (" + String.join(", ", Collections.nCopies(columns.size(), "?")) + ")";
        long n = 0;
        try (Statement st = source.createStatement();
             ResultSet rs = st.executeQuery("select " + String.join(", ", select) + " from " + quote(source, sourceTable));
             PreparedStatement ps = target.prepareStatement(insert)) {
            if (selfKeys.isEmpty()) {
                while (rs.next()) {
                    bind(ps, columns, read(rs, columns));
                    if (++n % BATCH == 0) ps.executeBatch();
                }
            } else {
                for (Object[] row : parentsBeforeChildren(rs, columns, selfKeys)) {
                    bind(ps, columns, row);
                    if (++n % BATCH == 0) ps.executeBatch();
                }
            }
            if (n % BATCH != 0) ps.executeBatch();
        }
        return n;
    }

    /** The source's name for a target column the Oracle naming strategy renamed (cap_level → level). */
    private static String sourceName(String targetColumn) {
        return OracleNamingStrategy.RENAMED_COLUMNS.entrySet().stream().filter(e -> e.getValue().equals(targetColumn))
                .map(Map.Entry::getKey).findFirst().orElse(targetColumn);
    }

    private record Column(String name, String raw, int type, String typeName) {
    }

    private Object[] read(ResultSet rs, List<Column> columns) throws SQLException {
        Object[] row = new Object[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            int t = rs.getMetaData().getColumnType(i + 1);
            if (t == Types.TIMESTAMP || t == Types.TIMESTAMP_WITH_TIMEZONE || t == -101 /* Oracle TIMESTAMPTZ */) {
                // As Hibernate reads an Instant, so the same moment arrives whatever the column's type.
                OffsetDateTime odt;
                try {
                    odt = rs.getObject(i + 1, OffsetDateTime.class);
                } catch (SQLException e) {
                    Timestamp ts = rs.getTimestamp(i + 1);
                    odt = ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
                }
                row[i] = odt;
            } else if (t == Types.CLOB || t == Types.NCLOB) {
                row[i] = rs.getString(i + 1);
            } else {
                row[i] = rs.getObject(i + 1);
            }
        }
        return row;
    }

    private void bind(PreparedStatement ps, List<Column> columns, Object[] row) throws SQLException {
        for (int i = 0; i < columns.size(); i++) {
            Column c = columns.get(i);
            Object v = row[i];
            int p = i + 1;
            if (v == null) {
                // PostgreSQL reports uuid as OTHER and refuses a VARCHAR null in it; an untyped null fits.
                boolean uuidColumn = c.type() == Types.OTHER && c.typeName().equalsIgnoreCase("UUID");
                ps.setNull(p, uuidColumn ? Types.OTHER : c.type() == Types.OTHER ? Types.VARCHAR : c.type());
            } else if (c.type() == Types.BINARY || c.type() == Types.VARBINARY) {
                ps.setBytes(p, bytes(v));
            } else if (c.typeName().equalsIgnoreCase("UUID")) {
                ps.setObject(p, uuid(v));
            } else if (c.type() == Types.BOOLEAN || c.type() == Types.BIT) {
                ps.setBoolean(p, truth(v));
            } else if (v instanceof Boolean b) {
                ps.setInt(p, b ? 1 : 0);
            } else if (v instanceof OffsetDateTime odt) {
                ps.setObject(p, odt);
            } else if (c.type() == Types.CLOB || c.type() == Types.NCLOB) {
                ps.setString(p, v.toString());
            } else if (v instanceof java.util.UUID u) {
                ps.setString(p, u.toString());
            } else {
                ps.setObject(p, v);
            }
        }
        ps.addBatch();
    }

    private static byte[] bytes(Object v) {
        if (v instanceof byte[] b) return b;
        java.util.UUID u = uuid(v);
        return ByteBuffer.allocate(16).putLong(u.getMostSignificantBits()).putLong(u.getLeastSignificantBits()).array();
    }

    private static java.util.UUID uuid(Object v) {
        if (v instanceof java.util.UUID u) return u;
        if (v instanceof byte[] b && b.length == 16) {
            ByteBuffer buf = ByteBuffer.wrap(b);
            return new java.util.UUID(buf.getLong(), buf.getLong());
        }
        return java.util.UUID.fromString(v.toString());
    }

    private static boolean truth(Object v) {
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        return Boolean.parseBoolean(v.toString());
    }

    /** Rows of a table that refers to itself (a capability's parent), parents first. */
    private List<Object[]> parentsBeforeChildren(ResultSet rs, List<Column> columns, List<String> selfKeys) throws SQLException {
        int id = -1;
        List<Integer> parents = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals("id")) id = i;
            if (selfKeys.contains(columns.get(i).name())) parents.add(i);
        }
        List<Object[]> rows = new ArrayList<>();
        while (rs.next()) rows.add(read(rs, columns));
        if (id < 0) return rows;
        Map<String, Object[]> byId = new LinkedHashMap<>();
        for (Object[] r : rows) byId.put(key(r[id]), r);
        List<Object[]> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (Object[] r : rows) place(r, id, parents, byId, done, out, new HashSet<>());
        return out;
    }

    private static void place(Object[] r, int id, List<Integer> parents, Map<String, Object[]> byId, Set<String> done,
                              List<Object[]> out, Set<String> path) {
        String k = key(r[id]);
        if (done.contains(k) || !path.add(k)) return;
        for (int p : parents) {
            Object[] parent = r[p] == null ? null : byId.get(key(r[p]));
            if (parent != null) place(parent, id, parents, byId, done, out, path);
        }
        done.add(k);
        out.add(r);
    }

    private static String key(Object v) {
        return v == null ? "" : uuid(v).toString();
    }

    // ------------------------------------------------------------------ schema

    /** Lower-case table name → its name as the database has it. */
    private static Map<String, String> tables(Connection c) throws SQLException {
        Map<String, String> out = new TreeMap<>();
        try (ResultSet rs = c.getMetaData().getTables(null, schema(c), "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (!name.startsWith("BIN$")) out.put(name.toLowerCase(Locale.ROOT), name); // not Oracle's recycle bin
            }
        }
        return out;
    }

    private static List<Column> columns(Connection c, String table) throws SQLException {
        List<Column> out = new ArrayList<>();
        try (ResultSet rs = c.getMetaData().getColumns(null, schema(c), table, null)) {
            while (rs.next()) {
                String raw = rs.getString("COLUMN_NAME");
                out.add(new Column(raw.toLowerCase(Locale.ROOT), raw, rs.getInt("DATA_TYPE"), rs.getString("TYPE_NAME")));
            }
        }
        return out;
    }

    private List<String> selfReferences(String table) throws SQLException {
        List<String> out = new ArrayList<>();
        try (ResultSet rs = target.getMetaData().getImportedKeys(null, schema(target), table)) {
            while (rs.next()) {
                if (rs.getString("PKTABLE_NAME").equalsIgnoreCase(table)) out.add(rs.getString("FKCOLUMN_NAME").toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /** Tables ordered so that every table comes after the tables it refers to. */
    private List<String> parentsFirst(Map<String, String> tables) throws SQLException {
        Map<String, Set<String>> refersTo = new TreeMap<>();
        for (Map.Entry<String, String> t : tables.entrySet()) {
            Set<String> parents = new TreeSet<>();
            try (ResultSet rs = target.getMetaData().getImportedKeys(null, schema(target), t.getValue())) {
                while (rs.next()) {
                    String parent = rs.getString("PKTABLE_NAME").toLowerCase(Locale.ROOT);
                    if (!parent.equals(t.getKey()) && tables.containsKey(parent)) parents.add(parent);
                }
            }
            refersTo.put(t.getKey(), parents);
        }
        List<String> out = new ArrayList<>();
        Set<String> placed = new HashSet<>();
        while (out.size() < refersTo.size()) {
            boolean progress = false;
            for (Map.Entry<String, Set<String>> e : refersTo.entrySet()) {
                if (!placed.contains(e.getKey()) && placed.containsAll(e.getValue())) {
                    out.add(e.getKey());
                    placed.add(e.getKey());
                    progress = true;
                }
            }
            if (!progress) throw new IllegalStateException("tables refer to each other in a circle: " + refersTo);
        }
        return out;
    }

    /** The schema the connection works in: its user's on Oracle, PUBLIC on H2, public on PostgreSQL. */
    private static String schema(Connection c) throws SQLException {
        String s = c.getSchema();
        if (s == null && c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("oracle")) {
            s = c.getMetaData().getUserName();
        }
        return s;
    }

    private static String quote(Connection c, String name) throws SQLException {
        String q = c.getMetaData().getIdentifierQuoteString();
        return q == null || q.isBlank() ? name : q + name + q;
    }

    private static long count(Connection c, String table) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("select count(*) from " + quote(c, table))) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** The highest migration applied, e.g. "20". */
    private static String version(Connection c, String which) throws SQLException {
        String table = tables(c).get(HISTORY);
        if (table == null) throw new CopyRefused("the " + which + " database has no SpecForge schema (no " + HISTORY + ")");
        List<String> versions = new ArrayList<>();
        // Flyway names its table and columns in lower case, quoted, on every database.
        String versionColumn = quote(c, "version");
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("select " + versionColumn + " from " + quote(c, table) + " where " + quote(c, "success") + " = "
                     + (c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("oracle") ? "1" : "true")
                     + " and " + versionColumn + " is not null")) {
            while (rs.next()) versions.add(rs.getString(1));
        }
        return versions.stream().map(org.flywaydb.core.api.MigrationVersion::fromVersion).max(Comparator.naturalOrder())
                .map(org.flywaydb.core.api.MigrationVersion::getVersion).orElse("0");
    }
}
