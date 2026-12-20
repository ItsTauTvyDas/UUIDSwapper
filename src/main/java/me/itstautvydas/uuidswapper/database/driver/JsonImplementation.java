package me.itstautvydas.uuidswapper.database.driver;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import me.itstautvydas.uuidswapper.Utils;
import me.itstautvydas.uuidswapper.annotation.RequiredProperty;
import me.itstautvydas.uuidswapper.data.OnlinePlayerData;
import me.itstautvydas.uuidswapper.data.PlayerData;
import me.itstautvydas.uuidswapper.data.ProfilePropertyWrapper;
import me.itstautvydas.uuidswapper.data.Timeable;
import me.itstautvydas.uuidswapper.database.DriverImplementation;
import me.itstautvydas.uuidswapper.multiplatform.MultiPlatform;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;
import me.itstautvydas.uuidswapper.processor.ReadMeMergeClass;
import me.itstautvydas.uuidswapper.processor.ReadMeTitle;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

@SuppressWarnings("unused")
@ReadMeTitle(value = "(Database Driver) JSON Implementation", order = -996)
@ReadMeDescription("""
        JSON file-based driver to use for caching player data. JSON example:
        ```json
        {
            "{file_time_based_uuid}": {
                "random": {
                    "username": "pFOdjSDK",
                    "unique-id": "{file_time_based_uuid2}",
                    "created-at": {file_time},
                    "updated-at": {file_time}
                },
                "online": {
                    "unique-id": "{file_time_based_uuid2}",
                    "properties": [
                        // Properties here
                    ],
                    "created-at": {file_time},
                    "updated-at": {file_time}
                }
            }
        }
        ```
        Sections `random` and `online` are dependant on randomizer/online authentication settings. To clear those sections up, execute the main command with `modify-data del-section all online` (or `random`).
        If JSON driver is set to split to separate files, then UUID won't be specified in the JSON itself but rather the file name.
        """)
@ReadMeCallSuperClass()
public class JsonImplementation extends DriverImplementation {
    private static final String UUID_PLACEHOLDER = "{uuid}";
    private static final String DEFAULT_SPLIT_DIRECTORY = "player-data";
    private static final String TEMP_FILE_SUFFIX = ".tmp";

    private static final String SECTION_ONLINE = "online";
    private static final String SECTION_RANDOM = "random";

    private static final String FIELD_USERNAME = "username";
    private static final String FIELD_UNIQUE_ID = "unique-id";
    private static final String FIELD_PROPERTIES = "properties";
    private static final String FIELD_CREATED_AT = "created-at";
    private static final String FIELD_UPDATED_AT = "updated-at";

    private static final Type PROPERTIES_TYPE = new TypeToken<List<ProfilePropertyWrapper>>(){}.getType();

    public record Split(
            @RequiredProperty
            @ReadMeDescription("Should player data be saved separately for each player")
            boolean enabled,
            @RequiredProperty
            @SerializedName("file")
            @ReadMeDescription("File with sub-folder to store separate player data (if no folder is specified, `player-data/` will be prefixed)")
            String fileName
    ) {}

    private transient Path dataFile;
    private transient Path splitDirectory;
    private transient String splitFilePrefix;
    private transient String splitFileSuffix;
    private transient JsonObject loaded;

    @RequiredProperty
    @ReadMeDescription("Should JSON be **always** loaded")
    private boolean keepLoaded;
    @RequiredProperty
    @ReadMeDescription("Should JSON be compacted or pretty")
    private boolean compact;
    @RequiredProperty
    @SerializedName("file")
    @ReadMeDescription("File to store JSON (directories supported)")
    private String fileName;
    @ReadMeMergeClass
    @RequiredProperty
    private Split split;

    private Gson gson() {
        if (compact)
            return Utils.DEFAULT_GSON;
        return Utils.DEFAULT_PRETTY_GSON;
    }

