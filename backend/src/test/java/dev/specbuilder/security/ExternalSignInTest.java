package dev.specbuilder.security;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Signing in with Bitbucket (a stub of its REST API); LDAP sign-in is no longer offered. */
@SpringBootTest(properties = {
        "specbuilder.seed-sample=false",
        "specforge.auth.enabled=true",
        "specforge.auth.initial-admin-password=Admin-pass-123",
        "specforge.data-dir=target/external-test-data",
        "spring.datasource.url=${SPECFORGE_TEST_DB_URL:jdbc:h2:mem:specforge-external-test;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc
class ExternalSignInTest {

    static HttpServer bitbucket;

    static {
        try {
            bitbucket = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            bitbucket.createContext("/rest/api/latest/users/", exchange -> {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                String expected = "Basic " + Base64.getEncoder().encodeToString("bob:bob-token-1".getBytes(StandardCharsets.UTF_8));
                byte[] body = "{\"name\":\"bob\",\"displayName\":\"Bob Lim\",\"emailAddress\":\"bob@example.com\"}".getBytes(StandardCharsets.UTF_8);
                if (expected.equals(auth) && exchange.getRequestURI().getPath().endsWith("/bob")) {
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                } else {
                    exchange.sendResponseHeaders(401, -1);
                }
                exchange.close();
            });
            bitbucket.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void servers(DynamicPropertyRegistry registry) {
        // Old LDAP settings left in a configuration are ignored.
        registry.add("specforge.auth.ldap.enabled", () -> "true");
        registry.add("specforge.auth.ldap.url", () -> "ldap://127.0.0.1:389");
        registry.add("specforge.auth.bitbucket.enabled", () -> "true");
        registry.add("specforge.auth.bitbucket.url", () -> "http://127.0.0.1:" + bitbucket.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        bitbucket.stop(0);
    }

    @Autowired
    MockMvc mvc;

    @Test
    void theSignInPageOffersSpecForgeAccountsAndBitbucketOnly() {
        JsonNode methods = new SignedInClient(mvc).get("/api/auth/methods").expect(200).json();
        assertThat(methods.findValuesAsString("source")).containsExactly("BUILTIN", "BITBUCKET");
    }

    @Test
    void signingInWithLdapIsRefused() {
        int status = new SignedInClient(mvc).signIn("alice", "alice-secret-1", "LDAP").status();
        assertThat(status).isBetween(400, 401);
    }

    @Test
    void aBitbucketUserSignsInWithTheirToken() {
        SignedInClient c = new SignedInClient(mvc);
        c.signIn("bob", "wrong", "BITBUCKET").expect(401);
        JsonNode me = c.signIn("bob", "bob-token-1", "BITBUCKET").expect(200).json();
        assertThat(me.at("/user/source").asString()).isEqualTo("BITBUCKET");
        assertThat(me.at("/user/displayName").asString()).isEqualTo("Bob Lim");
        assertThat(me.at("/user/roles").toString()).contains("Viewer");
        // An admin can give them another role; they keep signing in with Bitbucket.
        SignedInClient admin = new SignedInClient(mvc);
        admin.signIn("admin", "Admin-pass-123").expect(200);
        String maker = null, bob = null;
        for (JsonNode r : admin.get("/api/admin/roles").json()) if (r.get("name").asString().equals("SA Maker")) maker = r.get("id").asString();
        for (JsonNode u : admin.get("/api/admin/users").json()) if (u.get("username").asString().equals("bob")) bob = u.get("id").asString();
        admin.put("/api/admin/users/" + bob, Map.of("roleIds", List.of(maker))).expect(200);
        admin.put("/api/admin/users/" + bob, Map.of("password", "Some-pass-123")).expect(400);
        assertThat(c.get("/api/auth/me").json().at("/user/roles").toString()).contains("SA Maker");
    }
}
