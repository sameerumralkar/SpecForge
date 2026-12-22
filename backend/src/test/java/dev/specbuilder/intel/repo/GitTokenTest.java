package dev.specbuilder.intel.repo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A scan's token goes with a user name: the one given, else x-token-auth; never printed. */
class GitTokenTest {

    @Test
    void sendsTheTokenWithTheUserNameGivenElseXTokenAuth() {
        assertThat(WorkspaceService.GitToken.of("maya.tan", "s3cret").username()).isEqualTo("maya.tan");
        assertThat(WorkspaceService.GitToken.of("  ", "s3cret").username()).isEqualTo("x-token-auth");
        assertThat(WorkspaceService.GitToken.of(null, "s3cret").username()).isEqualTo("x-token-auth");
        assertThat(WorkspaceService.GitToken.of("maya.tan", " ")).isNull();
        assertThat(WorkspaceService.GitToken.of("maya.tan", "s3cret").toString()).doesNotContain("s3cret");
    }
}
