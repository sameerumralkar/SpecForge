package dev.specbuilder.domain;

import dev.specbuilder.validation.ValidationErrors;

import java.util.*;

/**
 * The languages SpecForge keeps text in: English, the main text of everything, and translations into Thai, Bahasa
 * Indonesia, Malay, Chinese (Simplified) and Vietnamese. Translations are typed in by people: SpecForge never sends
 * text to a translation service.
 */
public final class Languages {

    private Languages() {
    }

    /** The main language: what every text is written in first. */
    public static final String MAIN = "en";

    /** The other languages, as BCP 47 tags, with their names. */
    /** The other languages, as BCP 47 tags, in the order shown everywhere. */
    public static final List<String> ORDER = List.of("th", "id", "ms", "zh-CN", "vi");

    /** Their names. */
    public static final Map<String, String> NAMES = Map.of("en", "English", "th", "Thai", "id", "Bahasa Indonesia", "ms", "Malay",
            "zh-CN", "Chinese (Simplified)", "vi", "Vietnamese");

    /**
     * Translations as given, checked and cleaned: known languages only, known properties only (each at most
     * {@code maxLength}), blanks dropped, languages with nothing left dropped. Null keeps nothing.
     */
    public static Map<String, Map<String, String>> clean(Map<String, Map<String, String>> given, Map<String, Integer> maxLength, String at,
                                                         ValidationErrors errors) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        if (given == null) return out;
        for (Map.Entry<String, Map<String, String>> e : given.entrySet()) {
            String lang = tag(e.getKey());
            if (lang == null) {
                errors.add(at, "'" + e.getKey() + "' is not a language SpecForge keeps: use " + String.join(", ", ORDER));
                continue;
            }
            Map<String, String> texts = new LinkedHashMap<>();
            if (e.getValue() != null) {
                for (Map.Entry<String, String> t : e.getValue().entrySet()) {
                    Integer max = maxLength.get(t.getKey());
                    if (max == null) {
                        errors.add(at + "." + lang, "'" + t.getKey() + "' can't be translated here: use " + String.join(", ", maxLength.keySet()));
                        continue;
                    }
                    String text = ValidationErrors.trimToNull(t.getValue());
                    if (text == null) continue;
                    errors.maxLength(at + "." + lang + "." + t.getKey(), text, max);
                    texts.put(t.getKey(), text);
                }
            }
            if (!texts.isEmpty()) out.put(lang, texts);
        }
        Map<String, Map<String, String>> ordered = new LinkedHashMap<>();
        for (String lang : ORDER) if (out.containsKey(lang)) ordered.put(lang, out.get(lang));
        return ordered;
    }

    /** The tag as SpecForge spells it (zh-cn and zh_CN are zh-CN), or null when it isn't one of the languages. */
    public static String tag(String given) {
        if (given == null) return null;
        String g = given.trim().replace('_', '-');
        for (String lang : ORDER) if (lang.equalsIgnoreCase(g)) return lang;
        return null;
    }

    /** One property in every language that has it: {"th": "...", ...}. */
    public static Map<String, String> property(Map<String, Map<String, String>> translations, String property) {
        Map<String, String> out = new LinkedHashMap<>();
        if (translations != null) translations.forEach((lang, texts) -> { if (texts.get(property) != null) out.put(lang, texts.get(property)); });
        return out;
    }
}
