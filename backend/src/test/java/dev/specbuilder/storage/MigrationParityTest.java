package dev.specbuilder.storage;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** Every migration (db/migration, for H2 and PostgreSQL) has its Oracle version (db/oracle), under the same version number. */
class MigrationParityTest {

    @Test
    void everyMigrationHasAnOracleVersion() throws IOException {
        Set<String> main = versions("db/migration");
        Set<String> oracle = versions("db/oracle");
        assertThat(main).isNotEmpty();
        assertThat(oracle).as("write the Oracle version of each new migration in src/main/resources/db/oracle").isEqualTo(main);
    }

    private static Set<String> versions(String folder) throws IOException {
        Set<String> out = new TreeSet<>();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath*:" + folder + "/V*__*.sql")) {
            out.add(r.getFilename().substring(1, r.getFilename().indexOf("__")));
        }
        return out;
    }
}
