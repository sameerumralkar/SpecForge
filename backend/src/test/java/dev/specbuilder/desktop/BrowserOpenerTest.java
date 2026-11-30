package dev.specbuilder.desktop;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Opening the browser on each operating system. */
class BrowserOpenerTest {

    @Test
    void usesEachSystemsOwnOpener() {
        String url = "http://localhost:8080/";
        assertThat(BrowserOpener.command("Windows 11", url)).containsExactly("rundll32", "url.dll,FileProtocolHandler", url);
        assertThat(BrowserOpener.command("Mac OS X", url)).containsExactly("open", url);
        assertThat(BrowserOpener.command("Linux", url)).containsExactly("xdg-open", url);
    }
}
