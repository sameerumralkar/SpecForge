package dev.specbuilder.changes;

import dev.specbuilder.importexport.ProjectExport;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

/**
 * What a change does, item by item: the project settings, payloads, endpoints (with their rules), error codes, the field
 * inventory, the capability levels and every capability (by its path). Each item is added, removed or changed, with its
 * content before and after (as in the project export), so a checker sees exactly what will go live.
 */
public final class ProjectDiff {

    public enum Change { ADDED, REMOVED, CHANGED }

    /** {@code fromVersion} and {@code toVersion}: the item's live version, and the one approval gives it (null for removed / settings). */
    public record Item(String section, String key, Change change, JsonNode before, JsonNode after, Integer fromVersion, Integer toVersion) {
        public Item(String section, String key, Change change, JsonNode before, JsonNode after) {
            this(section, key, change, before, after, null, null);
        }

        public Item withVersions(Integer from, Integer to) {
            return new Item(section, key, change, before, after, from, to);
        }
    }

    /** The versioned sections of a project, each item under its key, as compared here. */
    public static final List<String> VERSIONED = List.of("Payloads", "Endpoints", "Error codes", "Field inventory", "Capabilities", "Tables", "Views");

    /** The items of each versioned section (capabilities by path, without children; level names left out). */
    public static Map<String, Map<String, JsonNode>> sections(ProjectExport data) {
        JsonNode n = data == null ? JSON.createObjectNode() : JSON.valueToTree(data);
        Map<String, Map<String, JsonNode>> out = new LinkedHashMap<>();
        out.put("Payloads", byKey(n.get("payloads"), "name"));
        out.put("Endpoints", byKey(n.get("endpoints"), "name"));
        out.put("Error codes", byKey(n.get("errorCodes"), "code"));
        out.put("Field inventory", byKey(n.get("fieldInventory"), "name"));
        Map<String, JsonNode> caps = new LinkedHashMap<>();
        flatten(n.get("capabilities"), "", caps);
        out.put("Capabilities", caps);
        out.put("Tables", byKey(n.at("/database/tables"), "name"));
        out.put("Views", byKey(n.at("/database/views"), "name"));
        return out;
    }

    public record Summary(int added, int removed, int changed) {
    }

    public record Diff(List<Item> items, Summary summary) {
        public static Diff of(List<Item> items) {
            int a = 0, r = 0, c = 0;
            for (Item i : items) {
                switch (i.change()) {
                    case ADDED -> a++;
                    case REMOVED -> r++;
                    case CHANGED -> c++;
                }
            }
            return new Diff(items, new Summary(a, r, c));
        }
    }

    static final JsonMapper JSON = JsonMapper.builder().build();

    private ProjectDiff() {
    }

    /** From {@code before} to {@code after}; either may be null (a new project, or one being deleted). */
    public static Diff between(ProjectExport before, ProjectExport after) {
        JsonNode a = before == null ? JSON.createObjectNode() : JSON.valueToTree(before);
        JsonNode b = after == null ? JSON.createObjectNode() : JSON.valueToTree(after);
        List<Item> items = new ArrayList<>();
        single(items, "Settings", "Project settings", a.get("project"), b.get("project"));
        list(items, "Payloads", a.get("payloads"), b.get("payloads"), "name");
        list(items, "Endpoints", a.get("endpoints"), b.get("endpoints"), "name");
        list(items, "Error codes", a.get("errorCodes"), b.get("errorCodes"), "code");
        list(items, "Field inventory", a.get("fieldInventory"), b.get("fieldInventory"), "name");
        single(items, "Capabilities", "Level names", a.get("capabilityLevels"), b.get("capabilityLevels"));
        Map<String, JsonNode> capsA = new LinkedHashMap<>(), capsB = new LinkedHashMap<>();
        flatten(a.get("capabilities"), "", capsA);
        flatten(b.get("capabilities"), "", capsB);
        compare(items, "Capabilities", capsA, capsB);
        list(items, "Flows", a.get("flows"), b.get("flows"), "name");
        single(items, "Database", "Database used", a.at("/database/dialect").isMissingNode() ? null : a.at("/database/dialect"),
                b.at("/database/dialect").isMissingNode() ? null : b.at("/database/dialect"));
        list(items, "Tables", a.at("/database/tables"), b.at("/database/tables"), "name");
        list(items, "Views", a.at("/database/views"), b.at("/database/views"), "name");
        return Diff.of(items);
    }

    private static void single(List<Item> items, String section, String key, JsonNode a, JsonNode b) {
        a = blank(a);
        b = blank(b);
        if (a == null && b == null) return;
        if (a == null) items.add(new Item(section, key, Change.ADDED, null, b));
        else if (b == null) items.add(new Item(section, key, Change.REMOVED, a, null));
        else if (!a.equals(b)) items.add(new Item(section, key, Change.CHANGED, a, b));
    }

    private static void list(List<Item> items, String section, JsonNode a, JsonNode b, String keyField) {
        compare(items, section, byKey(a, keyField), byKey(b, keyField));
    }

    private static void compare(List<Item> items, String section, Map<String, JsonNode> a, Map<String, JsonNode> b) {
        Set<String> keys = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        keys.addAll(a.keySet());
        keys.addAll(b.keySet());
        for (String k : keys) {
            JsonNode x = a.get(k), y = b.get(k);
            if (x == null) items.add(new Item(section, k, Change.ADDED, null, y));
            else if (y == null) items.add(new Item(section, k, Change.REMOVED, x, null));
            else if (!x.equals(y)) items.add(new Item(section, k, Change.CHANGED, x, y));
        }
    }

    private static Map<String, JsonNode> byKey(JsonNode list, String keyField) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        if (list == null || !list.isArray()) return out;
        for (JsonNode n : list) out.put(n.path(keyField).asString(""), withoutNulls(n));
        return out;
    }

    /** Each capability under its path ("Payments › Cards"), without its children (they are items of their own). */
    private static void flatten(JsonNode list, String prefix, Map<String, JsonNode> out) {
        if (list == null || !list.isArray()) return;
        for (JsonNode n : list) {
            String path = prefix.isEmpty() ? n.path("name").asString("") : prefix + " › " + n.path("name").asString("");
            ObjectNode own = (ObjectNode) withoutNulls(n);
            own.remove("children");
            out.put(path, own);
            flatten(n.get("children"), path, out);
        }
    }

    private static JsonNode blank(JsonNode n) {
        return n == null || n.isNull() || (n.isArray() && n.isEmpty()) ? null : withoutNulls(n);
    }

    /** Leaves out null properties, so "not set" and "null" compare equal. */
    private static JsonNode withoutNulls(JsonNode n) {
        if (n.isObject()) {
            ObjectNode out = JSON.createObjectNode();
            n.properties().forEach(e -> {
                if (!e.getValue().isNull()) out.set(e.getKey(), withoutNulls(e.getValue()));
            });
            return out;
        }
        if (n.isArray()) {
            var out = JSON.createArrayNode();
            n.forEach(x -> out.add(withoutNulls(x)));
            return out;
        }
        return n;
    }
}
