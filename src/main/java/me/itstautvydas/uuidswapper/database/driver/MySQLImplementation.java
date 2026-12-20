package me.itstautvydas.uuidswapper.database.driver;

import me.itstautvydas.uuidswapper.database.RemoteSqlDriverImplementation;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;
import me.itstautvydas.uuidswapper.processor.ReadMeTitle;

import java.util.List;
import java.util.Properties;

@SuppressWarnings("unused")
@ReadMeTitle(value = "(Database Driver) MySQL Implementation", order = -996)
@ReadMeDescription("MySQL/MariaDB (JDBC) server driver to use for caching player data. The driver is not bundled with the plugin but you have the ability to automatically download it and load it.")
@ReadMeCallSuperClass()
public class MySQLImplementation extends RemoteSqlDriverImplementation {
    @Override
    protected String getDriverClassName() {
        return "com.mysql.cj.jdbc.Driver";
    }

    @Override
    protected String getUrlScheme() {
        return "jdbc:mysql";
    }

    @Override
    protected void addTimeoutProperties(Properties properties, long timeout) {
        properties.setProperty("connectTimeout", String.valueOf(timeout));
        properties.setProperty("socketTimeout", String.valueOf(timeout));
    }

    @Override
    protected String millis(String column) {
        return "CAST(UNIX_TIMESTAMP(" + column + ") * 1000 AS SIGNED)";
    }

    @Override
    protected String textType() {
        return "MEDIUMTEXT";
    }

    @Override
    protected String keyType() {
        return "VARCHAR(36)";
    }

    @Override
    protected String timestampType() {
        return "TIMESTAMP";
    }

    @Override
    protected String upsert(String table, List<String> columns) {
        return "INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES (" + placeholders(columns.size())
                + ") ON DUPLICATE KEY UPDATE " + updateAssignments(columns, column -> "VALUES(" + column + ")");
    }
}
