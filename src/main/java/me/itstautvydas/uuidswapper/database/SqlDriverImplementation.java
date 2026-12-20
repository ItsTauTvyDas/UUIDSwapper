package me.itstautvydas.uuidswapper.database;

import com.google.gson.reflect.TypeToken;
import lombok.Getter;
import me.itstautvydas.uuidswapper.Utils;
import me.itstautvydas.uuidswapper.data.OnlinePlayerData;
import me.itstautvydas.uuidswapper.data.PlayerData;
import me.itstautvydas.uuidswapper.data.ProfilePropertyWrapper;
import me.itstautvydas.uuidswapper.data.Timeable;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;

import java.io.Closeable;
import java.lang.reflect.Type;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.function.Function;

@SuppressWarnings({"SqlNoDataSourceInspection", "FieldMayBeFinal", "unused"})
@Getter
@ReadMeCallSuperClass()
public abstract class SqlDriverImplementation extends ScheduledSavingDriverImplementation<Connection> implements TableBasedDriver {
    private static final Type PROPERTIES_TYPE = new TypeToken<List<ProfilePropertyWrapper>>(){}.getType();

    protected static final String CREATED_AT_MILLIS = "created_at_millis";
    protected static final String UPDATED_AT_MILLIS = "updated_at_millis";

    private transient Driver driver;
    private transient ClassLoader driverClassLoader;
    private transient String connectionUrl;
    private transient Properties connectionProperties;

    @ReadMeDescription("Should JDBC driver be downloaded")
    private boolean downloadDriver;
    @ReadMeDescription("Download URL to download driver from")
    private String downloadUrl;
    @ReadMeDescription("Database timeout in milliseconds")
    private long timeout;
    @ReadMeDescription("Extra JDBC connection arguments")
    private Map<String, String> args = new HashMap<>();

    protected abstract String getDriverClassName();

    protected abstract String createConnectionUrl();

    protected abstract void addConnectionProperties(Properties properties);

    protected abstract String millis(String column);

    protected abstract String textType();

    protected abstract String keyType();

    protected abstract String timestampType();

    protected abstract String upsert(String table, List<String> columns);

    protected boolean prepare() {
        return true;
    }

    protected void migrateTables(Connection connection) throws SQLException {}

    protected final Connection createConnection() throws SQLException {
        if (driver == null || connectionUrl == null)
            throw new SQLException("Driver is not loaded");
        var connection = driver.connect(connectionUrl, connectionProperties);
        if (connection == null)
            throw new SQLException("Driver does not accept URL " + connectionUrl);
        return connection;
    }

    @Override
    public boolean init() {
        if (!prepare())
            return false;
        connectionUrl = createConnectionUrl();
        connectionProperties = new Properties();
        addConnectionProperties(connectionProperties);
        if (args != null)
            connectionProperties.putAll(args);

        if (!downloadDriver(downloadDriver, downloadUrl))
            return false;
        var loaded = loadClass(getDriverClassName(), (loader, driverClass) -> {
            try {
                driver = (Driver) driverClass.getDeclaredConstructor().newInstance();
                driverClassLoader = loader;
                return null;
            } catch (Exception ex) {
                return ex;
            }
        });
        if (!loaded) {
            closeClassLoader();
            return false;
        }
        try (var ignored = createConnection()) {
            debug("Connected to %s", connectionUrl);
        } catch (Exception ex) {
            error("Failed to connect to the database!", ex);
            driver = null;
            closeClassLoader();
            return false;
        }
        initTimer();
        return true;
    }

    @Override
    public void clean() {
        destroyTimer();
        if (driver != null) {
            try {
                flushAll();
            } catch (Exception ex) {
                error("Failed to save queued data before closing!", ex);
            }
        }
        driver = null;
        connectionUrl = null;
        connectionProperties = null;
        closeClassLoader();
    }

    private void closeClassLoader() {
        if (driverClassLoader instanceof Closeable closeable) {
            try {
                closeable.close();
            } catch (Exception ex) {
                error("Failed to close driver class loader", ex);
            }
        }
        driverClassLoader = null;
    }

    @Override
    public boolean isRunning() {
        return driver != null && connectionUrl != null && getTimer() != null;
    }

