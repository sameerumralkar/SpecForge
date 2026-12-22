<#import "/lib/java.ftl" as j>
package ${project.basePackage}.error;

/**
 * The error codes of ${j.doc(project.name)}, from the SpecForge error-code inventory. Error responses carry the
 * code in the problem's "code" property, named Application code + Repository + Error code: each API puts its
 * application's and repository's prefix in front of the code here (PAY-SGQR-E1001).
 */
public enum ErrorCatalog {
<#list model.errorCodes as c>

    /** ${c.category}<#if c.description??>: ${j.doc(c.description)}</#if> */
    ${c.constant}("${c.code}", ${c.status}, ${c.message}<#if c.messages != "java.util.Map.of()">, ${c.messages}</#if>)<#if c?has_next>,<#else>;</#if>
</#list>

    private final String code;
    private final int status;
    private final String message;
    /** The message in other languages, by language tag ("th", "zh-CN"…). */
    private final java.util.Map<String, String> messages;

    ErrorCatalog(String code, int status, String message) {
        this(code, status, message, java.util.Map.of());
    }

    ErrorCatalog(String code, int status, String message, java.util.Map<String, String> messages) {
        this.code = code;
        this.status = status;
        this.message = message;
        this.messages = messages;
    }

    public String code() {
        return code;
    }

    public int status() {
        return status;
    }

    public String message() {
        return message;
    }

    /** The code as an API with this prefix answers with it ("PAY-SGQR" + "E1001"); the code itself with no prefix. */
    public String code(String prefix) {
        return prefix == null ? code : prefix + "-" + code;
    }

    /** The entry with this code (a field rule's validation message is its code), if there is one. */
    public static java.util.Optional<ErrorCatalog> find(String code) {
        for (ErrorCatalog c : values()) {
            if (c.code.equals(code)) {
                return java.util.Optional.of(c);
            }
        }
        return java.util.Optional.empty();
    }

    /** The exception for an API with this prefix: the full code, this status and message. */
    public RuleViolationException violationFor(String prefix) {
        return new RuleViolationException(status, code(prefix), message, messages);
    }

    /** The exception that answers with this code, its status and its message. */
    public RuleViolationException violation() {
        return new RuleViolationException(status, code, message, messages);
    }

    /** The same, with a more specific message. */
    public RuleViolationException violation(String detail) {
        return new RuleViolationException(status, code, detail);
    }
}
