package dev.specbuilder.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

/**
 * Copy mode: with --specforge.copy-from.url (and .username, .password), SpecForge makes its schema in the database it
 * is set up for (e.g. PostgreSQL, with --spring.profiles.active=postgres), copies everything from the other database
 * into it, prints what it copied, and stops. It runs before anything else at startup, so no admin account or sample is
 * added; and it starts no web server. See the README, "Move existing data to PostgreSQL".
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name = "specforge.copy-from.url")
public class DatabaseCopyRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DatabaseCopyRunner.class);

    private final DataSource target;
    private final ConfigurableApplicationContext context;
    private final String url;
    private final String username;
    private final String password;
    private final boolean replace;

    public DatabaseCopyRunner(DataSource target, ConfigurableApplicationContext context,
                              @Value("${specforge.copy-from.url}") String url,
                              @Value("${specforge.copy-from.username:}") String username,
                              @Value("${specforge.copy-from.password:}") String password,
                              @Value("${specforge.copy-from.replace:false}") boolean replace) {
        this.target = target;
        this.context = context;
        this.url = url;
        this.username = username;
        this.password = password;
        this.replace = replace;
    }

    @Override
    public void run(ApplicationArguments args) {
        int code = 0;
        log.info("Copying SpecForge's data from {} ...", url);
        try (Connection from = DriverManager.getConnection(url, username, password); Connection to = target.getConnection()) {
            from.setReadOnly(true);
            List<DatabaseCopier.TableCount> counts = new DatabaseCopier(from, to, log::info).copy(replace);
            long rows = counts.stream().mapToLong(DatabaseCopier.TableCount::target).sum();
            log.info("Copied {} rows in {} tables into {}. Start SpecForge normally (without --specforge.copy-from.url) to use it.",
                    rows, counts.size(), to.getMetaData().getURL());
        } catch (DatabaseCopier.CopyRefused e) {
            log.error("Nothing was copied: {}", e.getMessage());
            code = 2;
        } catch (Exception e) {
            log.error("Nothing was copied (the target is as it was): {}", e.getMessage(), e);
            if (url.startsWith("jdbc:h2:file:") && String.valueOf(e.getMessage()).contains("lock")) {
                log.error("The H2 database is in use: stop the SpecForge that uses it first.");
            }
            code = 1;
        }
        int exit = code;
        System.exit(SpringApplication.exit(context, () -> exit));
    }
}
