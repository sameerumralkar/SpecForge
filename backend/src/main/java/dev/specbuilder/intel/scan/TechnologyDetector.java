package dev.specbuilder.intel.scan;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Works out which technologies a file is, from its name and, where the name is ambiguous (.json, .yaml, .xml, .txt),
 * from its first few kilobytes. A file can be several at once: an OpenAPI document is also YAML or JSON. A repository is
 * whatever its files are, so mixed repositories are normal.
 */
public final class TechnologyDetector {

    private static final Pattern OPENAPI = Pattern.compile("(?m)^\\s*[\"']?openapi[\"']?\\s*:\\s*[\"']?3");
    private static final Pattern SWAGGER = Pattern.compile("(?m)^\\s*[\"']?swagger[\"']?\\s*:\\s*[\"']?2");
    private static final Pattern JSON_SCHEMA = Pattern.compile("\"\\$schema\"\\s*:\\s*\"[^\"]*json-schema\\.org");
    private static final Pattern COBOL = Pattern.compile("(?im)^.{0,7}\\s*(IDENTIFICATION\\s+DIVISION|01\\s+[A-Z0-9-]+\\.|PIC(TURE)?\\s+[X9SVA(])");
    private static final Pattern RPG = Pattern.compile("(?im)^\\s*(\\*\\*free|dcl-ds|dcl-s|ctl-opt|dcl-proc)\\b");
    private static final Pattern SPRING = Pattern.compile("import\\s+org\\.springframework\\.|spring-boot");

    private TechnologyDetector() {
    }

    public static Set<Technology> detect(String path, String head) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
        String text = head == null ? "" : head;
        Set<Technology> out = EnumSet.noneOf(Technology.class);
        switch (ext) {
            case "java" -> {
                out.add(Technology.JAVA);
                if (SPRING.matcher(text).find()) out.add(Technology.SPRING_BOOT);
            }
            case "kt", "kts" -> out.add(Technology.KOTLIN);
            case "ts", "tsx", "mts", "cts" -> out.add(Technology.TYPESCRIPT);
            case "js", "jsx", "mjs", "cjs" -> out.add(Technology.JAVASCRIPT);
            case "cbl", "cob", "cobol", "cpy", "copy" -> out.add(Technology.COBOL);
            case "rpg", "rpgle", "sqlrpgle", "rpg4", "rpgleinc" -> out.add(Technology.RPG);
            case "dspf", "pf", "lf", "prtf", "clp", "clle", "cmd" -> out.add(Technology.IBM_I);
            case "sql", "ddl" -> out.add(Technology.SQL);
            case "xsd" -> out.add(Technology.XSD);
            case "proto" -> out.add(Technology.PROTOBUF);
            case "xml", "wsdl" -> {
                if (name.equals("pom.xml")) out.add(Technology.MAVEN);
                else if (text.contains("http://www.w3.org/2001/XMLSchema")) out.add(Technology.XSD);
                else out.add(Technology.XML);
                if (name.equals("pom.xml") && text.contains("spring-boot")) out.add(Technology.SPRING_BOOT);
            }
            case "json" -> {
                if (name.equals("package.json")) out.add(Technology.NPM);
                out.add(Technology.JSON);
                if (OPENAPI.matcher(text).find()) out.add(Technology.OPENAPI);
                else if (SWAGGER.matcher(text).find()) out.add(Technology.SWAGGER);
                else if (JSON_SCHEMA.matcher(text).find() || name.endsWith(".schema.json")) out.add(Technology.JSON_SCHEMA);
            }
            case "yaml", "yml" -> {
                out.add(Technology.YAML);
                if (OPENAPI.matcher(text).find()) out.add(Technology.OPENAPI);
                else if (SWAGGER.matcher(text).find()) out.add(Technology.SWAGGER);
            }
            case "gradle" -> {
                out.add(Technology.GRADLE);
                if (text.contains("org.springframework.boot")) out.add(Technology.SPRING_BOOT);
            }
            default -> {
                // Members of IBM i source files often have no extension; COBOL and RPG show by their content.
                if (ext.isEmpty() || ext.equals("txt") || ext.equals("mbr")) {
                    if (RPG.matcher(text).find()) out.add(Technology.RPG);
                    else if (COBOL.matcher(text).find()) out.add(Technology.COBOL);
                }
            }
        }
        if (name.equals("build.gradle.kts") && text.contains("org.springframework.boot")) out.add(Technology.SPRING_BOOT);
        if (name.equals("build.gradle.kts")) out.add(Technology.GRADLE);
        return out;
    }
}
