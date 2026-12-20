package me.itstautvydas.uuidswapper.database.driver;

import me.itstautvydas.uuidswapper.data.OnlinePlayerData;
import me.itstautvydas.uuidswapper.data.PlayerData;
import me.itstautvydas.uuidswapper.database.DriverImplementation;
import me.itstautvydas.uuidswapper.processor.ReadMeCallSuperClass;
import me.itstautvydas.uuidswapper.processor.ReadMeDescription;
import me.itstautvydas.uuidswapper.processor.ReadMeTitle;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@ReadMeTitle(value = "(Database Driver) Memory Cache Implementation", order = -996)
@ReadMeDescription("Memory-based driver to use for caching player data, **be aware that data does not persist between restarts!**")
@ReadMeCallSuperClass()
public class MemoryCacheImplementation extends DriverImplementation {
    private final Map<UUID, OnlinePlayerData> onlinePlayerCache = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerData> randomPlayerCache = new ConcurrentHashMap<>();

    @Override
    public boolean init() {
        return true;
    }

    @Override
    public void clean() {
        onlinePlayerCache.clear();
        randomPlayerCache.clear();
    }

    @Override
    public boolean isRunning() {
        return true;
    }

    @Override
    public void storeOnlinePlayerCache(OnlinePlayerData player) {
        onlinePlayerCache.put(player.getOriginalUniqueId(), player);
    }

    @Override
    public OnlinePlayerData getOnlinePlayerCache(UUID uuid) {
        return onlinePlayerCache.get(uuid);
    }

    @Override
    public List<OnlinePlayerData> getOnlinePlayersCache() {
        return List.copyOf(onlinePlayerCache.values());
    }

    @Override
    public List<PlayerData> getRandomPlayersCache() {
        return List.copyOf(randomPlayerCache.values());
    }

    @Override
    public void storeRandomPlayerCache(PlayerData player) {
        randomPlayerCache.put(player.getOriginalUniqueId(), player);
    }

    @Override
    public PlayerData getRandomPlayerCache(UUID uuid) {
        return randomPlayerCache.get(uuid);
    }
}
