package ${project.basePackage}.error;

/** ${item.doc} */
public class ${item.name} extends RuntimeException {
<#if item.name == "RuleViolationException">

    private final int status;
    private final String code;
    private final java.util.Map<String, String> messages;

    public RuleViolationException(int status, String message) {
        this(status, null, message);
    }

    /** {@code code} is an error code from ErrorCatalog, or null. */
    public RuleViolationException(int status, String code, String message) {
        this(status, code, message, null);
    }

    /** {@code messages}: the message in other languages, by language tag ("th", "zh-CN"…), or null. */
    public RuleViolationException(int status, String code, String message, java.util.Map<String, String> messages) {
        super(message);
        this.status = status;
        this.code = code;
        this.messages = messages == null ? java.util.Map.of() : messages;
    }

    /**
     * The message in the caller's language (from Accept-Language): the exact language ("zh-CN"), else the same
     * language in any country ("th-TH" gives "th"), else English.
     */
    public String getMessage(java.util.Locale locale) {
        if (locale == null || messages.isEmpty()) {
            return getMessage();
        }
        String exact = messages.get(locale.toLanguageTag());
        if (exact != null) {
            return exact;
        }
        for (var e : messages.entrySet()) {
            if (java.util.Locale.forLanguageTag(e.getKey()).getLanguage().equals(locale.getLanguage())) {
                return e.getValue();
            }
        }
        return getMessage();
    }

    public int getStatus() {
        return status;
    }

    /** The error code callers see in the problem response's "code" property, or null. */
    public String getCode() {
        return code;
    }
<#elseif item.name == "NotFoundException">

    public NotFoundException(String message) {
        super(message);
    }
<#else>

    public ${item.name}(String message, Throwable cause) {
        super(message, cause);
    }
</#if>
}
