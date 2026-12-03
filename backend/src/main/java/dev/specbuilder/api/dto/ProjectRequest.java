package dev.specbuilder.api.dto;

import dev.specbuilder.domain.DtoStyle;
import dev.specbuilder.domain.ImplementationStyle;

/**
 * Create or change a project. The generated value classes: {@code dtoSuffix} is added to every class name ("VO"
 * gives OrderVO; null for none), {@code dtoPackage} is their package under the base package (null means "dto"),
 * {@code dtoStyle} is CLASS (getters and setters) or RECORD (Java records). Left out on a change, they stay as they are.
 */
public record ProjectRequest(
        String name,
        String basePackage,
        String version,
        String description,
        ImplementationStyle defaultImplementationStyle,
        Boolean allowCircularReferences,
        String dtoSuffix,
        String dtoPackage,
        DtoStyle dtoStyle) {

    public ProjectRequest(String name, String basePackage, String version, String description,
                          ImplementationStyle defaultImplementationStyle, Boolean allowCircularReferences) {
        this(name, basePackage, version, description, defaultImplementationStyle, allowCircularReferences, null, null, null);
    }
}
