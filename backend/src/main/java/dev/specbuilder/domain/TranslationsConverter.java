package dev.specbuilder.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/** Stores translations as JSON: language to property to text, e.g. {"th": {"message": "..."}}. */
@Converter
public class TranslationsConverter implements AttributeConverter<Map<String, Map<String, String>>, String> {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Map<String, String>>> MAP = new TypeReference<>() { };

    @Override
    public String convertToDatabaseColumn(Map<String, Map<String, String>> values) {
        return values == null || values.isEmpty() ? null : JSON.writeValueAsString(values);
    }

    @Override
    public Map<String, Map<String, String>> convertToEntityAttribute(String column) {
        return column == null || column.isBlank() ? new LinkedHashMap<>() : JSON.readValue(column, MAP);
    }
}
