package dev.specbuilder.database;

import dev.specbuilder.database.DbModel.*;
import dev.specbuilder.domain.*;
import dev.specbuilder.generator.SnapshotService;
import dev.specbuilder.generator.code.CodeGenerator;
import dev.specbuilder.repository.DbTableRepository;
import dev.specbuilder.repository.DbViewRepository;
import dev.specbuilder.repository.PayloadRepository;
import dev.specbuilder.service.ProjectService;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.regex.Pattern;

/**
 * A project's database design: tables (columns, primary keys, unique columns, defaults, links to other tables, indexes),
 * views, and the database it is for. Saving checks a table or view on its own; {@link #view} also lists problems across
 * the design (a link to a column that is gone, a table without a primary key, a reserved word as a name).
 */
@Service
@Transactional
public class DatabaseService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DatabaseService.class);

    public record TableView(UUID id, int position, String name, String description, String object, List<ColumnDef> columns,
                            List<IndexDef> indexes, List<String> referencedBy) {
    }

    public record ViewView(UUID id, int position, String name, String description, String from, List<JoinDef> joins,
                           List<ViewColumnDef> columns, String where, String sql, String select) {
    }

    public record Problem(String severity, String where, String message) {
    }

    public record DialectOption(DbDialect dialect, String label) {
    }

    public record DatabaseView(DbDialect dialect, List<DialectOption> dialects, List<TableView> tables, List<ViewView> views,
                               List<Problem> problems) {
    }

    public record DialectRequest(DbDialect dialect) {
    }

    /** {@code objects}: the objects to make tables for; left out, the objects the project's Persist rules save. */
    public record FromObjects(List<String> objects) {
    }

    public record FromObjectsResult(List<String> created, List<String> skipped, DatabaseView database) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,127}");
    /** Words some of the four databases reserve; a name like these needs quoting there, so it is flagged. */
    private static final Set<String> RESERVED = Set.of("user", "order", "group", "select", "table", "view", "from", "where", "date",
            "level", "comment", "size", "number", "desc", "key", "index", "check", "column", "default", "range", "rows", "row",
            "session", "uid", "file", "mode", "access", "audit", "resource", "values", "limit", "offset", "primary", "references");

    private final DbTableRepository tables;
    private final DbViewRepository views;
    private final ProjectService projects;
    private final PayloadRepository payloads;
    private final SnapshotService snapshots;
    private final CodeGenerator code;

    public DatabaseService(DbTableRepository tables, DbViewRepository views, ProjectService projects, PayloadRepository payloads,
                           @Lazy SnapshotService snapshots, @Lazy CodeGenerator code) {
        this.tables = tables;
        this.views = views;
        this.projects = projects;
        this.payloads = payloads;
        this.snapshots = snapshots;
        this.code = code;
    }

    // ================================================================== reading

    /** The design as stored (for the snapshot, the export and the DDL). */
    @Transactional(readOnly = true)
    public Design design(UUID projectId) {
        Project p = projects.require(projectId);
        return new Design(p.getDbDialect(),
                tables.findByProjectIdOrderByPositionAscNameAsc(projectId).stream().map(t -> read(t.getDefinition(), TableDef.class)).toList(),
                views.findByProjectIdOrderByPositionAscNameAsc(projectId).stream().map(v -> read(v.getDefinition(), ViewDef.class)).toList());
    }

    @Transactional(readOnly = true)
    public DatabaseView view(UUID projectId) {
        Project p = projects.require(projectId);
        Design design = design(projectId);
        List<TableView> tableViews = new ArrayList<>();
        for (DbTable t : tables.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
            TableDef d = read(t.getDefinition(), TableDef.class);
            List<String> referencedBy = new ArrayList<>();
            for (TableDef o : design.tables()) {
                for (ColumnDef c : o.columns()) {
                    if (c.isForeignKey() && c.references().equalsIgnoreCase(d.name())) referencedBy.add(o.name() + "." + c.name());
                }
            }
            tableViews.add(new TableView(t.getId(), t.getPosition(), d.name(), d.description(), d.object(), d.columns(), d.indexes(), referencedBy));
        }
        List<ViewView> viewViews = views.findByProjectIdOrderByPositionAscNameAsc(projectId).stream().map(v -> {
            ViewDef d = read(v.getDefinition(), ViewDef.class);
            return new ViewView(v.getId(), v.getPosition(), d.name(), d.description(), d.from(), d.joins(), d.columns(), d.where(), d.sql(), DdlWriter.select(d));
        }).toList();
        List<DialectOption> dialects = Arrays.stream(DbDialect.values()).map(d -> new DialectOption(d, d.label())).toList();
        return new DatabaseView(p.getDbDialect(), dialects, tableViews, viewViews, problems(design, objects(projectId)));
    }

    @Transactional(readOnly = true)
    public String ddl(UUID projectId, DbDialect dialect) {
        Project p = projects.require(projectId);
        return DdlWriter.write(design(projectId), dialect == null ? p.getDbDialect() : dialect, p.getName());
    }

    // ================================================================== the database

    public DatabaseView setDialect(UUID projectId, DialectRequest request) {
        if (request == null || request.dialect() == null) throw ValidationErrors.single("dialect", "choose Oracle, MariaDB, PostgreSQL or MySQL");
        Project p = projects.require(projectId);
        p.setDbDialect(request.dialect());
        p.touch();
        return view(projectId);
    }

    // ================================================================== tables

    public TableView createTable(UUID projectId, TableDef request) {
        Project project = projects.require(projectId);
        DbTable t = new DbTable(project);
        t.setPosition(tables.findByProjectIdOrderByPositionAscNameAsc(projectId).size());
        TableDef def = checkTable(projectId, null, request);
        t.setName(def.name());
        t.setDefinition(write(def));
        tables.save(t);
        project.touch();
        return table(projectId, t.getId());
    }

    public TableView updateTable(UUID projectId, UUID id, TableDef request) {
        DbTable t = requireTable(projectId, id);
        TableDef before = read(t.getDefinition(), TableDef.class);
        TableDef def = checkTable(projectId, id, request);
        if (!before.name().equals(def.name())) renameTable(projectId, id, before.name(), def.name());
        t.setName(def.name());
        t.setDefinition(write(def));
        t.getProject().touch();
        return table(projectId, id);
    }

    public void deleteTable(UUID projectId, UUID id) {
        DbTable t = requireTable(projectId, id);
        TableDef def = read(t.getDefinition(), TableDef.class);
        List<String> users = new ArrayList<>();
        for (DbTable o : tables.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
            if (o.getId().equals(id)) continue;
            for (ColumnDef c : read(o.getDefinition(), TableDef.class).columns()) {
                if (c.isForeignKey() && c.references().equalsIgnoreCase(def.name())) users.add(o.getName() + "." + c.name());
            }
        }
        for (DbView v : views.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
            ViewDef d = read(v.getDefinition(), ViewDef.class);
            if (def.name().equalsIgnoreCase(d.from()) || d.joins().stream().anyMatch(j -> def.name().equalsIgnoreCase(j.table()))) users.add("view " + v.getName());
        }
        if (!users.isEmpty()) {
            throw ValidationErrors.single("name", def.name() + " is used by " + String.join(", ", users) + ": remove those links first");
        }
        t.getProject().touch();
        tables.delete(t);
    }

    private TableView table(UUID projectId, UUID id) {
        return view(projectId).tables().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    /** Validates a table on its own, and returns it tidied (trimmed names, defaults for sizes). */
    private TableDef checkTable(UUID projectId, UUID id, TableDef t) {
        ValidationErrors errors = new ValidationErrors();
        if (t == null) throw ValidationErrors.single("name", "is required");
        String name = ValidationErrors.trimToNull(t.name());
        checkName(errors, "name", name);
        if (name != null) {
            for (DbTable o : tables.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
                if (!o.getId().equals(id) && o.getName().equalsIgnoreCase(name)) errors.add("name", "there is already a table called " + o.getName());
            }
            for (DbView v : views.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
                if (v.getName().equalsIgnoreCase(name)) errors.add("name", "there is already a view called " + v.getName());
            }
        }
        String description = ValidationErrors.trimToNull(t.description());
        errors.maxLength("description", description, 2000);
        String object = ValidationErrors.trimToNull(t.object());
        Map<String, Payload> objects = objects(projectId);
        Payload payload = object == null ? null : objects.get(object);
        if (object != null && payload == null) errors.add("object", "there is no object " + object + " in this project");

        // The other tables, as saved (and this one as it will be), for links.
        Map<String, TableDef> others = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (DbTable o : tables.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
            if (!o.getId().equals(id)) others.put(o.getName(), read(o.getDefinition(), TableDef.class));
        }
        if (t.columns().isEmpty()) errors.add("columns", "add at least one column");
        List<ColumnDef> columns = new ArrayList<>();
        Set<String> seen = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> fields = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < t.columns().size(); i++) {
            ColumnDef c = t.columns().get(i);
            String at = "columns[" + i + "]";
            String cn = c == null ? null : ValidationErrors.trimToNull(c.name());
            checkName(errors, at + ".name", cn);
            if (cn != null && !seen.add(cn)) errors.add(at + ".name", "another column is called " + cn);
            if (c == null || c.type() == null) { errors.add(at + ".type", "choose a type"); continue; }
            Integer length = c.length(), scale = c.scale();
            if (c.type() == ColumnType.VARCHAR || c.type() == ColumnType.CHAR) {
                if (length == null) length = c.type() == ColumnType.CHAR ? 1 : 255;
                if (length < 1 || length > 4000) errors.add(at + ".length", "use 1 to 4000 characters");
                scale = null;
            } else if (c.type() == ColumnType.DECIMAL) {
                if (length == null) length = 19;
                if (scale == null) scale = 2;
                if (length < 1 || length > 38) errors.add(at + ".length", "precision is 1 to 38 digits");
                if (scale < 0 || scale > length) errors.add(at + ".scale", "scale is 0 to the precision");
            } else {
                length = null;
                scale = null;
            }
            String field = ValidationErrors.trimToNull(c.field());
            if (field != null) {
                if (payload == null) errors.add(at + ".field", "link the table to an object first");
                else if (payload.getFields().stream().noneMatch(f -> f.getName().equals(field))) errors.add(at + ".field", object + " has no field " + field);
                else if (!fields.add(field)) errors.add(at + ".field", "another column already stores " + field);
            }
            String refTable = ValidationErrors.trimToNull(c.references());
            String refColumn = ValidationErrors.trimToNull(c.referencesColumn());
            OnDelete onDelete = c.onDelete();
            if (refTable != null) {
                TableDef target = refTable.equalsIgnoreCase(name) ? t : others.get(refTable);
                if (target == null) errors.add(at + ".references", "there is no table " + refTable);
                else {
                    refTable = target.name();
                    if (refColumn == null && target.primaryKey().size() == 1) refColumn = target.primaryKey().get(0).name();
                    String rc = refColumn;
                    if (rc == null) errors.add(at + ".referencesColumn", "choose the column of " + target.name() + " it points to");
                    else if (target.columns().stream().noneMatch(x -> x.name() != null && x.name().equalsIgnoreCase(rc))) {
                        errors.add(at + ".referencesColumn", target.name() + " has no column " + rc);
                    }
                }
                if (onDelete == OnDelete.SET_NULL && Boolean.FALSE.equals(c.nullable())) {
                    errors.add(at + ".onDelete", "SET NULL needs a column that can be empty");
                }
            } else {
                refColumn = null;
                onDelete = null;
            }
            String defaultValue = ValidationErrors.trimToNull(c.defaultValue());
            errors.maxLength(at + ".defaultValue", defaultValue, 200);
            errors.maxLength(at + ".description", c.description(), 1000);
            columns.add(new ColumnDef(cn, c.type(), length, scale, c.isPrimaryKey() ? Boolean.FALSE : c.nullable() == null ? Boolean.TRUE : c.nullable(),
                    c.isPrimaryKey(), c.isUnique(), defaultValue, ValidationErrors.trimToNull(c.description()), field, refTable, refColumn,
                    onDelete == OnDelete.NO_ACTION ? null : onDelete));
        }
        List<IndexDef> indexes = new ArrayList<>();
        for (int i = 0; i < t.indexes().size(); i++) {
            IndexDef x = t.indexes().get(i);
            String at = "indexes[" + i + "]";
            List<String> cols = x == null || x.columns() == null ? List.of() : x.columns().stream().map(String::strip).filter(s -> !s.isEmpty()).toList();
            if (cols.isEmpty()) errors.add(at + ".columns", "choose its columns");
            for (String col : cols) if (!seen.contains(col)) errors.add(at + ".columns", "there is no column " + col);
            String iname = x == null ? null : ValidationErrors.trimToNull(x.name());
            if (iname != null) checkName(errors, at + ".name", iname);
            indexes.add(new IndexDef(iname, cols, x != null && x.isUnique()));
        }
        errors.throwIfAny();
        return new TableDef(name, description, object, columns, indexes);
    }

    /** A table's new name, wherever the design names it: links from other tables, and views. */
    private void renameTable(UUID projectId, UUID id, String from, String to) {
        for (DbTable o : tables.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
            if (o.getId().equals(id)) continue;
            TableDef d = read(o.getDefinition(), TableDef.class);
            boolean changed = false;
            List<ColumnDef> cols = new ArrayList<>();
            for (ColumnDef c : d.columns()) {
                if (c.isForeignKey() && c.references().equalsIgnoreCase(from)) {
                    c = new ColumnDef(c.name(), c.type(), c.length(), c.scale(), c.nullable(), c.primaryKey(), c.unique(), c.defaultValue(),
                            c.description(), c.field(), to, c.referencesColumn(), c.onDelete());
                    changed = true;
                }
                cols.add(c);
            }
            if (changed) o.setDefinition(write(new TableDef(d.name(), d.description(), d.object(), cols, d.indexes())));
        }
        Pattern qualified = Pattern.compile("(?i)\\b" + Pattern.quote(from) + "\\.");
        for (DbView v : views.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
            ViewDef d = read(v.getDefinition(), ViewDef.class);
            java.util.function.UnaryOperator<String> q = s -> s == null ? null : qualified.matcher(s).replaceAll(to + ".");
            java.util.function.UnaryOperator<String> t = s -> s != null && s.equalsIgnoreCase(from) ? to : s;
            ViewDef renamed = new ViewDef(d.name(), d.description(), t.apply(d.from()),
                    d.joins().stream().map(j -> new JoinDef(j.type(), t.apply(j.table()), q.apply(j.leftColumn()), j.rightColumn())).toList(),
                    d.columns().stream().map(c -> new ViewColumnDef(q.apply(c.expression()), c.alias())).toList(), q.apply(d.where()),
                    d.custom() ? Pattern.compile("(?i)\\b" + Pattern.quote(from) + "\\b").matcher(d.sql()).replaceAll(to) : d.sql());
            v.setDefinition(write(renamed));
        }
    }

    // ================================================================== views

    public ViewView createView(UUID projectId, ViewDef request) {
        Project project = projects.require(projectId);
        DbView v = new DbView(project);
        v.setPosition(views.findByProjectIdOrderByPositionAscNameAsc(projectId).size());
        ViewDef def = checkView(projectId, null, request);
        v.setName(def.name());
        v.setDefinition(write(def));
        views.save(v);
        project.touch();
        return viewOf(projectId, v.getId());
    }

    public ViewView updateView(UUID projectId, UUID id, ViewDef request) {
        DbView v = requireView(projectId, id);
        ViewDef def = checkView(projectId, id, request);
        v.setName(def.name());
        v.setDefinition(write(def));
        v.getProject().touch();
        return viewOf(projectId, id);
    }

    public void deleteView(UUID projectId, UUID id) {
        DbView v = requireView(projectId, id);
        v.getProject().touch();
        views.delete(v);
    }

    private ViewView viewOf(UUID projectId, UUID id) {
        return view(projectId).views().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    private ViewDef checkView(UUID projectId, UUID id, ViewDef v) {
        ValidationErrors errors = new ValidationErrors();
        if (v == null) throw ValidationErrors.single("name", "is required");
        String name = ValidationErrors.trimToNull(v.name());
        checkName(errors, "name", name);
        if (name != null) {
            for (DbView o : views.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
                if (!o.getId().equals(id) && o.getName().equalsIgnoreCase(name)) errors.add("name", "there is already a view called " + o.getName());
            }
            for (DbTable t : tables.findByProjectIdOrderByPositionAscNameAsc(projectId)) {
                if (t.getName().equalsIgnoreCase(name)) errors.add("name", "there is already a table called " + t.getName());
            }
        }
        String sql = ValidationErrors.trimToNull(v.sql());
        errors.maxLength("sql", sql, 20000);
        Map<String, TableDef> all = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        tables.findByProjectIdOrderByPositionAscNameAsc(projectId).forEach(t -> all.put(t.getName(), read(t.getDefinition(), TableDef.class)));
        String from = ValidationErrors.trimToNull(v.from());
        List<JoinDef> joins = new ArrayList<>();
        List<ViewColumnDef> columns = new ArrayList<>();
        if (sql != null) {
            if (!sql.toLowerCase(Locale.ROOT).matches("(?s)\\s*(select|with)\\b.*")) errors.add("sql", "write a SELECT statement");
        } else {
            if (from == null) errors.add("from", "choose the table the view starts from");
            else if (!all.containsKey(from)) errors.add("from", "there is no table " + from);
            else from = all.get(from).name();
            Set<String> inView = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            if (from != null) inView.add(from);
            for (int i = 0; i < v.joins().size(); i++) {
                JoinDef j = v.joins().get(i);
                String at = "joins[" + i + "]";
                String table = j == null ? null : ValidationErrors.trimToNull(j.table());
                if (table == null || !all.containsKey(table)) { errors.add(at + ".table", table == null ? "choose a table" : "there is no table " + table); continue; }
                table = all.get(table).name();
                String left = ValidationErrors.trimToNull(j.leftColumn()), right = ValidationErrors.trimToNull(j.rightColumn());
                String leftProblem = qualifiedProblem(left, inView, all);
                if (leftProblem != null) errors.add(at + ".leftColumn", leftProblem);
                TableDef jt = all.get(table);
                if (right == null || jt.columns().stream().noneMatch(c -> c.name().equalsIgnoreCase(right))) errors.add(at + ".rightColumn", table + " has no column " + right);
                inView.add(table);
                joins.add(new JoinDef(j.type() == null ? JoinType.INNER : j.type(), table, left, right));
            }
            if (v.columns().isEmpty()) errors.add("columns", "choose the columns the view shows");
            for (int i = 0; i < v.columns().size(); i++) {
                ViewColumnDef c = v.columns().get(i);
                String expr = c == null ? null : ValidationErrors.trimToNull(c.expression());
                String at = "columns[" + i + "]";
                if (expr == null) { errors.add(at + ".expression", "is required"); continue; }
                if (expr.matches("[A-Za-z][A-Za-z0-9_]*\\.[A-Za-z][A-Za-z0-9_]*")) {
                    String problem = qualifiedProblem(expr, inView, all);
                    if (problem != null) errors.add(at + ".expression", problem);
                }
                String alias = ValidationErrors.trimToNull(c.alias());
                if (alias != null) checkName(errors, at + ".alias", alias);
                columns.add(new ViewColumnDef(expr, alias));
            }
        }
        String description = ValidationErrors.trimToNull(v.description());
        errors.maxLength("description", description, 2000);
        errors.throwIfAny();
        return new ViewDef(name, description, sql == null ? from : ValidationErrors.trimToNull(v.from()), sql == null ? joins : List.of(),
                sql == null ? columns : List.of(), sql == null ? ValidationErrors.trimToNull(v.where()) : null, sql);
    }

    /** "table.column" where the table is in the view and has the column; null when fine. */
    private static String qualifiedProblem(String qualified, Set<String> inView, Map<String, TableDef> all) {
        if (qualified == null || !qualified.contains(".")) return "write it as table.column";
        String[] parts = qualified.split("\\.", 2);
        if (!inView.contains(parts[0])) return parts[0] + " is not in the view (yet)";
        TableDef t = all.get(parts[0]);
        if (t == null || t.columns().stream().noneMatch(c -> c.name().equalsIgnoreCase(parts[1]))) return parts[0] + " has no column " + parts[1];
        return null;
    }

    // ================================================================== from objects

    /**
     * Tables for objects: one per object, a column per field (the "id" field, or a new id, as the primary key), a link to
     * the table of an object it holds, and, for a list of objects it holds, a link from their table back to it. Objects
     * that already have a table are left alone. Nested data with no table of its own goes into a JSON column.
     */
    public FromObjectsResult fromObjects(UUID projectId, FromObjects request) {
        Map<String, Payload> objects = objects(projectId);
        List<String> wanted = request == null || request.objects() == null || request.objects().isEmpty() ? persisted(projectId) : request.objects();
        if (wanted.isEmpty()) throw ValidationErrors.single("objects", "no Persist rule saves an object yet: choose the objects");
        for (String o : wanted) if (!objects.containsKey(o)) throw ValidationErrors.single("objects", "there is no object " + o);
        Design existing = design(projectId);
        Set<String> linked = new TreeSet<>();
        existing.tables().forEach(t -> { if (t.object() != null) linked.add(t.object()); });
        Map<String, String> tableOf = new LinkedHashMap<>();
        List<String> created = new ArrayList<>(), skipped = new ArrayList<>();
        Set<String> takenNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        existing.tables().forEach(t -> takenNames.add(t.name()));
        existing.views().forEach(v -> takenNames.add(v.name()));
        existing.tables().forEach(t -> { if (t.object() != null) tableOf.put(t.object(), t.name()); });
        for (String o : wanted) {
            if (linked.contains(o)) { skipped.add(o + " (already has the table " + tableOf.get(o) + ")"); continue; }
            String base = snake(o), name = base;
            for (int n = 2; takenNames.contains(name); n++) name = base + "_" + n;
            takenNames.add(name);
            tableOf.put(o, name);
        }
        // First the columns, then the links (they need every table's key).
        Map<String, List<ColumnDef>> columns = new LinkedHashMap<>();
        Map<String, ColumnDef> keys = new HashMap<>();
        for (String o : wanted) {
            if (linked.contains(o)) continue;
            Payload p = objects.get(o);
            List<ColumnDef> cols = new ArrayList<>();
            PayloadField idField = keyField(p);
            ColumnDef key = idField != null
                    ? new ColumnDef(snake(idField.getName()), scalar(idField).type(), scalar(idField).length(), scalar(idField).scale(), false, true,
                    false, null, idField.getDescription(), idField.getName(), null, null, null)
                    : new ColumnDef("id", ColumnType.UUID, null, null, false, true, false, null, "Identifies the " + o, null, null, null, null);
            cols.add(key);
            keys.put(o, key);
            columns.put(o, cols);
        }
        existing.tables().forEach(t -> { if (t.object() != null && !t.primaryKey().isEmpty()) keys.putIfAbsent(t.object(), t.primaryKey().get(0)); });
        for (String o : columns.keySet()) {
            Payload p = objects.get(o);
            List<ColumnDef> cols = columns.get(o);
            PayloadField keyField = keyField(p);
            for (PayloadField f : p.getFields()) {
                if (f == keyField) continue;
                if (f.getType() == FieldType.OBJECT && f.getRefPayload() != null && tableOf.containsKey(f.getRefPayload().getName())) {
                    String ref = f.getRefPayload().getName();
                    ColumnDef k = keys.get(ref);
                    add(cols, new ColumnDef(snake(f.getName()) + "_id", k.type(), k.length(), k.scale(), !f.isRequired(), false, false, null,
                            "The " + ref + " (" + f.getName() + ")", null, tableOf.get(ref), k.name(), null));
                } else if (f.getType() == FieldType.ARRAY && f.getItemType() == FieldType.OBJECT && f.getRefPayload() != null
                        && columns.containsKey(f.getRefPayload().getName())) {
                    // One-to-many: the items' table points back here.
                    List<ColumnDef> child = columns.get(f.getRefPayload().getName());
                    ColumnDef k = keys.get(o);
                    String back = snake(o) + "_id";
                    if (child.stream().noneMatch(c -> c.isForeignKey() && c.references().equals(tableOf.get(o)))) {
                        add(child, new ColumnDef(back, k.type(), k.length(), k.scale(), true, false, false, null, "The " + o + " it belongs to ("
                                + f.getName() + ")", null, tableOf.get(o), k.name(), OnDelete.CASCADE));
                    }
                } else if (f.getType() == FieldType.OBJECT || f.getType() == FieldType.ARRAY) {
                    add(cols, new ColumnDef(snake(f.getName()), ColumnType.JSON, null, null, true, false, false, null,
                            (f.getDescription() == null ? "" : f.getDescription() + " ") + "(nested data, as JSON)", null, null, null, null));
                } else {
                    ColumnDef s = scalar(f);
                    add(cols, new ColumnDef(snake(f.getName()), s.type(), s.length(), s.scale(), !f.isRequired(), false, false, null,
                            f.getDescription(), f.getName(), null, null, null));
                }
            }
        }
        // Save without links, then with them, so tables can point at each other in any order.
        Map<String, UUID> ids = new LinkedHashMap<>();
        for (Map.Entry<String, List<ColumnDef>> e : columns.entrySet()) {
            List<ColumnDef> plain = e.getValue().stream().map(c -> new ColumnDef(c.name(), c.type(), c.length(), c.scale(), c.nullable(),
                    c.primaryKey(), c.unique(), c.defaultValue(), c.description(), c.field(), null, null, null)).toList();
            ids.put(e.getKey(), createTable(projectId, new TableDef(tableOf.get(e.getKey()), objects.get(e.getKey()).getDescription(), e.getKey(), plain, List.of())).id());
            created.add(tableOf.get(e.getKey()));
        }
        for (Map.Entry<String, List<ColumnDef>> e : columns.entrySet()) {
            if (e.getValue().stream().anyMatch(ColumnDef::isForeignKey)) {
                List<IndexDef> indexes = e.getValue().stream().filter(ColumnDef::isForeignKey)
                        .map(c -> new IndexDef(null, List.of(c.name()), false)).toList();
                updateTable(projectId, ids.get(e.getKey()), new TableDef(tableOf.get(e.getKey()), objects.get(e.getKey()).getDescription(), e.getKey(),
                        e.getValue(), indexes));
            }
        }
        log.info("Database design made from objects: {} table(s) created {}, {} skipped {}", created.size(), created, skipped.size(), skipped);
        return new FromObjectsResult(created, skipped, view(projectId));
    }

    /** The objects the project's Persist rules save (the generated entities' objects). */
    @Transactional(readOnly = true)
    public List<String> persisted(UUID projectId) {
        Project p = projects.require(projectId);
        String suffix = p.getDtoSuffix() == null ? "" : p.getDtoSuffix();
        Set<String> names = objects(projectId).keySet();
        List<String> out = new ArrayList<>();
        for (var e : code.model(snapshots.load(projectId)).entities()) {
            if (e.sourceType() == null) continue;
            String n = !suffix.isEmpty() && e.sourceType().endsWith(suffix) && names.contains(e.sourceType().substring(0, e.sourceType().length() - suffix.length()))
                    ? e.sourceType().substring(0, e.sourceType().length() - suffix.length()) : e.sourceType();
            if (names.contains(n) && !out.contains(n)) out.add(n);
        }
        return out;
    }

    /** The field that identifies an object's records: "id", or else its first required field named like qrId or paymentId. */
    static PayloadField keyField(Payload p) {
        return p.getFields().stream().filter(f -> f.getName().equals("id") && f.getType().isScalar()).findFirst()
                .or(() -> p.getFields().stream().filter(f -> f.getType().isScalar() && f.isRequired() && f.getName().endsWith("Id")
                        && f.getName().length() > 2).findFirst())
                .orElse(null);
    }

    /**
     * Adds a column. When one of that name is there already: a field (e.g. merchantId) and a link (the merchant object)
     * of the same type become one column that stores the field and links; otherwise the new one gets a free name.
     */
    private static void add(List<ColumnDef> cols, ColumnDef c) {
        for (int i = 0; i < cols.size(); i++) {
            ColumnDef o = cols.get(i);
            if (!o.name().equals(c.name())) continue;
            if (o.type() == c.type() && Objects.equals(o.length(), c.length()) && o.isForeignKey() != c.isForeignKey() && !o.isPrimaryKey()) {
                ColumnDef link = o.isForeignKey() ? o : c, value = o.isForeignKey() ? c : o;
                cols.set(i, new ColumnDef(o.name(), o.type(), o.length(), o.scale(), value.isNullable() && link.isNullable(), false, false, null,
                        value.description() != null ? value.description() : link.description(), value.field(), link.references(),
                        link.referencesColumn(), link.onDelete()));
                return;
            }
            String base = c.name();
            String name = base;
            for (int n = 2; true; n++) {
                String candidate = base + "_" + n;
                if (cols.stream().noneMatch(x -> x.name().equals(candidate))) { name = candidate; break; }
            }
            cols.add(new ColumnDef(name, c.type(), c.length(), c.scale(), c.nullable(), c.primaryKey(), c.unique(), c.defaultValue(),
                    c.description(), c.field(), c.references(), c.referencesColumn(), c.onDelete()));
            return;
        }
        cols.add(c);
    }

    private static ColumnDef scalar(PayloadField f) {
        ColumnType type;
        Integer length = null, scale = null;
        switch (f.getType()) {
            case STRING -> {
                String format = f.getFormat() == null ? "" : f.getFormat().toLowerCase(Locale.ROOT);
                if (format.equals("uuid")) type = ColumnType.UUID;
                else if (format.equals("date")) type = ColumnType.DATE;
                else if (format.equals("date-time")) type = ColumnType.TIMESTAMP;
                else {
                    type = ColumnType.VARCHAR;
                    int longestEnum = f.getEnumValues().stream().mapToInt(String::length).max().orElse(0);
                    length = f.getMaxLength() != null ? f.getMaxLength() : longestEnum > 0 ? Math.max(longestEnum, 10) : 255;
                    if (length > 4000) { type = ColumnType.TEXT; length = null; }
                }
            }
            case INTEGER -> type = ColumnType.INTEGER;
            case LONG -> type = ColumnType.BIGINT;
            case NUMBER -> { type = ColumnType.DECIMAL; length = 19; scale = 4; }
            case DECIMAL -> { type = ColumnType.DECIMAL; length = 19; scale = 2; }
            case BOOLEAN -> type = ColumnType.BOOLEAN;
            case DATE -> type = ColumnType.DATE;
            case DATE_TIME -> type = ColumnType.TIMESTAMP;
            case UUID -> type = ColumnType.UUID;
            default -> type = ColumnType.JSON;
        }
        return new ColumnDef(null, type, length, scale, null, null, null, null, null, null, null, null, null);
    }

    /** "QrCode" → "qr_code"; "paymentId" → "payment_id". */
    public static String snake(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").replaceAll("([A-Z])([A-Z][a-z])", "$1_$2").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_]", "_");
    }

    // ================================================================== import

    /** Replaces the whole design (import, approval): tables first without links, then with them; then views. */
    public void load(UUID projectId, Design design) {
        if (design == null) return;
        Project p = projects.require(projectId);
        p.setDbDialect(design.dialect());
        Map<String, UUID> ids = new LinkedHashMap<>();
        for (int i = 0; i < design.tables().size(); i++) {
            TableDef t = design.tables().get(i);
            List<ColumnDef> plain = t.columns().stream().map(c -> new ColumnDef(c.name(), c.type(), c.length(), c.scale(), c.nullable(),
                    c.primaryKey(), c.unique(), c.defaultValue(), c.description(), c.field(), null, null, null)).toList();
            try {
                ids.put(t.name(), createTable(projectId, new TableDef(t.name(), t.description(), t.object(), plain, t.indexes())).id());
            } catch (dev.specbuilder.validation.ValidationException e) {
                throw prefix(e, "database.tables[" + i + "]");
            }
        }
        for (int i = 0; i < design.tables().size(); i++) {
            TableDef t = design.tables().get(i);
            if (t.columns().stream().anyMatch(ColumnDef::isForeignKey)) {
                try {
                    updateTable(projectId, ids.get(t.name()), t);
                } catch (dev.specbuilder.validation.ValidationException e) {
                    throw prefix(e, "database.tables[" + i + "]");
                }
            }
        }
        for (int i = 0; i < design.views().size(); i++) {
            try {
                createView(projectId, design.views().get(i));
            } catch (dev.specbuilder.validation.ValidationException e) {
                throw prefix(e, "database.views[" + i + "]");
            }
        }
    }

    private static dev.specbuilder.validation.ValidationException prefix(dev.specbuilder.validation.ValidationException e, String at) {
        return new dev.specbuilder.validation.ValidationException(e.errors().stream()
                .map(err -> new ValidationErrors.FieldError(at + "." + err.field(), err.message())).toList());
    }

    // ================================================================== problems

    /** What is wrong or risky across the design: none of it stops saving. */
    static List<Problem> problems(Design d, Map<String, Payload> objects) {
        List<Problem> out = new ArrayList<>();
        Map<String, TableDef> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        d.tables().forEach(t -> byName.put(t.name(), t));
        for (TableDef t : d.tables()) {
            if (t.primaryKey().isEmpty()) out.add(new Problem("WARNING", t.name(), "has no primary key"));
            if (RESERVED.contains(t.name().toLowerCase(Locale.ROOT))) out.add(new Problem("WARNING", t.name(), "is a reserved word in some databases: choose another name"));
            if (t.object() != null && !objects.containsKey(t.object())) out.add(new Problem("ERROR", t.name(), "its object " + t.object() + " no longer exists"));
            Payload p = t.object() == null ? null : objects.get(t.object());
            for (ColumnDef c : t.columns()) {
                String at = t.name() + "." + c.name();
                if (RESERVED.contains(c.name().toLowerCase(Locale.ROOT))) out.add(new Problem("WARNING", at, "is a reserved word in some databases: choose another name"));
                if (c.field() != null && p != null && p.getFields().stream().noneMatch(f -> f.getName().equals(c.field()))) {
                    out.add(new Problem("ERROR", at, "stores the field " + c.field() + ", which " + t.object() + " no longer has"));
                }
                if (!c.isForeignKey()) continue;
                TableDef target = byName.get(c.references());
                if (target == null) { out.add(new Problem("ERROR", at, "points to the table " + c.references() + ", which no longer exists")); continue; }
                ColumnDef rc = target.columns().stream().filter(x -> x.name().equalsIgnoreCase(c.referencesColumn())).findFirst().orElse(null);
                if (rc == null) { out.add(new Problem("ERROR", at, "points to " + target.name() + "." + c.referencesColumn() + ", which no longer exists")); continue; }
                if (!rc.isPrimaryKey() && !rc.isUnique()) out.add(new Problem("WARNING", at, "points to " + target.name() + "." + rc.name() + ", which is neither the primary key nor unique"));
                if (rc.type() != c.type() || !Objects.equals(rc.length(), c.length())) {
                    out.add(new Problem("WARNING", at, "is " + describe(c) + " but " + target.name() + "." + rc.name() + " is " + describe(rc)));
                }
            }
        }
        for (ViewDef v : d.views()) {
            if (v.custom()) continue;
            Set<String> in = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            if (v.from() != null) in.add(v.from());
            v.joins().forEach(j -> in.add(j.table()));
            for (String t : in) if (!byName.containsKey(t)) out.add(new Problem("ERROR", v.name(), "uses the table " + t + ", which no longer exists"));
            for (ViewColumnDef c : v.columns()) {
                if (c.expression().matches("[A-Za-z][A-Za-z0-9_]*\\.[A-Za-z][A-Za-z0-9_]*")) {
                    String problem = qualifiedProblem(c.expression(), in, byName);
                    if (problem != null && byName.containsKey(c.expression().split("\\.")[0])) out.add(new Problem("ERROR", v.name(), c.expression() + ": " + problem));
                }
            }
        }
        return out;
    }

    private static String describe(ColumnDef c) {
        return c.type().name().toLowerCase(Locale.ROOT) + (c.length() == null ? "" : "(" + c.length() + (c.scale() == null ? "" : ", " + c.scale()) + ")");
    }

    // ================================================================== helpers

    private static void checkName(ValidationErrors errors, String field, String name) {
        if (name == null) errors.add(field, "is required");
        else if (!NAME.matcher(name).matches()) errors.add(field, "use letters, digits and _, starting with a letter, at most 128");
    }

    private Map<String, Payload> objects(UUID projectId) {
        Map<String, Payload> out = new TreeMap<>();
        payloads.findByProjectId(projectId).forEach(p -> out.put(p.getName(), p));
        return out;
    }

    private DbTable requireTable(UUID projectId, UUID id) {
        return tables.findById(id).filter(t -> t.getProject().getId().equals(projectId)).orElseThrow(() -> new NotFoundException("Table", id));
    }

    private DbView requireView(UUID projectId, UUID id) {
        return views.findById(id).filter(t -> t.getProject().getId().equals(projectId)).orElseThrow(() -> new NotFoundException("View", id));
    }

    private static <T> T read(String json, Class<T> type) {
        return JSON.readValue(json, type);
    }

    private static String write(Object value) {
        return JSON.writeValueAsString(value);
    }
}
