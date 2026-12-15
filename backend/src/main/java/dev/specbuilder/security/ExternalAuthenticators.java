package dev.specbuilder.security;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/** Checks a username and password (or token) against Bitbucket, as configured in specforge.auth.bitbucket. SpecForge never stores them. */
@Component
public class ExternalAuthenticators {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ExternalAuthenticators.class);

    /** Who Bitbucket says the person is. */
    public record Identity(String username, String displayName, String email) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final AuthProperties properties;

    public ExternalAuthenticators(AuthProperties properties) {
        this.properties = properties;
    }

    /**
     * Asks Bitbucket who the credentials belong to. Data Center: GET /rest/api/latest/users/{username} with the
     * username and password (or a personal access token). Cloud: GET /2.0/user with the username and an app password.
     */
    public Identity bitbucket(String username, String password) {
        AuthProperties.Bitbucket b = properties.getBitbucket();
        if (!b.isEnabled()) throw new BadCredentialsException("Bitbucket sign-in is not turned on");
        if (password == null || password.isEmpty()) throw new BadCredentialsException("empty password");
        boolean cloud = b.getType() == AuthProperties.Bitbucket.Type.CLOUD;
        String base = (b.getUrl().isBlank() && cloud ? "https://api.bitbucket.org" : b.getUrl()).replaceAll("/+$", "");
        String path = cloud ? "/2.0/user" : "/rest/api/latest/users/" + URLEncoder.encode(username, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(b.getTimeoutSeconds()))
                .header("Accept", "application/json")
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8)))
                .GET().build();
        HttpResponse<String> response;
        long start = System.nanoTime();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(b.getTimeoutSeconds())).build()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("Bitbucket sign-in check for {} failed: {} at {}{}", username, e.toString(), base, path);
            throw new BitbucketUnavailable("Bitbucket didn't answer (" + e.getClass().getSimpleName() + ")", e);
        }
        // Never the password or token: only who, where and what Bitbucket said.
        log.debug("Bitbucket sign-in check for {}: {} {} in {} ms", username, base + path, response.statusCode(),
                (System.nanoTime() - start) / 1_000_000);
        if (response.statusCode() == 401 || response.statusCode() == 403 || response.statusCode() == 404) {
            throw new BadCredentialsException("Bitbucket refused the credentials (" + response.statusCode() + ")");
        }
        if (response.statusCode() / 100 != 2) {
            throw new BitbucketUnavailable("Bitbucket answered " + response.statusCode(), null);
        }
        JsonNode body = JSON.readTree(response.body());
        String name = cloud ? text(body, "username", username) : text(body, "name", username);
        String display = cloud ? text(body, "display_name", null) : text(body, "displayName", null);
        String email = cloud ? null : text(body, "emailAddress", null);
        return new Identity(name, display, email);
    }

    private static String text(JsonNode node, String field, String fallback) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() || v.asString().isBlank() ? fallback : v.asString();
    }

    /** Bitbucket couldn't be reached: not the person's fault, so not counted as a failed sign-in. */
    public static class BitbucketUnavailable extends AuthenticationException {
        public BitbucketUnavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
