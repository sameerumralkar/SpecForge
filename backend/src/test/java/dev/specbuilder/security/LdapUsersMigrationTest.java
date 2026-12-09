package dev.specbuilder.security;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/** LDAP sign-in was removed: people who signed in with LDAP become SpecForge accounts waiting for a password. */
class LdapUsersMigrationTest {

    @Test
    void ldapUsersBecomeSpecForgeAccountsWithoutAPassword() throws Exception {
        String url = "jdbc:h2:mem:ldap-migration;DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url, "sa", "").target("19").load().migrate();
        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement st = c.createStatement()) {
            st.execute("insert into app_user (id, username, username_key, source, password_hash, active, must_change_password,"
                    + " failed_attempts, created_at) values (random_uuid(), 'alice', 'alice', 'LDAP', null, true, false, 3, current_timestamp)");
            st.execute("insert into app_user (id, username, username_key, source, password_hash, active, must_change_password,"
                    + " failed_attempts, created_at) values (random_uuid(), 'bob', 'bob', 'BITBUCKET', null, true, false, 0, current_timestamp)");

            Flyway.configure().dataSource(url, "sa", "").load().migrate();

            try (ResultSet rs = st.executeQuery("select username, source, password_hash, must_change_password, failed_attempts"
                    + " from app_user where username in ('alice', 'bob') order by username")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("source")).isEqualTo("BUILTIN");
                assertThat(rs.getString("password_hash")).isNull();
                assertThat(rs.getBoolean("must_change_password")).isTrue();
                assertThat(rs.getInt("failed_attempts")).isZero();
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("source")).isEqualTo("BITBUCKET");
            }
        }
    }
}
