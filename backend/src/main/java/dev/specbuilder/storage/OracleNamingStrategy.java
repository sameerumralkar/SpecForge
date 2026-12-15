package dev.specbuilder.storage;

import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;

import java.util.Locale;
import java.util.Map;

/**
 * Spring Boot's usual names (createdAt → created_at), except for the columns whose names Oracle reserves: those get
 * the names the Oracle migrations (db/oracle) give them. Used by the "oracle" profile only.
 */
public class OracleNamingStrategy extends CamelCaseToUnderscoresNamingStrategy {

    /** Column → its name on Oracle. LEVEL is a reserved word there. */
    public static final Map<String, String> RENAMED_COLUMNS = Map.of("level", "cap_level");

    @Override
    public Identifier toPhysicalColumnName(Identifier name, JdbcEnvironment context) {
        Identifier physical = super.toPhysicalColumnName(name, context);
        if (physical == null) return null;
        String renamed = RENAMED_COLUMNS.get(physical.getText().toLowerCase(Locale.ROOT));
        return renamed == null ? physical : Identifier.toIdentifier(renamed, physical.isQuoted());
    }
}