    @Override
    public synchronized boolean init() {
        var base = MultiPlatform.get().getDataDirectory();
        try {
            if (split.enabled()) {
                var path = base.resolve(split.fileName());
                var name = path.getFileName().toString();
                var index = name.indexOf(UUID_PLACEHOLDER);
                if (index == -1) {
                    error("split.file name must have %s placeholder!", null, UUID_PLACEHOLDER);
                    return false;
                }
                if (path.getParent().equals(base))
                    path = base.resolve(DEFAULT_SPLIT_DIRECTORY).resolve(name);
                splitDirectory = path.getParent();
                splitFilePrefix = name.substring(0, index);
                splitFileSuffix = name.substring(index + UUID_PLACEHOLDER.length());
                Files.createDirectories(splitDirectory);
            } else {
                dataFile = base.resolve(fileName);
                Files.createDirectories(dataFile.getParent());
            }
            loaded = null;
            if (keepLoaded)
                loaded = readAll();
        } catch (IOException | RuntimeException ex) {
            error("Failed to initialize JSON storage!", ex);
            clean();
            return false;
        }
        return true;
    }

    @Override
    public synchronized void clean() {
        dataFile = null;
        splitDirectory = null;
        splitFilePrefix = null;
        splitFileSuffix = null;
        loaded = null;
    }

    @Override
    public synchronized boolean isRunning() {
        return dataFile != null || splitDirectory != null;
    }

    @Override
    public synchronized void storeOnlinePlayerCache(OnlinePlayerData player) throws IOException {
        storeSection(player, SECTION_ONLINE);
    }

    @Override
    public synchronized OnlinePlayerData getOnlinePlayerCache(UUID uuid) throws IOException {
        return toOnlinePlayerData(uuid, getSection(readPlayer(uuid), SECTION_ONLINE));
    }

    @Override
    public synchronized List<OnlinePlayerData> getOnlinePlayersCache() throws IOException {
        return collectSection(SECTION_ONLINE, this::toOnlinePlayerData);
    }

    @Override
    public synchronized void storeRandomPlayerCache(PlayerData player) throws IOException {
        storeSection(player, SECTION_RANDOM);
    }

    @Override
    public synchronized PlayerData getRandomPlayerCache(UUID uuid) throws IOException {
        return toRandomPlayerData(uuid, getSection(readPlayer(uuid), SECTION_RANDOM));
    }

    @Override
    public synchronized List<PlayerData> getRandomPlayersCache() throws IOException {
        return collectSection(SECTION_RANDOM, this::toRandomPlayerData);
    }

    private Path splitFile(UUID originalUniqueId) {
        return splitDirectory.resolve(splitFilePrefix + originalUniqueId + splitFileSuffix);
    }

    private UUID uniqueIdFromSplitFile(Path file) {
        var name = file.getFileName().toString();
        if (name.length() < splitFilePrefix.length() + splitFileSuffix.length())
            return null;
        if (!name.startsWith(splitFilePrefix) || !name.endsWith(splitFileSuffix))
            return null;
        var id = name.substring(splitFilePrefix.length(), name.length() - splitFileSuffix.length());
        return Utils.isValidUuid(id) ? UUID.fromString(id) : null;
    }

