package dev.specbuilder.security;

import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A browser, for tests: keeps the session and the XSRF-TOKEN cookie, and sends the token back as the page does. */
class SignedInClient {

    static final JsonMapper JSON = JsonMapper.builder().build();

    record Response(int status, JsonNode json) {
        Response expect(int expected) {
            assertThat(status).as("HTTP status, body: %s", json).isEqualTo(expected);
            return this;
        }

        String id() {
            return json.get("id").asString();
        }
    }

    private final MockMvc mvc;
    private MockHttpSession session = new MockHttpSession();
    private String xsrf;
    boolean sendCsrf = true;

    SignedInClient(MockMvc mvc) {
        this.mvc = mvc;
        get("/api/auth/methods");
    }

    Response signIn(String username, String password) {
        return signIn(username, password, "BUILTIN");
    }

    Response signIn(String username, String password, String source) {
        return post("/api/auth/login", Map.of("username", username, "password", password, "source", source));
    }

    Response call(HttpMethod method, String url, Object body) {
        try {
            MockHttpServletRequestBuilder r = MockMvcRequestBuilders.request(method, url).session(session).accept(MediaType.APPLICATION_JSON);
            if (xsrf != null) {
                r.cookie(new Cookie("XSRF-TOKEN", xsrf));
                if (sendCsrf) r.header("X-XSRF-TOKEN", xsrf);
            }
            if (body != null) r.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
            MvcResult result = mvc.perform(r).andReturn();
            if (result.getRequest().getSession(false) instanceof MockHttpSession s) session = s;
            Cookie c = result.getResponse().getCookie("XSRF-TOKEN");
            if (c != null) xsrf = c.getValue() == null || c.getValue().isEmpty() ? null : c.getValue();
            String content = result.getResponse().getContentAsString();
            return new Response(result.getResponse().getStatus(), content.isEmpty() ? JSON.nullNode() : JSON.readTree(content));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Response get(String url) { return call(HttpMethod.GET, url, null); }
    Response post(String url, Object body) { return call(HttpMethod.POST, url, body); }
    Response put(String url, Object body) { return call(HttpMethod.PUT, url, body); }
    Response delete(String url) { return call(HttpMethod.DELETE, url, null); }
}
