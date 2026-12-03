package dev.specbuilder.generator.diagram;

import dev.specbuilder.database.DbModel.*;

import java.util.*;

/**
 * The database design as an entity-relationship diagram: each table with its columns (PK, FK, UK), each link between
 * tables (one to many; zero or one when the column can be empty), and each view with the tables it reads.
 */
public final class ErDiagramWriter {

    private ErDiagramWriter() {
    }

    public static String mermaid(Design d) {
        StringBuilder sb = new StringBuilder("erDiagram\n");
        for (TableDef t : d.tables()) {
            sb.append("  ").append(id(t.name())).append(" {\n");
            for (ColumnDef c : t.columns()) {
                List<String> keys = new ArrayList<>();
                if (c.isPrimaryKey()) keys.add("PK");
                if (c.isForeignKey()) keys.add("FK");
                if (c.isUnique()) keys.add("UK");
                sb.append("    ").append(c.type().name().toLowerCase(Locale.ROOT)).append(" ").append(c.name());
                if (!keys.isEmpty()) sb.append(" ").append(String.join(", ", keys));
                List<String> notes = new ArrayList<>();
                if (c.length() != null) notes.add(type(c));
                if (!c.isNullable()) notes.add("not null");
                if (c.description() != null) notes.add(c.description());
                String comment = String.join("; ", notes);
                if (!comment.isBlank()) sb.append(" \"").append(comment.replace("\"", "'")).append("\"");
                sb.append("\n");
            }
            sb.append("  }\n");
        }
        for (ViewDef v : d.views()) {
            sb.append("  ").append(id(v.name())).append(" {\n");
            if (v.custom() || v.columns().isEmpty()) sb.append("    view sql \"custom SELECT\"\n");
            for (ViewColumnDef c : v.columns()) {
                String name = c.alias() != null ? c.alias() : c.expression().contains(".") ? c.expression().substring(c.expression().lastIndexOf('.') + 1) : "expr";
                sb.append("    view ").append(name.replaceAll("[^A-Za-z0-9_]", "_")).append(" \"").append(c.expression().replace("\"", "'")).append("\"\n");
            }
            sb.append("  }\n");
        }
        for (TableDef t : d.tables()) {
            for (ColumnDef c : t.columns()) {
                if (!c.isForeignKey() || d.table(c.references()) == null) continue;
                sb.append("  ").append(id(d.table(c.references()).name())).append(c.isNullable() ? " |o--o{ " : " ||--o{ ").append(id(t.name()))
                        .append(" : \"").append(c.name()).append("\"\n");
            }
        }
        for (ViewDef v : d.views()) {
            for (String t : sources(v)) {
                if (d.table(t) != null) sb.append("  ").append(id(d.table(t).name())).append(" ||..o{ ").append(id(v.name())).append(" : \"view\"\n");
            }
        }
        return sb.toString();
    }

    public static String plantuml(Design d, String title) {
        StringBuilder sb = new StringBuilder("@startuml\n");
        sb.append("title ").append(title.replace("\n", " ")).append("\n");
        sb.append("hide circle\nskinparam linetype ortho\nskinparam shadowing false\n");
        for (TableDef t : d.tables()) {
            sb.append("entity \"").append(t.name()).append("\" as ").append(id(t.name())).append(" {\n");
            List<ColumnDef> pk = t.primaryKey();
            for (ColumnDef c : pk) sb.append("  * ").append(c.name()).append(" : ").append(type(c)).append(" <<PK>>\n");
            if (!pk.isEmpty()) sb.append("  --\n");
            for (ColumnDef c : t.columns()) {
                if (c.isPrimaryKey()) continue;
                sb.append("  ").append(c.isNullable() ? "" : "* ").append(c.name()).append(" : ").append(type(c));
                if (c.isForeignKey()) sb.append(" <<FK>>");
                if (c.isUnique()) sb.append(" <<UK>>");
                sb.append("\n");
            }
            sb.append("}\n");
        }
        for (ViewDef v : d.views()) {
            sb.append("entity \"").append(v.name()).append("\" as ").append(id(v.name())).append(" <<view>> {\n");
            if (v.custom()) sb.append("  custom SELECT\n");
            for (ViewColumnDef c : v.columns()) sb.append("  ").append(c.alias() != null ? c.alias() + " = " : "").append(c.expression()).append("\n");
            sb.append("}\n");
        }
        for (TableDef t : d.tables()) {
            for (ColumnDef c : t.columns()) {
                if (!c.isForeignKey() || d.table(c.references()) == null) continue;
                sb.append(id(d.table(c.references()).name())).append(c.isNullable() ? " |o--o{ " : " ||--o{ ").append(id(t.name()))
                        .append(" : ").append(c.name()).append("\n");
            }
        }
        for (ViewDef v : d.views()) {
            for (String t : sources(v)) if (d.table(t) != null) sb.append(id(d.table(t).name())).append(" ..> ").append(id(v.name())).append("\n");
        }
        return sb.append("@enduml\n").toString();
    }

    private static Set<String> sources(ViewDef v) {
        Set<String> out = new LinkedHashSet<>();
        if (v.from() != null) out.add(v.from());
        v.joins().forEach(j -> out.add(j.table()));
        return out;
    }

    /** The column's type, written briefly (in the design's portable terms). */
    private static String type(ColumnDef c) {
        String t = c.type().name().toLowerCase(Locale.ROOT);
        return c.length() == null ? t : t + "(" + c.length() + (c.scale() == null ? "" : "," + c.scale()) + ")";
    }

    private static String id(String name) {
        return name.replaceAll("[^A-Za-z0-9_]", "_");
    }
}