    private JsonObject readFile(Path file) throws IOException {
        if (!Files.exists(file))
            return new JsonObject();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            var element = JsonParser.parseReader(reader);
            if (element.isJsonNull())
                return new JsonObject();
            if (!element.isJsonObject())
                throw new JsonParseException(file.getFileName() + " does not contain a JSON object");
            return element.getAsJsonObject();
        }
    }

    private void writeFile(Path file, JsonObject json) throws IOException {
        var temp = file.resolveSibling(file.getFileName() + TEMP_FILE_SUFFIX);
        try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            gson().toJson(json, writer);
        }
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private JsonObject readAll() throws IOException {
        if (loaded != null)
            return loaded;
        if (!split.enabled())
            return readFile(dataFile);
        var all = new JsonObject();
        try (var files = Files.list(splitDirectory)) {
            for (var file : (Iterable<Path>) files::iterator) {
                var id = uniqueIdFromSplitFile(file);
                if (id == null || !Files.isRegularFile(file))
                    continue;
                try {
                    all.add(id.toString(), readFile(file));
                } catch (JsonParseException ex) {
                    error("Skipping %s, invalid JSON", ex, file.getFileName());
                }
            }
        }
        return all;
    }

    private JsonObject readPlayer(UUID originalUniqueId) throws IOException {
        var key = originalUniqueId.toString();
        if (loaded != null)
            return asObject(loaded.get(key));
        if (split.enabled()) {
            var file = splitFile(originalUniqueId);
            return Files.exists(file) ? readFile(file) : null;
        }
        return asObject(readFile(dataFile).get(key));
    }

    private void storeSection(OnlinePlayerData player, String section) throws IOException {
        if (player == null)
            return;
        var originalUniqueId = player.getOriginalUniqueId();
        var key = originalUniqueId.toString();

        if (split.enabled()) {
            var playerJson = loaded != null ? asObject(loaded.get(key)) : null;
            if (playerJson == null)
                playerJson = readFile(splitFile(originalUniqueId));
            putSection(playerJson, section, player);
            writeFile(splitFile(originalUniqueId), playerJson);
            if (loaded != null)
                loaded.add(key, playerJson);
            return;
        }

        var root = loaded != null ? loaded : readFile(dataFile);
        var playerJson = asObject(root.get(key));
        if (playerJson == null) {
            playerJson = new JsonObject();
            root.add(key, playerJson);
        }
        putSection(playerJson, section, player);
        writeFile(dataFile, root);
    }

    private <T> List<T> collectSection(String section, BiFunction<UUID, JsonObject, T> converter) throws IOException {
        var list = new ArrayList<T>();
        for (Map.Entry<String, JsonElement> entry : readAll().entrySet()) {
            if (!Utils.isValidUuid(entry.getKey()))
                continue;
            var data = converter.apply(
                    UUID.fromString(entry.getKey()),
                    getSection(asObject(entry.getValue()), section)
            );
            if (data != null)
                list.add(data);
        }
        return list;
    }

    private void putSection(JsonObject playerJson, String section, OnlinePlayerData player) {
        var previous = asObject(playerJson.get(section));
        var now = System.currentTimeMillis();
        long createdAt;
        if (previous != null && previous.has(FIELD_CREATED_AT))
            createdAt = previous.get(FIELD_CREATED_AT).getAsLong();
        else if (player.getCreatedAt() > 0)
            createdAt = player.getCreatedAt();
        else
            createdAt = now;

        var json = new JsonObject();
        if (player instanceof PlayerData randomPlayer && randomPlayer.getUsername() != null)
            json.addProperty(FIELD_USERNAME, randomPlayer.getUsername());
        if (player.getUniqueId() != null)
            json.addProperty(FIELD_UNIQUE_ID, player.getUniqueId().toString());
        if (player.getProperties() != null)
            json.add(FIELD_PROPERTIES, Utils.DEFAULT_GSON.toJsonTree(player.getProperties(), PROPERTIES_TYPE));
        json.addProperty(FIELD_CREATED_AT, createdAt);
        json.addProperty(FIELD_UPDATED_AT, now);
        playerJson.add(section, json);
    }

    private OnlinePlayerData toOnlinePlayerData(UUID originalUniqueId, JsonObject section) {
        if (section == null)
            return null;
        return new OnlinePlayerData(
                originalUniqueId,
                getUniqueId(section),
                getProperties(section),
                getTime(section)
        );
    }

    private PlayerData toRandomPlayerData(UUID originalUniqueId, JsonObject section) {
        if (section == null)
            return null;
        return new PlayerData(
                originalUniqueId,
                getUniqueId(section),
                getString(section, FIELD_USERNAME),
                getProperties(section),
                getTime(section)
        );
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonObject getSection(JsonObject playerJson, String section) {
        return playerJson == null ? null : asObject(playerJson.get(section));
    }

    private static String getString(JsonObject json, String field) {
        var element = json.get(field);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static UUID getUniqueId(JsonObject json) {
        var value = getString(json, FIELD_UNIQUE_ID);
        return Utils.isValidUuid(value) ? UUID.fromString(value) : null;
    }

    private static List<ProfilePropertyWrapper> getProperties(JsonObject json) {
        var element = json.get(FIELD_PROPERTIES);
        if (element == null || !element.isJsonArray())
            return null;
        return Utils.DEFAULT_GSON.fromJson(element, PROPERTIES_TYPE);
    }

    private static Timeable getTime(JsonObject json) {
        return new Timeable(getLong(json, FIELD_CREATED_AT), getLong(json, FIELD_UPDATED_AT));
    }

    private static long getLong(JsonObject json, String field) {
        var element = json.get(field);
        return element == null || !element.isJsonPrimitive() ? 0 : element.getAsLong();
    }
}
