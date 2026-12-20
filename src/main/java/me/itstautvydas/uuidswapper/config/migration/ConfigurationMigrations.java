package me.itstautvydas.uuidswapper.config.migration;

import com.google.gson.JsonObject;
import me.itstautvydas.uuidswapper.helper.SimplifiedLogger;

import java.util.List;

public final class ConfigurationMigrations {
    private static final String PREFIX = "ConfigurationMigration";

    private static final List<ConfigurationMigration> MIGRATIONS = List.of(
    );

    public static final int CURRENT_VERSION = MIGRATIONS.size() + 1;

    private ConfigurationMigrations() {}

    public static void migrate(JsonObject configuration, int fromVersion, SimplifiedLogger logger) {
        for (var version = Math.max(1, fromVersion); version < CURRENT_VERSION; version++) {
            var migration = MIGRATIONS.get(version - 1);
            logger.logInfo(PREFIX, "v%s -> v%s: %s", version, version + 1, migration.getDescription());
            migration.apply(configuration);
        }
    }
}
