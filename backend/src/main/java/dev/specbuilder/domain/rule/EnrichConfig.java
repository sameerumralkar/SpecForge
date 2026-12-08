package dev.specbuilder.domain.rule;

import dev.specbuilder.domain.HttpMethod;
import dev.specbuilder.validation.ValidationErrors;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.Set;
import java.util.UUID;

/**
 * Calls another service and stores the result in a field of the current payload.
 * <p>
 * {@code endpointId}: the API being called, when it is one of the project's REST endpoints. Its method, path, request
 * and response objects are then used (resolved when the code is generated, so they follow changes to that API), and
 * {@code url} (e.g. a full URL), {@code requestPayloadId} and {@code responsePayloadId} only need setting to override
 * them. {@code requestPayloadId}: the object sent as the body (POST, PUT, PATCH); it is built from the current payload
 * by matching field names. Left out, the current payload itself is sent.
 */
public record EnrichConfig(
        @NotBlank @Pattern(regexp = "[a-z][a-z0-9-]*", message = "use lower-case letters, digits and dashes, e.g. customer-service")
        String serviceName,
        HttpMethod httpMethod,
        String url,
        UUID responsePayloadId,
        String targetField,
        @Min(100) @Max(120000) Integer timeoutMs,
        Mode mode,
        UUID endpointId,
        UUID requestPayloadId) implements RuleConfig {

    public enum Mode { ENRICH, POLL_ENRICH }

    public EnrichConfig {
        httpMethod = httpMethod == null ? HttpMethod.GET : httpMethod;
        timeoutMs = timeoutMs == null ? 2000 : timeoutMs;
        mode = mode == null ? Mode.ENRICH : mode;
        url = url == null || url.isBlank() ? null : url.trim();
    }

    /** Before linked APIs and request objects. */
    public EnrichConfig(String serviceName, HttpMethod httpMethod, String url, UUID responsePayloadId, String targetField,
                        Integer timeoutMs, Mode mode) {
        this(serviceName, httpMethod, url, responsePayloadId, targetField, timeoutMs, mode, null, null);
    }

    /**
     * The same call with the linked API's method and path, and its request and response objects where this rule does not
     * choose its own.
     */
    public EnrichConfig resolvedWith(HttpMethod apiMethod, String apiPath, UUID apiRequestPayloadId, UUID apiResponsePayloadId) {
        return new EnrichConfig(serviceName, apiMethod, url != null ? url : apiPath,
                responsePayloadId != null ? responsePayloadId : apiResponsePayloadId, targetField, timeoutMs, mode, endpointId,
                requestPayloadId != null ? requestPayloadId : apiRequestPayloadId);
    }

    @Override
    public void validate(ValidationErrors errors, String prefix) {
        if (url == null && endpointId == null) {
            errors.add(prefix + "url", "give the URL, or choose the API being called");
        }
        if (url != null && !url.isBlank()
                && !(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("/") || url.startsWith("${"))) {
            errors.add(prefix + "url", "start with http://, https://, / (relative to the service's base URL) or a ${property}");
        }
    }

    @Override
    public Set<UUID> payloadRefs() {
        Set<UUID> refs = new java.util.TreeSet<>();
        if (responsePayloadId != null) refs.add(responsePayloadId);
        if (requestPayloadId != null) refs.add(requestPayloadId);
        return refs;
    }

    @Override
    public String summary(SummaryContext ctx) {
        String result = responsePayloadId == null ? "the response" : "the " + ctx.payload(responsePayloadId);
        String where = RuleConfig.blank(targetField) ? "" : " and put " + result + " into " + targetField;
        String what = url == null ? "the linked API" : httpMethod + " " + url;
        String sending = requestPayloadId == null ? "" : ", sending a " + ctx.payload(requestPayloadId);
        return "Call " + serviceName + " (" + what + sending + ", timeout " + timeoutMs + " ms)" + where + ".";
    }
}
