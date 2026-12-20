package me.itstautvydas.uuidswapper.enums;

public enum ServiceStateEvent {
    SERVICE_START,
    PRE_REQUEST,
    POST_REQUEST,
    FETCHED_UUID,
    PRE_PROPERTIES_FETCH,
    FETCHED_PROPERTIES,
    PRE_FALLBACK_USE,
    PLAYER_DATA_FETCHED,
    DATABASE_FETCHED;

    public String getName() {
        var builder = new StringBuilder();
        for (var part : toString().toLowerCase().split("_")) {
            builder.append(Character.toUpperCase(part.charAt(0)))
                    .append(part.substring(1));
        }
        return builder.toString();
    }
}
