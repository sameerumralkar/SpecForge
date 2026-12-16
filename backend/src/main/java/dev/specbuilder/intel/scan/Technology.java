package dev.specbuilder.intel.scan;

/**
 * Technologies SpecForge recognizes in a repository. Recognizing one does not mean its definitions are extracted:
 * {@link ScannerRegistry#capabilities()} says which have an extractor; files of the others are reported as unsupported.
 */
public enum Technology {
    JAVA("Java", true), SPRING_BOOT("Spring Boot", true), KOTLIN("Kotlin", true), TYPESCRIPT("TypeScript", true),
    JAVASCRIPT("JavaScript", true), COBOL("COBOL", true), RPG("RPG", true), IBM_I("IBM i (AS/400) DDS / CL", true), SQL("SQL", true),
    XML("XML", false), XSD("XML Schema (XSD)", true), JSON("JSON", false), JSON_SCHEMA("JSON Schema", true), YAML("YAML", false),
    OPENAPI("OpenAPI 3", true), SWAGGER("Swagger 2", true), PROTOBUF("Protobuf", true),
    MAVEN("Maven", false), GRADLE("Gradle", false), NPM("npm", false);

    private final String label;
    private final boolean definesObjects;

    Technology(String label, boolean definesObjects) {
        this.label = label;
        this.definesObjects = definesObjects;
    }

    public String label() {
        return label;
    }

    /**
     * Whether files of this technology define objects and fields (a language, a schema language, a record layout). Data
     * formats on their own (JSON, YAML, XML) and build files (Maven, Gradle, npm) are detected but have nothing to extract,
     * so they are not reported as unsupported.
     */
    public boolean definesObjects() {
        return definesObjects;
    }
}
