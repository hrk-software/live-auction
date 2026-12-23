package dev.liveauction.app;

import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Runs the engine's schema.sql as Flyway version 1. The engine tests use the same file, so the
 * schema exists only once. Flyway remembers that it ran, so a restart does not run it again.
 */
@Component
public class V1__CreateSchema extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        String sql = new ClassPathResource("schema.sql").getContentAsString(StandardCharsets.UTF_8);
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute(sql);
        }
    }
}
