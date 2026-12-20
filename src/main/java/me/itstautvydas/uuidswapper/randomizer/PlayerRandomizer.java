package me.itstautvydas.uuidswapper.randomizer;

import lombok.RequiredArgsConstructor;
import me.itstautvydas.uuidswapper.config.Configuration;

import java.math.BigInteger;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RequiredArgsConstructor
public class PlayerRandomizer {
    private final Configuration.RandomizerConfiguration configuration;
    private final Map<UUID, UUID> generatedUniqueIds = new ConcurrentHashMap<>();
    private final Map<UUID, String> generatedUsernames = new ConcurrentHashMap<>();
    private final Set<String> reservedUsernames = ConcurrentHashMap.newKeySet();
    private final Random random = new Random();

    public void removeGeneratedPlayer(UUID originalUniqueId) {
        generatedUniqueIds.remove(originalUniqueId);
        generatedUsernames.remove(originalUniqueId);
    }

    public void removeGeneratedPlayer(String randomUsername, UUID randomUniqueId) {
        generatedUsernames.entrySet().removeIf(entry -> entry.getValue().equals(randomUsername));
        generatedUniqueIds.entrySet().removeIf(entry -> entry.getValue().equals(randomUniqueId));
    }

    public String getGeneratedUsername(UUID uniqueId) {
        return generatedUsernames.get(uniqueId);
    }

    public UUID getGeneratedUniqueId(UUID uniqueId) {
        return generatedUniqueIds.get(uniqueId);
    }

    public synchronized void setReservedUsernames(Collection<String> usernames) {
        reservedUsernames.clear();
        for (var username : usernames)
            reservedUsernames.add(normalize(username));
    }

    public synchronized void reserveUsername(String username, String previousUsername) {
        if (previousUsername != null && !previousUsername.equalsIgnoreCase(username))
            reservedUsernames.remove(normalize(previousUsername));
        if (username != null)
            reservedUsernames.add(normalize(username));
    }

    public synchronized boolean restoreUsername(UUID uniqueId, String username) {
        if (username == null || isUsernameOnline(username))
            return false;
        generatedUsernames.put(uniqueId, username);
        return true;
    }

    public synchronized boolean restoreUniqueId(UUID uniqueId, UUID randomUniqueId) {
        if (randomUniqueId == null || randomUniqueId.equals(uniqueId) || generatedUniqueIds.containsValue(randomUniqueId))
            return false;
        generatedUniqueIds.put(uniqueId, randomUniqueId);
        return true;
    }

    public synchronized UUID nextUniqueId(UUID uniqueId) {
        var id = UUID.randomUUID();
        generatedUniqueIds.put(uniqueId, id);
        return id;
    }

    public synchronized String nextUsername(UUID uniqueId) throws IllegalArgumentException, IllegalStateException {
        var from = configuration.getUsernameSettings().getFromLength();
        var to = configuration.getUsernameSettings().getToLength();
        if (from <= 0 || to <= 0)
            throw new IllegalArgumentException("Username length must be positive.");
        if (from > to) {
            var tmp = from;
            from = to;
            to = tmp;
        }
        if (isUsernameSpaceExhausted(from, to))
            throw new IllegalStateException("All unique usernames have been generated.");
        String username;
        do {
            int length = randomLength(from, to);
            username = randomUsername(length);
        } while (isUsernameTaken(username));
        generatedUsernames.put(uniqueId, username);
        return username;
    }

    private static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    private boolean isUsernameOnline(String username) {
        for (var generated : generatedUsernames.values())
            if (generated.equalsIgnoreCase(username))
                return true;
        return false;
    }

    private boolean isUsernameTaken(String username) {
        return reservedUsernames.contains(normalize(username)) || isUsernameOnline(username);
    }

    private int randomLength(int from, int to) {
        if (from == to) return from;
        return from + random.nextInt(to - from + 1);
    }

    private String randomUsername(int length) {
        var builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            int idx = random.nextInt(configuration.getUsernameSettings().getCharacters().length());
            builder.append(configuration.getUsernameSettings().getCharacters().charAt(idx));
        }
        return builder.toString();
    }

    private boolean isUsernameSpaceExhausted(int from, int to) {
        var base = BigInteger.valueOf(normalize(configuration.getUsernameSettings().getCharacters()).chars().distinct().count());
        var total = BigInteger.ZERO;
        for (int k = from; k <= to; k++)
            total = total.add(base.pow(k));
        long taken = reservedUsernames.size();
        for (var generated : generatedUsernames.values())
            if (!reservedUsernames.contains(normalize(generated)))
                taken++;
        return BigInteger.valueOf(taken).compareTo(total) >= 0;
    }
}
