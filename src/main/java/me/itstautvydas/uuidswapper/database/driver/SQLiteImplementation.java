package me.itstautvydas.uuidswapper.database.driver;

import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import lombok.Getter;
import me.itstautvydas.uuidswapper.Utils;
import me.itstautvydas.uuidswapper.data.OnlinePlayerData;
import me.itstautvydas.uuidswapper.data.PlayerData;
import me.itstautvydas.uuidswapper.data.ProfilePropertyWrapper;
import me.itstautvydas.uuidswapper.data.Timeable;
import me.itstautvydas.uuidswapper.database.Queueable;
import me.itstautvydas.uuidswapper.database.ScheduledSavingDriverImplementation;
import me.itstautvydas.uuidswapper.database.TableBasedDriver;
import me.itstautvydas.uuidswapper.multiplatform.MultiPlatform;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;
import me.itstautvydas.uuidswapper.processor.ReadMeTitle;

import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Collectors;

@SuppressWarnings({"SqlNoDataSourceInspection", "FieldMayBeFinal", "unused"})
@Getter
@ReadMeTitle(value = "(Database Driver) SQLite Implementation", order = -997)
@ReadMeDescription("SQLite (JDBC) file-based driver to use for caching player data. The driver is not bundled with the plugin but you have the ability to automatically download it and load it.")
@ReadMeCallSuperClass()
public class SQLiteImplementation extends ScheduledSavingDriverImplementation<Connection> implements TableBasedDriver {
    private static final Type PROPERTIES_TYPE = new TypeToken<List<ProfilePropertyWrapper>>(){}.getType();

    private static final String CREATED_AT_MILLIS = "created_at_millis";
    private static final String UPDATED_AT_MILLIS = "updated_at_millis";
    private static final String SELECT_COLUMNS = "*, "
            + "CAST(strftime('%s', " + CREATED_AT + ") AS INTEGER) * 1000 AS " + CREATED_AT_MILLIS + ", "
            + "CAST(strftime('%s', " + UPDATED_AT + ") AS INTEGER) * 1000 AS " + UPDATED_AT_MILLIS;

    private static final String UPSERT_ONLINE_PLAYER = "INSERT INTO " + ONLINE_UUID_CACHE_TABLE + " ("
            + KEY_ORIGINAL_UUID + ", " + KEY_OVERWRITE_UUID + ", " + KEY_PROPERTIES
            + ") VALUES (?, ?, ?) ON CONFLICT(" + KEY_ORIGINAL_UUID + ") DO UPDATE SET "
            + KEY_OVERWRITE_UUID + " = excluded." + KEY_OVERWRITE_UUID + ", "
            + KEY_PROPERTIES + " = excluded." + KEY_PROPERTIES + ", "
            + UPDATED_AT + " = CURRENT_TIMESTAMP";

    private static final String UPSERT_RANDOM_PLAYER = "INSERT INTO " + RANDOM_PLAYER_CACHE_TABLE + " ("
            + KEY_ORIGINAL_UUID + ", " + KEY_OVERWRITE_UUID + ", " + KEY_USERNAME + ", " + KEY_PROPERTIES
            + ") VALUES (?, ?, ?, ?) ON CONFLICT(" + KEY_ORIGINAL_UUID + ") DO UPDATE SET "
            + KEY_OVERWRITE_UUID + " = excluded." + KEY_OVERWRITE_UUID + ", "
            + KEY_USERNAME + " = excluded." + KEY_USERNAME + ", "
            + KEY_PROPERTIES + " = excluded." + KEY_PROPERTIES + ", "
            + UPDATED_AT + " = CURRENT_TIMESTAMP";

    private transient Path databaseFilePath;
    private transient String connectionUrl;
    private transient Driver registeredDriver;

    @ReadMeDescription("Should SQLite driver be downloaded")
    private boolean downloadDriver;
    @ReadMeDescription("Download URL to download driver from")
    private String downloadUrl;
    @SerializedName("file")
    @ReadMeDescription("File to store SQLite database")
    private String fileName;
    @ReadMeDescription("Database timeout in milliseconds")
    private long timeout;
    @ReadMeDescription("SQLite arguments")
    private Map<String, String> args = new HashMap<>();

    private Connection createConnection() throws SQLException {
        return DriverManager.getConnection(connectionUrl);
    }

