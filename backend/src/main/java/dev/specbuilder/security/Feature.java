package dev.specbuilder.security;

import java.util.EnumSet;
import java.util.Set;

/**
 * What a role can be allowed to do. The role matrix (roles × features) is edited by admins; every API request is
 * checked against the features of the signed-in user's roles.
 */
public enum Feature {
    // Viewing
    PROJECT_VIEW("Viewing", "View projects", "Open projects, the shared library, specs, generated code, diagrams and the capability map."),
    REPORTS_VIEW("Viewing", "View reports", "Open the reports across projects."),
    CODE_DOWNLOAD("Viewing", "Download specs and code", "Download the spec, code and diagram zips, and save snapshots."),

    // Designing (in a working copy, or directly when allowed)
    PROJECT_CREATE("Designing", "Create and import projects", "New project, the sample, and import from files."),
    PROJECT_SETTINGS("Designing", "Change project settings", "Name, package, version, styles and generated value classes."),
    PROJECT_DELETE("Designing", "Delete projects", "Ask for a project to be deleted (or delete it, with direct editing)."),
    CAPABILITY_EDIT("Designing", "Edit capabilities", "The capability map, its levels, classification, API links and imports."),
    ENDPOINT_EDIT("Designing", "Edit endpoints", "Create, change, copy and delete endpoints."),
    RULE_EDIT("Designing", "Edit processing rules", "The steps each endpoint runs."),
    OBJECT_EDIT("Designing", "Edit objects and structures", "Payloads: inventory objects, requests, responses and messages; using library items."),
    FIELD_INVENTORY_EDIT("Designing", "Edit the field inventory", "Ready-made fields and their checks."),
    ERROR_CODE_EDIT("Designing", "Edit error codes", "The error-code inventory and its links."),
    LIBRARY_EDIT("Designing", "Edit the shared library", "Change the shared library, and add project items to it."),
    DATABASE_EDIT("Designing", "Edit the database design", "Tables, columns, keys, links between tables, indexes and views; the database used."),

    // Four-eyes approval
    CHANGE_SUBMIT("Approval", "Make changes (maker)", "Start a change on a live project, and submit it for approval."),
    CHANGE_APPROVE("Approval", "Approve changes (checker)", "Approve or reject changes made by others (never your own)."),
    DIRECT_EDIT("Approval", "Change live projects directly", "Skip approval: edit live projects and the library straight away."),

    // Administration
    USER_ADMIN("Administration", "Manage users", "Create users, reset passwords, activate or deactivate them, and assign their roles."),
    ROLE_ADMIN("Administration", "Manage roles", "Create roles and choose which features each role has."),
    REFERENCE_DATA_ADMIN("Administration", "Manage channels, segments and entities", "The values that classify capabilities."),
    APPLICATION_ADMIN("Administration", "Manage applications and repositories", "The applications and repositories endpoints are assigned to."),
    AUDIT_VIEW("Administration", "View the audit log", "Sign-ins, approvals and administration, with who and when."),
    LOG_VIEW("Administration", "View the server logs", "Read and download SpecForge's log, and turn on detailed logging for a while."),

    // Repository intelligence
    INTEL_VIEW("Repository intelligence", "View repository intelligence", "Registered repositories, scans, and the objects and fields discovered in them (repository content is confidential)."),
    REPOSITORY_MANAGE("Repository intelligence", "Manage and scan repositories", "Register, change and remove repositories, and start or cancel scans."),
    STANDARDS_REVIEW("Repository intelligence", "Review standardization", "Run the semantic analysis, and accept, reject or merge proposed field and object mappings."),
    CANONICAL_EDIT("Canonical registry", "Edit the canonical registry", "Create and change draft business domains, canonical fields and objects, propose mappings, and submit them for approval."),
    CANONICAL_APPROVE("Canonical registry", "Approve canonical definitions", "Approve or reject submitted canonical versions and mappings. Approved versions never change."),

    // Editions: offered only where the edition provides them (see enableEdition)
    BITBUCKET_PUSH("Integrations", "Push code to Bitbucket", "Set a project's Bitbucket repository, and push its generated code there as a pull request."),
    AGENT_RUN("Integrations", "Run agents", "Ask SpecForge's agents to design or change a project.");

    private static final Set<Feature> EDITION_ONLY = EnumSet.of(BITBUCKET_PUSH, AGENT_RUN);
    private static final Set<Feature> ENABLED_EDITION = java.util.Collections.synchronizedSet(EnumSet.noneOf(Feature.class));

    /**
     * An edition (e.g. Bitbucket, Agents) offers its own feature: it shows in the role matrix, and on the edition's first
     * start SA Maker and Admin get it. Call it while the edition's beans are made.
     */
    public static void enableEdition(Feature feature) {
        if (!EDITION_ONLY.contains(feature)) throw new IllegalArgumentException(feature + " is not an edition feature");
        ENABLED_EDITION.add(feature);
    }

    /** Whether this build offers the feature: every core feature, and the features of the editions it includes. */
    public boolean offered() {
        return !EDITION_ONLY.contains(this) || ENABLED_EDITION.contains(this);
    }

    /** The edition features this build offers. */
    public static Set<Feature> editionFeatures() {
        synchronized (ENABLED_EDITION) {
            return ENABLED_EDITION.isEmpty() ? EnumSet.noneOf(Feature.class) : EnumSet.copyOf(ENABLED_EDITION);
        }
    }

    private final String group;
    private final String label;
    private final String description;

    Feature(String group, String label, String description) {
        this.group = group;
        this.label = label;
        this.description = description;
    }

    public String group() { return group; }
    public String label() { return label; }
    public String description() { return description; }

    /** The Spring Security authority for this feature. */
    public String authority() {
        return "FEATURE_" + name();
    }

    public static final Set<Feature> VIEWER = EnumSet.of(PROJECT_VIEW, REPORTS_VIEW, CODE_DOWNLOAD);
    // Makers and checkers see repository intelligence; only admins manage repositories (see MAKER, CHECKER, ADMIN).

    public static final Set<Feature> MAKER = union(VIEWER, EnumSet.of(PROJECT_CREATE, PROJECT_SETTINGS, PROJECT_DELETE,
            CAPABILITY_EDIT, ENDPOINT_EDIT, RULE_EDIT, OBJECT_EDIT, FIELD_INVENTORY_EDIT, ERROR_CODE_EDIT, LIBRARY_EDIT, DATABASE_EDIT, CHANGE_SUBMIT,
            BITBUCKET_PUSH, AGENT_RUN, INTEL_VIEW, STANDARDS_REVIEW, CANONICAL_EDIT));

    public static final Set<Feature> CHECKER = union(VIEWER, EnumSet.of(CHANGE_APPROVE, INTEL_VIEW, CANONICAL_APPROVE));

    /** Everything but changing live projects directly: admins go through approval too, unless a role is given DIRECT_EDIT. */
    public static final Set<Feature> ADMIN = union(EnumSet.complementOf(EnumSet.of(DIRECT_EDIT)), EnumSet.noneOf(Feature.class));

    private static Set<Feature> union(Set<Feature> a, Set<Feature> b) {
        EnumSet<Feature> out = EnumSet.noneOf(Feature.class);
        out.addAll(a);
        out.addAll(b);
        return out;
    }
}
