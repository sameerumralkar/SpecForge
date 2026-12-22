package dev.specbuilder.logging;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** What the call trace may say about an argument: what identifies or sizes it, never its content or a secret. */
class CallTracingTest {

    record OrderRequest(String customerNote) {
    }

    @SuppressWarnings("unused")
    void signIn(String username, String password, String apiToken, UUID projectId, OrderRequest body, List<String> names, String readme) {
    }

    @Test
    void summarizesArgumentsWithoutContentOrSecrets() throws Exception {
        var m = getClass().getDeclaredMethod("signIn", String.class, String.class, String.class, UUID.class, OrderRequest.class, List.class, String.class);
        UUID id = UUID.randomUUID();
        String line = CallTracing.arguments(m, new Object[]{"maya", "Secret-pass-1", "abc123", id, new OrderRequest("call me"),
                List.of("a", "b"), "a long text\nwith lines that is the content of a file and should never be written into the log at all"});
        assertThat(line).contains("username=maya", "password=(hidden)", "apiToken=(hidden)", "projectId=" + id, "body=OrderRequest",
                "names=List(2)", "readme=(text, ");
        assertThat(line).doesNotContain("Secret-pass-1", "abc123", "call me", "never be written");
        assertThat(CallTracing.summary(Map.of("a", 1))).isEqualTo("Map(1)");
        assertThat(CallTracing.summary(new byte[12])).isEqualTo("(12 bytes)");
    }
}
