package dev.specbuilder.logging;

import dev.specbuilder.security.AuthProperties;
import dev.specbuilder.security.Feature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;

/** Once started: how this SpecForge is set up (database, sign-in, data and log files), the first thing to check. */
@Component
public class StartupLog {

    private static final Logger log = LoggerFactory.getLogger(StartupLog.class);

    private final DataSource dataSource;
    private final AuthProperties auth;
    private final Environment env;

    public StartupLog(DataSource dataSource, AuthProperties auth, Environment env) {
        this.dataSource = dataSource;
        this.auth = auth;
        this.env = env;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void started() {
        String database;
        try (Connection c = dataSource.getConnection()) {
            var meta = c.getMetaData();
            database = meta.getDatabaseProductName() + " " + meta.getDatabaseProductVersion().lines().findFirst().orElse("")
                    + " at " + withoutSecrets(meta.getURL()) + " as " + meta.getUserName();
        } catch (Exception e) {
            database = "not reachable (" + e.getMessage() + ")";
        }
        log.info("SpecForge is ready. Profiles: {}. Database: {}.", profiles(), database);
        log.info("Sign-in: {}; four-eyes approval: {}; Bitbucket sign-in: {}; edition features: {}.",
                auth.isEnabled() ? "on" : "off (everyone is a local admin)", auth.isEnabled() && auth.isFourEyes() ? "on" : "off",
                auth.isEnabled() && auth.getBitbucket().isEnabled() ? "on (" + auth.getBitbucket().getUrl() + ")" : "off",
                Feature.editionFeatures().isEmpty() ? "none" : Feature.editionFeatures());
        log.info("Data folder: {}; log file: {}.", env.getProperty("specforge.data-dir", "./data"),
                env.getProperty("logging.file.name", "none (console only)"));
    }

    private String profiles() {
        String[] active = env.getActiveProfiles();
        return active.length == 0 ? "default" : String.join(", ", Arrays.asList(active));
    }

    /** A JDBC URL without passwords that may be written into it. */
    static String withoutSecrets(String url) {
        return url == null ? null : url.replaceAll("(?i)(password|pwd)=[^;&]*", "$1=***").replaceAll("//[^/@]*:[^/@]*@", "//***@").replaceAll("(?i)(:thin:)[^@/]+/[^@]+@", "$1***@");
    }
}