    @Override
    public boolean init() {
        databaseFilePath = MultiPlatform.get()
                .getDataDirectory()
                .resolve(fileName)
                .toAbsolutePath();
        var url = new StringBuilder("jdbc:sqlite:")
                .append(databaseFilePath)
                .append("?busy_timeout=")
                .append(timeout);
        if (args != null && !args.isEmpty())
            url.append("&").append(args.entrySet()
                    .stream()
                    .map(entry -> entry.getKey() + "=" + entry.getValue())
                    .collect(Collectors.joining("&")));
        connectionUrl = url.toString();

        try {
            Files.createDirectories(databaseFilePath.getParent());
        } catch (Exception ex) {
            error("Failed to create directories for %s", ex, databaseFilePath);
            return false;
        }

        if (!downloadDriver(downloadDriver, downloadUrl))
            return false;
        var loaded = loadClass("org.sqlite.JDBC", (loader, driverClass) -> {
            try {
                deregisterDriver();
                var driver = (Driver) driverClass.getDeclaredConstructor().newInstance();
                registeredDriver = new Driver() {
                    @Override
                    public Connection connect(String url, Properties info) throws SQLException {
                        return driver.connect(url, info);
                    }

                    @Override
                    public boolean acceptsURL(String url) throws SQLException {
                        return driver.acceptsURL(url);
                    }

                    @Override
                    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) throws SQLException {
                        return driver.getPropertyInfo(url, info);
                    }

                    @Override
                    public int getMajorVersion() {
                        return driver.getMajorVersion();
                    }

                    @Override
                    public int getMinorVersion() {
                        return driver.getMinorVersion();
                    }

                    @Override
                    public boolean jdbcCompliant() {
                        return driver.jdbcCompliant();
                    }

                    @Override
                    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
                        return driver.getParentLogger();
                    }
                };
                DriverManager.registerDriver(registeredDriver);
                return null;
            } catch (Exception ex) {
                return ex;
            }
        });
        if (!loaded)
            return false;
        initTimer();
        return true;
    }

    @Override
    public void clean() {
        destroyTimer();
        if (connectionUrl != null) {
            try {
                flushAll();
            } catch (Exception ex) {
                error("Failed to save queued data before closing!", ex);
            }
        }
        deregisterDriver();
        databaseFilePath = null;
        connectionUrl = null;
    }

    private void deregisterDriver() {
        if (registeredDriver == null)
            return;
        try {
            DriverManager.deregisterDriver(registeredDriver);
        } catch (SQLException ex) {
            error("Failed to deregister SQLite driver", ex);
        }
        registeredDriver = null;
    }

    @Override
    public boolean isRunning() {
        return connectionUrl != null && registeredDriver != null && getTimer() != null;
    }

    @Override
    public void createOnlineUuidCacheTable() throws Exception {
        try (var connection = createConnection(); var stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS " + ONLINE_UUID_CACHE_TABLE + " ("
                    + KEY_ORIGINAL_UUID + " TEXT NOT NULL PRIMARY KEY, "
                    + KEY_OVERWRITE_UUID + " TEXT NOT NULL, "
                    + KEY_PROPERTIES + " TEXT NOT NULL, "
                    + CREATED_AT + " TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + UPDATED_AT + " TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        }
    }

    @Override
    public void createRandomizedPlayerDataTable() throws Exception {
        try (var connection = createConnection(); var stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS " + RANDOM_PLAYER_CACHE_TABLE + " ("
                    + KEY_ORIGINAL_UUID + " TEXT NOT NULL PRIMARY KEY, "
                    + KEY_OVERWRITE_UUID + " TEXT NULL, "
                    + KEY_USERNAME + " TEXT NULL, "
                    + KEY_PROPERTIES + " TEXT NULL, "
                    + CREATED_AT + " TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                    + UPDATED_AT + " TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            addColumnIfMissing(connection, RANDOM_PLAYER_CACHE_TABLE, KEY_PROPERTIES, "TEXT NULL");
        }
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
        var sql = "SELECT " + SELECT_COLUMNS + " FROM " + table + " WHERE " + KEY_ORIGINAL_UUID + " = ? LIMIT 1";
        try (var connection = createConnection(); var prepare = connection.prepareStatement(sql)) {
            prepare.setString(1, originalUniqueId.toString());
            try (var resultSet = prepare.executeQuery()) {
                return resultSet.next() ? mapper.map(resultSet) : null;
            }
        }
    }

    private <T> List<T> selectAll(String table, RowMapper<T> mapper) throws SQLException {
        var list = new ArrayList<T>();
        var sql = "SELECT " + SELECT_COLUMNS + " FROM " + table;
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
        OnlinePlayerData queued = findQueued(originalUniqueId, SQLiteImplementation::isOnlinePlayer);
        if (queued != null)
            return queued;
        return selectOne(ONLINE_UUID_CACHE_TABLE, originalUniqueId, SQLiteImplementation::toOnlinePlayerData);
    }

    @Override
    public List<OnlinePlayerData> getOnlinePlayersCache() throws Exception {
        return mergeQueued(
                selectAll(ONLINE_UUID_CACHE_TABLE, SQLiteImplementation::toOnlinePlayerData),
                SQLiteImplementation::isOnlinePlayer
        );
    }

    @Override
    public PlayerData getRandomPlayerCache(UUID originalUniqueId) throws Exception {
        PlayerData queued = findQueued(originalUniqueId, SQLiteImplementation::isRandomPlayer);
        if (queued != null)
            return queued;
        return selectOne(RANDOM_PLAYER_CACHE_TABLE, originalUniqueId, SQLiteImplementation::toRandomPlayerData);
    }

    @Override
    public List<PlayerData> getRandomPlayersCache() throws Exception {
        return mergeQueued(
                selectAll(RANDOM_PLAYER_CACHE_TABLE, SQLiteImplementation::toRandomPlayerData),
                SQLiteImplementation::isRandomPlayer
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
        try (var online = connection.prepareStatement(UPSERT_ONLINE_PLAYER);
             var random = connection.prepareStatement(UPSERT_RANDOM_PLAYER)) {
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
        if (connection != null)
            connection.close();
    }
}