    @Override
    public void createOnlineUuidCacheTable() throws Exception {
        try (var connection = createConnection(); var stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS " + ONLINE_UUID_CACHE_TABLE + " ("
                    + KEY_ORIGINAL_UUID + " " + keyType() + " NOT NULL PRIMARY KEY, "
                    + KEY_OVERWRITE_UUID + " " + keyType() + " NOT NULL, "
                    + KEY_PROPERTIES + " " + textType() + " NOT NULL, "
                    + CREATED_AT + " " + timestampType() + " DEFAULT CURRENT_TIMESTAMP, "
                    + UPDATED_AT + " " + timestampType() + " DEFAULT CURRENT_TIMESTAMP)");
        }
    }

    @Override
    public void createRandomizedPlayerDataTable() throws Exception {
        try (var connection = createConnection(); var stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS " + RANDOM_PLAYER_CACHE_TABLE + " ("
                    + KEY_ORIGINAL_UUID + " " + keyType() + " NOT NULL PRIMARY KEY, "
                    + KEY_OVERWRITE_UUID + " " + keyType() + " NULL, "
                    + KEY_USERNAME + " " + keyType() + " NULL, "
                    + KEY_PROPERTIES + " " + textType() + " NULL, "
                    + CREATED_AT + " " + timestampType() + " DEFAULT CURRENT_TIMESTAMP, "
                    + UPDATED_AT + " " + timestampType() + " DEFAULT CURRENT_TIMESTAMP)");
            migrateTables(connection);
        }
    }

    private String selectColumns() {
        return "*, " + millis(CREATED_AT) + " AS " + CREATED_AT_MILLIS + ", "
                + millis(UPDATED_AT) + " AS " + UPDATED_AT_MILLIS;
    }

    private static UUID toUniqueId(String value) {
        return Utils.isValidUuid(value) ? UUID.fromString(value) : null;
    }

    private static Timeable toTime(ResultSet resultSet) throws SQLException {
        return new Timeable(resultSet.getLong(CREATED_AT_MILLIS), resultSet.getLong(UPDATED_AT_MILLIS));
    }

    private static List<ProfilePropertyWrapper> toProperties(String json) {
        return json == null ? null : Utils.DEFAULT_GSON.fromJson(json, PROPERTIES_TYPE);
    }

    private static OnlinePlayerData toOnlinePlayerData(ResultSet resultSet) throws SQLException {
        return new OnlinePlayerData(
                toUniqueId(resultSet.getString(KEY_ORIGINAL_UUID)),
                toUniqueId(resultSet.getString(KEY_OVERWRITE_UUID)),
                toProperties(resultSet.getString(KEY_PROPERTIES)),
                toTime(resultSet)
        );
    }

    private static PlayerData toRandomPlayerData(ResultSet resultSet) throws SQLException {
        return new PlayerData(
                toUniqueId(resultSet.getString(KEY_ORIGINAL_UUID)),
                toUniqueId(resultSet.getString(KEY_OVERWRITE_UUID)),
                resultSet.getString(KEY_USERNAME),
                toProperties(resultSet.getString(KEY_PROPERTIES)),
                toTime(resultSet)
        );
    }

    private interface RowMapper<T> {
        T map(ResultSet resultSet) throws SQLException;
    }

    private <T> T selectOne(String table, UUID originalUniqueId, RowMapper<T> mapper) throws SQLException {
        var sql = "SELECT " + selectColumns() + " FROM " + table + " WHERE " + KEY_ORIGINAL_UUID + " = ? LIMIT 1";
        try (var connection = createConnection(); var prepare = connection.prepareStatement(sql)) {
            prepare.setString(1, originalUniqueId.toString());
            try (var resultSet = prepare.executeQuery()) {
                return resultSet.next() ? mapper.map(resultSet) : null;
            }
        }
    }

    private <T> List<T> selectAll(String table, RowMapper<T> mapper) throws SQLException {
        var list = new ArrayList<T>();
        var sql = "SELECT " + selectColumns() + " FROM " + table;
        try (var connection = createConnection();
             var prepare = connection.prepareStatement(sql);
             var resultSet = prepare.executeQuery()) {
            while (resultSet.next())
                list.add(mapper.map(resultSet));
        }
        return list;
    }

    private static boolean isOnlinePlayer(Queueable data) {
        return data instanceof OnlinePlayerData && !(data instanceof PlayerData);
    }

    private static boolean isRandomPlayer(Queueable data) {
        return data instanceof PlayerData;
    }

    @SuppressWarnings("unchecked")
    private <T extends OnlinePlayerData> T findQueued(UUID originalUniqueId, Function<Queueable, Boolean> filter) {
        T found = null;
        for (var data : getQueue())
            if (filter.apply(data) && ((OnlinePlayerData) data).getOriginalUniqueId().equals(originalUniqueId))
                found = (T) data;
        return found;
    }

