package me.itstautvydas.uuidswapper.json;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.SerializedName;

import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

public final class JsoncConfiguration {
    private static final String INDENT = "  ";
    private static final Gson PRINTER = new GsonBuilder()
            .disableHtmlEscaping()
            .serializeNulls()
            .create();

    private final Gson gson;

    public JsoncConfiguration(Gson gson) {
        this.gson = gson;
    }

    public JsonObject merge(JsonObject defaults, JsonObject user, Class<?> type, Set<String> ignoredRootKeys) {
        return mergeObject(defaults, user, type, ignoredRootKeys);
    }

    private JsonObject mergeObject(JsonObject defaults, JsonObject user, Class<?> type, Set<String> ignoredKeys) {
        var result = new JsonObject();
        for (var entry : defaults.entrySet()) {
            var key = entry.getKey();
            if (ignoredKeys.contains(key))
                continue;
            var userValue = user.get(key);
            if (userValue == null) {
                result.add(key, entry.getValue().deepCopy());
                continue;
            }
            var field = findField(type, key);
            var nestedType = field == null ? null : configurationClass(field.getType());
            if (nestedType != null && entry.getValue().isJsonObject() && userValue.isJsonObject())
                result.add(key, mergeObject(entry.getValue().getAsJsonObject(), userValue.getAsJsonObject(), nestedType, Set.of()));
            else
                result.add(key, userValue.deepCopy());
        }
        for (var entry : user.entrySet()) {
            var key = entry.getKey();
            if (result.has(key) || ignoredKeys.contains(key))
                continue;
            if (findField(type, key) != null)
                result.add(key, entry.getValue().deepCopy());
        }
        return result;
    }

    public String write(JsonObject root, Class<?> type) {
        var builder = new StringBuilder();
        var header = type.getAnnotation(JsonComments.class);
        if (header != null) {
            appendComments(builder, header, "");
            builder.append('\n');
        }
        writeObject(builder, root, type, "");
        builder.append('\n');
        return builder.toString();
    }

    private void writeValue(StringBuilder builder, JsonElement value, Type type, String indent) {
        if (value.isJsonObject())
            writeObject(builder, value.getAsJsonObject(), type, indent);
        else if (value.isJsonArray())
            writeArray(builder, value.getAsJsonArray(), type, indent);
        else
            builder.append(PRINTER.toJson(value));
    }

    private void writeObject(StringBuilder builder, JsonObject object, Type type, String indent) {
        if (object.isEmpty()) {
            builder.append("{}");
            return;
        }
        var raw = rawClass(type);
        var map = raw != null && Map.class.isAssignableFrom(raw);
        var objectType = map ? null : objectClass(raw, object);
        var valueType = map ? typeArgument(type, 1) : null;
        var inner = indent + INDENT;
        builder.append("{\n");
        var iterator = object.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var field = map ? null : findField(objectType, entry.getKey());
            if (field != null)
                appendComments(builder, commentsOf(field), inner);
            builder.append(inner).append(PRINTER.toJson(new JsonPrimitive(entry.getKey()))).append(": ");
            writeValue(builder, entry.getValue(), map ? valueType : field == null ? null : field.getGenericType(), inner);
            if (iterator.hasNext())
                builder.append(',');
            builder.append('\n');
        }
        builder.append(indent).append('}');
    }

    private void writeArray(StringBuilder builder, JsonArray array, Type type, String indent) {
        if (array.isEmpty()) {
            builder.append("[]");
            return;
        }
        var elementType = elementType(type);
        var inner = indent + INDENT;
        builder.append("[\n");
        for (var i = 0; i < array.size(); i++) {
            builder.append(inner);
            writeValue(builder, array.get(i), elementType, inner);
            if (i < array.size() - 1)
                builder.append(',');
            builder.append('\n');
        }
        builder.append(indent).append(']');
    }

    private static JsonComments commentsOf(Field field) {
        var comments = field.getAnnotation(JsonComments.class);
        if (comments != null)
            return comments;
        var type = configurationClass(field.getType());
        return type == null ? null : type.getAnnotation(JsonComments.class);
    }

    private static void appendComments(StringBuilder builder, JsonComments comments, String indent) {
        if (comments == null)
            return;
        for (var line : comments.value().split("\n", -1)) {
            var text = line.stripTrailing();
            builder.append(indent).append(text.isEmpty() ? "//" : "// " + text).append('\n');
        }
    }

    private static Class<?> objectClass(Class<?> raw, JsonObject object) {
        if (raw == null)
            return null;
        if (!Modifier.isAbstract(raw.getModifiers()) && !raw.isInterface())
            return raw;
        var name = object.get(DriverPolymorphicAdapterFactory.CLASS_INDICATOR_FIELD_NAME);
        if (name == null || !name.isJsonPrimitive())
            return raw;
        try {
            var resolved = Class.forName(DriverPolymorphicAdapterFactory.resolveClassName(name.getAsString()));
            return raw.isAssignableFrom(resolved) ? resolved : raw;
        } catch (ClassNotFoundException ex) {
            return raw;
        }
    }

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> clazz)
            return clazz;
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> clazz)
            return clazz;
        if (type instanceof GenericArrayType)
            return Object[].class;
        return null;
    }

    private static Type typeArgument(Type type, int index) {
        if (type instanceof ParameterizedType parameterized && parameterized.getActualTypeArguments().length > index)
            return parameterized.getActualTypeArguments()[index];
        return null;
    }

    private static Type elementType(Type type) {
        if (type instanceof GenericArrayType array)
            return array.getGenericComponentType();
        if (type instanceof Class<?> clazz && clazz.isArray())
            return clazz.getComponentType();
        var raw = rawClass(type);
        if (raw != null && Collection.class.isAssignableFrom(raw))
            return typeArgument(type, 0);
        return null;
    }

    private static Class<?> configurationClass(Class<?> type) {
        if (type.isPrimitive() || type.isArray() || type.isEnum() || type.isInterface())
            return null;
        if (Collection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type))
            return null;
        if (JsonElement.class.isAssignableFrom(type) || Number.class.isAssignableFrom(type))
            return null;
        if (type == String.class || type == Boolean.class || type == Character.class || type == Object.class)
            return null;
        if (Modifier.isAbstract(type.getModifiers()))
            return null;
        return type;
    }

    private Field findField(Class<?> type, String key) {
        if (type == null)
            return null;
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (var field : current.getDeclaredFields()) {
                var modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers))
                    continue;
                var serializedName = field.getAnnotation(SerializedName.class);
                if (serializedName != null) {
                    if (serializedName.value().equals(key))
                        return field;
                    for (var alternate : serializedName.alternate())
                        if (alternate.equals(key))
                            return field;
                } else if (gson.fieldNamingStrategy().translateName(field).equals(key)) {
                    return field;
                }
            }
        }
        return null;
    }
}
