package me.itstautvydas.uuidswapper.database.driver;

import com.google.gson.annotations.SerializedName;
import lombok.Getter;
import me.itstautvydas.uuidswapper.database.SqlDriverImplementation;
import me.itstautvydas.uuidswapper.multiplatform.MultiPlatform;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;
import me.itstautvydas.uuidswapper.processor.ReadMeTitle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Properties;

@SuppressWarnings({"SqlNoDataSourceInspection", "FieldMayBeFinal", "unused"})
@Getter
@ReadMeTitle(value = "(Database Driver) SQLite Implementation", order = -997)
@ReadMeDescription("SQLite (JDBC) file-based driver to use for caching player data. The driver is not bundled with the plugin but you have the ability to automatically download it and load it.")
@ReadMeCallSuperClass()
public class SQLiteImplementation extends SqlDriverImplementation {
    private transient Path databaseFilePath;

    @SerializedName("file")
    @ReadMeDescription("File to store SQLite database")
    private String fileName;

    @Override
    protected boolean prepare() {
        databaseFilePath = MultiPlatform.get()
                .getDataDirectory()
                .resolve(fileName)
                .toAbsolutePath();
        try {
            Files.createDirectories(databaseFilePath.getParent());
            return true;
        } catch (Exception ex) {
            error("Failed to create directories for %s", ex, databaseFilePath);
            return false;
        }
    }

    @Override
    public void clean() {
        super.clean();
        databaseFilePath = null;
    }

    @Override
    protected String getDriverClassName() {
        return "org.sqlite.JDBC";
    }

    @Override
    protected String createConnectionUrl() {
        return "jdbc:sqlite:" + databaseFilePath;
    }

    @Override
    protected void addConnectionProperties(Properties properties) {
        properties.setProperty("busy_timeout", String.valueOf(getTimeout()));
    }

    @Override
    protected String millis(String column) {
        return "CAST(strftime('%s', " + column + ") AS INTEGER) * 1000";
    }

    @Override
    protected String textType() {
        return "TEXT";
    }

    @Override
    protected String keyType() {
        return "TEXT";
    }

    @Override
    protected String timestampType() {
        return "TIMESTAMP";
    }

    @Override
    protected String upsert(String table, List<String> columns) {
        return "INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES (" + placeholders(columns.size())
                + ") ON CONFLICT(" + KEY_ORIGINAL_UUID + ") DO UPDATE SET " + updateAssignments(columns, column -> "excluded." + column);
    }

    @Override
    protected void migrateTables(Connection connection) throws SQLException {
        addColumnIfMissing(connection, RANDOM_PLAYER_CACHE_TABLE, KEY_PROPERTIES, "TEXT NULL");
    }

    private void addColumnIfMissing(Connection connection, String table, String column, String definition) throws SQLException {
        try (var stmt = connection.createStatement();
             var resultSet = stmt.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (resultSet.next())
                if (column.equalsIgnoreCase(resultSet.getString("name")))
                    return;
        }
        try (var stmt = connection.createStatement()) {
            stmt.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
        debug("Added missing column %s to %s table", column, table);
    }
}