    @SuppressWarnings("unchecked")
    private <T extends OnlinePlayerData> List<T> mergeQueued(List<T> saved, Function<Queueable, Boolean> filter) {
        var merged = new LinkedHashMap<UUID, T>();
        for (var data : saved)
            merged.put(data.getOriginalUniqueId(), data);
        for (var data : getQueue())
            if (filter.apply(data))
                merged.put(((OnlinePlayerData) data).getOriginalUniqueId(), (T) data);
        return new ArrayList<>(merged.values());
    }

    @Override
    public OnlinePlayerData getOnlinePlayerCache(UUID originalUniqueId) throws Exception {
        OnlinePlayerData queued = findQueued(originalUniqueId, SqlDriverImplementation::isOnlinePlayer);
        if (queued != null)
            return queued;
        return selectOne(ONLINE_UUID_CACHE_TABLE, originalUniqueId, SqlDriverImplementation::toOnlinePlayerData);
    }

    @Override
    public List<OnlinePlayerData> getOnlinePlayersCache() throws Exception {
        return mergeQueued(
                selectAll(ONLINE_UUID_CACHE_TABLE, SqlDriverImplementation::toOnlinePlayerData),
                SqlDriverImplementation::isOnlinePlayer
        );
    }

    @Override
    public PlayerData getRandomPlayerCache(UUID originalUniqueId) throws Exception {
        PlayerData queued = findQueued(originalUniqueId, SqlDriverImplementation::isRandomPlayer);
        if (queued != null)
            return queued;
        return selectOne(RANDOM_PLAYER_CACHE_TABLE, originalUniqueId, SqlDriverImplementation::toRandomPlayerData);
    }

    @Override
    public List<PlayerData> getRandomPlayersCache() throws Exception {
        return mergeQueued(
                selectAll(RANDOM_PLAYER_CACHE_TABLE, SqlDriverImplementation::toRandomPlayerData),
                SqlDriverImplementation::isRandomPlayer
        );
    }

    @Override
    public Connection onBatchStart() throws Exception {
        var connection = createConnection();
        connection.setAutoCommit(false);
        return connection;
    }

    @Override
    public void onBatchCommit(List<Queueable> batch, Connection connection) throws Exception {
        var onlineSql = upsert(ONLINE_UUID_CACHE_TABLE, List.of(KEY_ORIGINAL_UUID, KEY_OVERWRITE_UUID, KEY_PROPERTIES));
        var randomSql = upsert(RANDOM_PLAYER_CACHE_TABLE, List.of(KEY_ORIGINAL_UUID, KEY_OVERWRITE_UUID, KEY_USERNAME, KEY_PROPERTIES));
        try (var online = connection.prepareStatement(onlineSql);
             var random = connection.prepareStatement(randomSql)) {
            for (var data : batch) {
                if (data instanceof PlayerData player) {
                    random.setString(1, player.getOriginalUniqueId().toString());
                    random.setString(2, player.getUniqueId() == null ? null : player.getUniqueId().toString());
                    random.setString(3, player.getUsername());
                    random.setString(4, player.getProperties() == null ? null : Utils.DEFAULT_GSON.toJson(player.getProperties()));
                    random.addBatch();
                } else if (data instanceof OnlinePlayerData player) {
                    online.setString(1, player.getOriginalUniqueId().toString());
                    online.setString(2, player.getUniqueId().toString());
                    online.setString(3, Utils.DEFAULT_GSON.toJson(player.getProperties()));
                    online.addBatch();
                }
            }
            online.executeBatch();
            random.executeBatch();
            connection.commit();
        } catch (Exception ex) {
            try {
                connection.rollback();
            } catch (Exception ignore) {}
            try {
                connection.close();
            } catch (Exception ignore) {}
            getQueue().addAll(batch);
            throw ex;
        }
    }

    @Override
    public void onBatchEnd(Connection connection) throws Exception {
        if (connection != null && !connection.isClosed())
            connection.close();
    }

    protected static String placeholders(int count) {
        return String.join(", ", Collections.nCopies(count, "?"));
    }

    protected static String updateAssignments(List<String> columns, Function<String, String> newValue) {
        var builder = new StringBuilder();
        for (var column : columns) {
            if (column.equals(KEY_ORIGINAL_UUID))
                continue;
            builder.append(column).append(" = ").append(newValue.apply(column)).append(", ");
        }
        return builder.append(UPDATED_AT).append(" = CURRENT_TIMESTAMP").toString();
    }
}
