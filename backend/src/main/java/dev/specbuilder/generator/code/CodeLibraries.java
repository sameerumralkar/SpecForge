package dev.specbuilder.generator.code;

import dev.specbuilder.validation.ValidationErrors;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Libraries a project can add to its generated code, on top of the ones its design needs. Each project keeps a list of
 * entries: the key of a library from {@link #CATALOG} (e.g. {@code cache}), or Maven coordinates of any other library
 * ({@code group:artifact} for one Spring Boot manages, {@code group:artifact:version} otherwise).
 */
public final class CodeLibraries {

    /** A Maven dependency of the generated pom; {@code version} null when Spring Boot manages it. */
    public record MavenDependency(String groupId, String artifactId, String version, String scope) {
        public String coordinates() {
            return groupId + ":" + artifactId + (version == null ? "" : ":" + version);
        }
    }

    /** A library of the catalogue: what it is for, and what it adds (dependencies, and for some, generated code). */
    public record Library(String key, String label, String description, List<MavenDependency> dependencies) {
    }

    public static final List<Library> CATALOG = List.of(
            new Library("cache", "Cache downstream lookups",
                    "Caffeine cache: the GET calls of enrich steps are cached (10 minutes, 10,000 entries per call), so repeated look-ups"
                            + " of the same record do not call the service again.",
                    List.of(dep("org.springframework.boot", "spring-boot-starter-cache"), dep("com.github.ben-manes.caffeine", "caffeine"))),
            new Library("json-path", "JsonPath",
                    "Read values out of JSON answers by path ($.customer.tier) when enriching from a service whose answer has no object.",
                    List.of(dep("com.jayway.jsonpath", "json-path"))),
            new Library("mapstruct", "MapStruct",
                    "Field-by-field mapping between objects; added anyway when a transform, enrich or publish step needs it.",
                    List.of(new MavenDependency("org.mapstruct", "mapstruct", "${mapstruct.version}", null))),
            new Library("resilience4j", "Resilience4j retry",
                    "Retry with back-off for calls to other services; added anyway when an error-handling step retries.",
                    List.of(new MavenDependency("io.github.resilience4j", "resilience4j-retry", "${resilience4j.version}", null))),
            new Library("actuator", "Actuator",
                    "Health and info endpoints (/actuator/health, /actuator/info) for monitoring and load balancers.",
                    List.of(dep("org.springframework.boot", "spring-boot-starter-actuator"))),
            new Library("openapi-ui", "OpenAPI UI",
                    "springdoc: the running service describes its own API at /v3/api-docs, with Swagger UI at /swagger-ui.html.",
                    List.of(new MavenDependency("org.springdoc", "springdoc-openapi-starter-webmvc-ui", "${springdoc.version}", null))));

    private static final Pattern COORDINATES = Pattern.compile(
            "([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+)(?::([A-Za-z0-9_.+-]+))?(?::(compile|runtime|provided|test))?");

    private CodeLibraries() {
    }

    private static MavenDependency dep(String group, String artifact) {
        return new MavenDependency(group, artifact, null, null);
    }

    public static Library library(String key) {
        return CATALOG.stream().filter(l -> l.key().equals(key)).findFirst().orElse(null);
    }

    /** Whether the entry is Maven coordinates rather than a catalogue key. */
    public static boolean isCoordinates(String entry) {
        return entry.contains(":");
    }

    /**
     * The entries cleaned up (trimmed, keys lower-case, duplicates dropped, order kept). Unknown keys and malformed
     * coordinates are reported under {@code libraries[i]}.
     */
    public static List<String> clean(List<String> entries, ValidationErrors errors) {
        Set<String> out = new LinkedHashSet<>();
        if (entries == null) return List.of();
        for (int i = 0; i < entries.size(); i++) {
            String raw = entries.get(i) == null ? "" : entries.get(i).trim();
            if (raw.isEmpty()) continue;
            String at = "libraries[" + i + "]";
            if (isCoordinates(raw)) {
                if (!COORDINATES.matcher(raw).matches()) {
                    errors.add(at, "write Maven coordinates as group:artifact or group:artifact:version (optionally :runtime, :provided or :test)");
                } else if (raw.length() > 200) {
                    errors.add(at, "is longer than 200 characters");
                } else {
                    out.add(raw);
                }
            } else {
                String key = raw.toLowerCase(Locale.ROOT);
                if (library(key) == null) {
                    errors.add(at, "'" + raw + "' is not a known library; known: "
                            + String.join(", ", CATALOG.stream().map(Library::key).toList()) + ", or give Maven coordinates");
                } else {
                    out.add(key);
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** The Maven dependency of a coordinates entry. */
    public static MavenDependency parse(String coordinates) {
        Matcher m = COORDINATES.matcher(coordinates);
        if (!m.matches()) throw new IllegalArgumentException("not Maven coordinates: " + coordinates);
        String version = m.group(3);
        String scope = m.group(4);
        // group:artifact:test reads as a scope, not a version.
        if (scope == null && version != null && version.matches("compile|runtime|provided|test")) {
            scope = version;
            version = null;
        }
        return new MavenDependency(m.group(1), m.group(2), version, scope == null || scope.equals("compile") ? null : scope);
    }
}
