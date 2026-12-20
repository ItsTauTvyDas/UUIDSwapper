package me.itstautvydas.uuidswapper.database.driver;

import me.itstautvydas.uuidswapper.database.RemoteSqlDriverImplementation;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;
import me.itstautvydas.uuidswapper.processor.ReadMeTitle;

import java.util.List;
import java.util.Properties;

@SuppressWarnings("unused")
@ReadMeTitle(value = "(Database Driver) PostgreSQL Implementation", order = -995)
@ReadMeDescription("PostgreSQL (JDBC) server driver to use for caching player data. The driver is not bundled with the plugin but you have the ability to automatically download it and load it.")
@ReadMeCallSuperClass()
public class PostgreSQLImplementation extends RemoteSqlDriverImplementation {
    @Override
    protected String getDriverClassName() {
        return "org.postgresql.Driver";
    }

    @Override
    protected String getUrlScheme() {
        return "jdbc:postgresql";
    }

    @Override
    protected void addTimeoutProperties(Properties properties, long timeout) {
        var seconds = String.valueOf(Math.max(1, (timeout + 999) / 1000));
        properties.setProperty("connectTimeout", seconds);
        properties.setProperty("socketTimeout", seconds);
    }

    @Override
    protected String millis(String column) {
        return "CAST(EXTRACT(EPOCH FROM " + column + ") * 1000 AS BIGINT)";
    }

    @Override
    protected String textType() {
        return "TEXT";
    }

    @Override
    protected String keyType() {
        return "VARCHAR(36)";
    }

    @Override
    protected String timestampType() {
        return "TIMESTAMPTZ";
    }

    @Override
    protected String upsert(String table, List<String> columns) {
        return "INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES (" + placeholders(columns.size())
                + ") ON CONFLICT (" + KEY_ORIGINAL_UUID + ") DO UPDATE SET " + updateAssignments(columns, column -> "EXCLUDED." + column);
    }
}
