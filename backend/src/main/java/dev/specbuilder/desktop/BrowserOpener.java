package dev.specbuilder.desktop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Once SpecForge has started, says where it is running and, in the downloadable version (specforge.open-browser),
 * opens it in the default browser: with rundll32 on Windows, open on macOS, xdg-open on Linux. If that fails,
 * the address in the log is enough.
 */
@Component
public class BrowserOpener {

    private static final Logger log = LoggerFactory.getLogger(BrowserOpener.class);

    private final boolean open;
    private final String dataDir;

    public BrowserOpener(@Value("${specforge.open-browser:false}") boolean open, @Value("${specforge.data-dir:./data}") String dataDir) {
        this.open = open;
        this.dataDir = dataDir;
    }

    @EventListener
    public void ready(ApplicationReadyEvent event) {
        if (!(event.getApplicationContext() instanceof WebServerApplicationContext web) || web.getWebServer() == null) {
            return;
        }
        String url = "http://localhost:" + web.getWebServer().getPort() + "/";
        log.info("""

                ==========================================================
                  SpecForge is running at {}
                  Projects are saved in {}
                  Keep this window open while you use it; close it, or
                  press Ctrl+C, to stop SpecForge.
                ==========================================================""", url, dataDir);
        if (!open) {
            return;
        }
        try {
            new ProcessBuilder(command(System.getProperty("os.name", ""), url))
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException | RuntimeException e) {
            log.info("Could not open a browser ({}): open {} yourself.", e.getMessage(), url);
        }
    }

    /** The command that opens {@code url} in the default browser on this operating system. */
    static List<String> command(String osName, String url) {
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) return List.of("rundll32", "url.dll,FileProtocolHandler", url);
        if (os.startsWith("mac")) return List.of("open", url);
        return List.of("xdg-open", url);
    }
}
