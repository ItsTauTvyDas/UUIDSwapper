package me.itstautvydas.uuidswapper.database;

import lombok.Getter;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;

import java.util.Properties;

@SuppressWarnings({"FieldMayBeFinal", "unused"})
@Getter
@ReadMeCallSuperClass()
public abstract class RemoteSqlDriverImplementation extends SqlDriverImplementation {
    @ReadMeDescription("Database server host")
    private String host;
    @ReadMeDescription("Database server port")
    private int port;
    @ReadMeDescription("Database name")
    private String database;
    @ReadMeDescription("Database user")
    private String username;
    @ReadMeDescription("Database user's password")
    private String password;

    protected abstract String getUrlScheme();

    protected abstract void addTimeoutProperties(Properties properties, long timeout);

    @Override
    protected boolean prepare() {
        if (host == null || host.isBlank()) {
            error("Database host is not set!", null);
            return false;
        }
        if (database == null || database.isBlank()) {
            error("Database name is not set!", null);
            return false;
        }
        return true;
    }

    @Override
    protected String createConnectionUrl() {
        return getUrlScheme() + "://" + host + ":" + port + "/" + database;
    }

    @Override
    protected void addConnectionProperties(Properties properties) {
        if (username != null)
            properties.setProperty("user", username);
        if (password != null)
            properties.setProperty("password", password);
        if (getTimeout() > 0)
            addTimeoutProperties(properties, getTimeout());
    }
}
