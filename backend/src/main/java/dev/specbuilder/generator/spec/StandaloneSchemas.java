package dev.specbuilder.generator.spec;

import dev.specbuilder.generator.Problem;
import dev.specbuilder.generator.ProjectSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.PayloadSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One payload as a self-contained JSON Schema (2020-12): every object it refers to, directly or through other objects,
 * is resolved into its {@code $defs}, so the file needs nothing else.
 */
public final class StandaloneSchemas {

    private StandaloneSchemas() {
    }

    /** The schema of {@code root}, as pretty JSON; null if the project has no payload of that name. */
    public static String schema(ProjectSnapshot project, String root) {
        PayloadSnapshot rootPayload = project.payload(root).orElse(null);
        if (rootPayload == null) return null;
        List<Problem> ignored = new ArrayList<>();
        JsonSchemas schemas = new JsonSchemas("#/$defs/", ignored, "schemas/" + root);
        Map<String, Object> out = Tree.obj();
        out.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        out.put("$id", root + ".schema.json");
        out.put("title", root);
        out.putAll(schemas.payload(rootPayload, ""));
        Map<String, Object> defs = Tree.obj();
        var reachable = project.reachableFrom(List.of(root));
        // The root itself goes into $defs only when something refers back to it (a tree of the same object).
        boolean selfReferenced = reachable.stream().map(project::payload).flatMap(java.util.Optional::stream)
                .flatMap(p -> p.fields().stream()).anyMatch(f -> root.equals(f.refPayload()));
        for (String name : reachable) {
            if (name.equals(root) && !selfReferenced) continue;
            project.payload(name).ifPresent(p -> defs.put(name, schemas.payload(p, "/$defs/" + Tree.escape(name))));
        }
        if (!defs.isEmpty()) out.put("$defs", defs);
        return SpecWriter.json(out);
    }
}
