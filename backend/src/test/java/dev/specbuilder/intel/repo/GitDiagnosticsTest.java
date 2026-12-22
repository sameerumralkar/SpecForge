package dev.specbuilder.intel.repo;

import org.eclipse.jgit.api.errors.TransportException;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;

/** The Git failure explanations the scan log and the scan's message carry, and that nothing secret is logged. */
class GitDiagnosticsTest {

    static TransportException failure(String message, Throwable cause) {
        return new TransportException(message, cause);
    }

    @Test
    void urlsLoseUserNamesAndPasswords() {
        assertThat(GitDiagnostics.redact("https://maya:s3cret@bitbucket.example.com/scm/cus/customer.git?x=1"))
                .isEqualTo("https://bitbucket.example.com/scm/cus/customer.git").doesNotContain("s3cret");
        assertThat(GitDiagnostics.redact("http://proxyuser:pw@proxy.corp:8080")).isEqualTo("http://proxy.corp:8080");
    }

    @Test
    void namesEveryCauseAndWhatUsuallyCausesIt() {
        var pkix = failure("https://bitbucket.example.com/scm/x.git: cannot open git-upload-pack",
                new SSLHandshakeException("PKIX path building failed: unable to find valid certification path to requested target"));
        assertThat(GitDiagnostics.causes(pkix)).contains("TransportException", "<- SSLHandshakeException: PKIX path building failed");
        assertThat(GitDiagnostics.hint(pkix)).contains("isn't trusted by Java", "javax.net.ssl.trustStore");

        assertThat(GitDiagnostics.hint(failure("x", new UnknownHostException("bitbucket.example.com")))).contains("doesn't resolve", "proxyHost");
        assertThat(GitDiagnostics.hint(failure("x", new SocketTimeoutException("Connect timed out")))).contains("timed out", "proxy");
        assertThat(GitDiagnostics.hint(failure("https://x/y.git: not authorized", null))).contains("x-token-auth", "user name it was sent with");
        assertThat(GitDiagnostics.hint(failure("Remote branch 'develop' not found in upstream origin", null))).contains("branch doesn't exist");
        assertThat(GitDiagnostics.hint(failure("something else entirely", null))).isNull();
    }
}
