package dev.specbuilder.security;

import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Which feature each API call needs: one table, read top to bottom, first match wins. Calls outside /api (the app's
 * pages and files) are open, so the sign-in page can load; any /api call not listed needs PROJECT_VIEW to read and is
 * refused otherwise. Editions add their own rules (see {@link #add}).
 */
public final class AccessRules {

    /** What a call needs: nothing (OPEN), being signed in (SIGNED_IN), a feature, or never (DENY). */
    public record Need(Kind kind, Feature feature) {
        public enum Kind { OPEN, SIGNED_IN, FEATURE, ANY_OF, DENY }

        static Need open() { return new Need(Kind.OPEN, null); }
        static Need signedIn() { return new Need(Kind.SIGNED_IN, null); }
        static Need of(Feature f) { return new Need(Kind.FEATURE, f); }
        static Need deny() { return new Need(Kind.DENY, null); }
    }

    private record Rule(String method, PathPattern pattern, Need need, Feature orFeature) {
    }

    private static final PathPatternParser PARSER = new PathPatternParser();
    private static final List<Rule> RULES = new ArrayList<>();

    private static void rule(String method, String pattern, Need need) {
        RULES.add(new Rule(method, PARSER.parse(pattern), need, null));
    }

    /** Needs either of two features. */
    private static void either(String method, String pattern, Feature a, Feature b) {
        RULES.add(new Rule(method, PARSER.parse(pattern), new Need(Need.Kind.ANY_OF, a), b));
    }

    /** For editions: adds a rule before the general ones ("*" matches every method). */
    public static synchronized void add(String method, String pattern, Feature feature) {
        RULES.add(0, new Rule(method, PARSER.parse(pattern), Need.of(feature), null));
    }

    private static final String W = "!GET"; // any method that changes something

    static {
        rule("*", "/api/auth/login", Need.open());
        rule("GET", "/api/auth/me", Need.open());
        rule("GET", "/api/auth/methods", Need.open());
        rule("*", "/api/auth/**", Need.signedIn());

        rule("GET", "/api/admin/features", Need.signedIn());
        either("GET", "/api/admin/roles", Feature.ROLE_ADMIN, Feature.USER_ADMIN);
        rule("*", "/api/admin/roles/**", Need.of(Feature.ROLE_ADMIN));
        rule("*", "/api/admin/users/**", Need.of(Feature.USER_ADMIN));
        rule("*", "/api/admin/audit/**", Need.of(Feature.AUDIT_VIEW));
        rule("*", "/api/admin/logs", Need.of(Feature.LOG_VIEW));
        rule("*", "/api/admin/logs/**", Need.of(Feature.LOG_VIEW));
        rule("*", "/api/admin/**", Need.deny());

        rule("GET", "/api/reference-data/**", Need.signedIn());
        for (String kind : new String[]{"application", "applications", "repository", "repositories"}) {
            rule("*", "/api/reference-data/" + kind + "/**", Need.of(Feature.APPLICATION_ADMIN));
        }
        rule("*", "/api/reference-data/**", Need.of(Feature.REFERENCE_DATA_ADMIN));

        rule("GET", "/api/changes/**", Need.of(Feature.PROJECT_VIEW));
        rule("POST", "/api/changes/{id}/approve", Need.of(Feature.CHANGE_APPROVE));
        rule("POST", "/api/changes/{id}/reject", Need.of(Feature.CHANGE_APPROVE));
        rule("*", "/api/changes/**", Need.of(Feature.CHANGE_SUBMIT));

        rule("GET", "/api/reports/**", Need.of(Feature.REPORTS_VIEW));

        // Repository intelligence: reading needs INTEL_VIEW (repository content is confidential); managing repositories
        // and scans needs REPOSITORY_MANAGE.
        rule("GET", "/api/intel/**", Need.of(Feature.INTEL_VIEW));
        rule(W, "/api/intel/repositories", Need.of(Feature.REPOSITORY_MANAGE));
        rule(W, "/api/intel/repositories/**", Need.of(Feature.REPOSITORY_MANAGE));
        rule(W, "/api/intel/scans/**", Need.of(Feature.REPOSITORY_MANAGE));
        rule(W, "/api/intel/analysis/**", Need.of(Feature.STANDARDS_REVIEW));
        rule("*", "/api/intel/**", Need.deny());

        // The canonical registry: approved definitions are standards anyone may read; what repositories they map to
        // (repository content) needs INTEL_VIEW, which the service also checks. Changing needs CANONICAL_EDIT, deciding
        // CANONICAL_APPROVE.
        rule("GET", "/api/canonical/discovered/**", Need.of(Feature.INTEL_VIEW));
        rule("GET", "/api/canonical/**", Need.of(Feature.PROJECT_VIEW));
        rule("POST", "/api/canonical/versions/{id}/approve", Need.of(Feature.CANONICAL_APPROVE));
        rule("POST", "/api/canonical/versions/{id}/reject", Need.of(Feature.CANONICAL_APPROVE));
        rule("POST", "/api/canonical/mappings/{kind}/{id}/approve", Need.of(Feature.CANONICAL_APPROVE));
        rule("POST", "/api/canonical/mappings/{kind}/{id}/reject", Need.of(Feature.CANONICAL_APPROVE));
        rule(W, "/api/canonical/**", Need.of(Feature.CANONICAL_EDIT));
        rule("*", "/api/canonical/**", Need.deny());

        rule("GET", "/api/projects/{id}/generate/**", Need.of(Feature.CODE_DOWNLOAD));
        rule(W, "/api/projects/{id}/generations/**", Need.of(Feature.CODE_DOWNLOAD));
        rule("POST", "/api/projects/{id}/library/use", Need.of(Feature.OBJECT_EDIT));
        rule("POST", "/api/projects/{id}/library/publish", Need.of(Feature.LIBRARY_EDIT));
        rule(W, "/api/projects/{id}/capabilities/**", Need.of(Feature.CAPABILITY_EDIT));
        rule(W, "/api/projects/{id}/capability-levels", Need.of(Feature.CAPABILITY_EDIT));
        rule(W, "/api/projects/{id}/capability-imports/**", Need.of(Feature.CAPABILITY_EDIT));
        rule(W, "/api/projects/{id}/endpoints/{e}/capabilities", Need.of(Feature.CAPABILITY_EDIT));
        rule(W, "/api/projects/{id}/endpoints/{e}/rules/**", Need.of(Feature.RULE_EDIT));
        rule(W, "/api/projects/{id}/endpoints/**", Need.of(Feature.ENDPOINT_EDIT));
        rule(W, "/api/projects/{id}/flows/**", Need.of(Feature.ENDPOINT_EDIT));
        rule(W, "/api/projects/{id}/database/**", Need.of(Feature.DATABASE_EDIT));
        rule(W, "/api/projects/{id}/payloads/**", Need.of(Feature.OBJECT_EDIT));
        rule(W, "/api/projects/{id}/canonical-objects", Need.of(Feature.OBJECT_EDIT));
        rule(W, "/api/projects/{id}/canonical-objects/**", Need.of(Feature.OBJECT_EDIT));
        rule(W, "/api/projects/{id}/field-definitions/**", Need.of(Feature.FIELD_INVENTORY_EDIT));
        rule(W, "/api/projects/{id}/canonical-fields", Need.of(Feature.FIELD_INVENTORY_EDIT));
        rule(W, "/api/projects/{id}/canonical-fields/**", Need.of(Feature.FIELD_INVENTORY_EDIT));
        rule(W, "/api/projects/{id}/error-codes/**", Need.of(Feature.ERROR_CODE_EDIT));
        rule("POST", "/api/projects", Need.of(Feature.PROJECT_CREATE));
        rule("POST", "/api/projects/import/**", Need.of(Feature.PROJECT_CREATE));
        rule("POST", "/api/projects/samples/**", Need.of(Feature.PROJECT_CREATE));
        rule("PUT", "/api/projects/{id}", Need.of(Feature.PROJECT_SETTINGS));
        rule(W, "/api/projects/{id}/code-libraries", Need.of(Feature.PROJECT_SETTINGS));
        rule("DELETE", "/api/projects/{id}", Need.of(Feature.PROJECT_DELETE));

        rule("GET", "/api/**", Need.of(Feature.PROJECT_VIEW));
        rule("*", "/api/**", Need.deny());
        rule("*", "/h2-console/**", Need.of(Feature.USER_ADMIN));
        rule("*", "/**", Need.open());
    }

    private AccessRules() {
    }

    /** What a call needs; the second feature, for ANY_OF rules, is {@link #alternative}. */
    public static Need need(String method, String path) {
        return match(method, path).map(Rule::need).orElse(Need.deny());
    }

    public static Optional<Feature> alternative(String method, String path) {
        return match(method, path).map(Rule::orFeature);
    }

    private static Optional<Rule> match(String method, String path) {
        PathContainer p = PathContainer.parsePath(path);
        for (Rule r : RULES) {
            boolean methodOk = r.method().equals("*") || r.method().equalsIgnoreCase(method)
                    || (r.method().equals(W) && !HttpMethod.GET.matches(method) && !HttpMethod.HEAD.matches(method) && !HttpMethod.OPTIONS.matches(method));
            if (methodOk && r.pattern().matches(p)) return Optional.of(r);
        }
        return Optional.empty();
    }
}
