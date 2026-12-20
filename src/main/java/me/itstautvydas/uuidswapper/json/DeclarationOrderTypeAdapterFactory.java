package me.itstautvydas.uuidswapper.json;

import com.google.gson.*;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

public final class DeclarationOrderTypeAdapterFactory implements TypeAdapterFactory {
    private final boolean serializeNulls;

    public DeclarationOrderTypeAdapterFactory(boolean serializeNulls) {
        this.serializeNulls = serializeNulls;
    }

    public DeclarationOrderTypeAdapterFactory() {
        this(false);
    }

    @Override
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        Class<? super T> raw = type.getRawType();

        if (isBuiltinLike(raw)) {
            return null;
        }

        var delegate = gson.getDelegateAdapter(this, type);
        var elementAdapter = gson.getAdapter(JsonElement.class);

        return new TypeAdapter<>() {
            @Override
            public void write(JsonWriter out, T value) throws IOException {
                if (value == null) {
                    out.nullValue();
                    return;
                }

                var obj = new JsonObject();

                for (Field f : fieldsInDeclarationOrder(value.getClass())) {
                    if (shouldSkip(f)) continue;
                    if (hasExposeAnnotationAndSkip(f)) continue;

                    var jsonName = getJsonName(gson, f);
                    Object fieldVal;
                    try {
                        f.setAccessible(true);
                        fieldVal = f.get(value);
                    } catch (IllegalAccessException e) {
                        continue;
                    }

                    if (fieldVal == null && !serializeNulls)
                        continue;

                    if (fieldVal == null)
                        obj.add(jsonName, JsonNull.INSTANCE);
                    else if (f.getType() == Object.class)
                        obj.add(jsonName, gson.toJsonTree(fieldVal));
                    else
                        obj.add(jsonName, gson.toJsonTree(fieldVal, f.getGenericType()));
                }

                elementAdapter.write(out, obj);
            }

            @Override
            public T read(JsonReader in) throws IOException {
                return delegate.read(in);
            }
        };
    }

    /** Heuristics for what we consider "builtin-like" (let Gson handle these). */
    private static boolean isBuiltinLike(Class<?> raw) {
        if (raw.isPrimitive()) return true;
        if (Number.class.isAssignableFrom(raw)) return true;
        if (CharSequence.class.isAssignableFrom(raw)) return true; // String, StringBuilder, etc.
        if (Boolean.class == raw || Character.class == raw) return true;
        if (Enum.class.isAssignableFrom(raw)) return true;
        if (Collection.class.isAssignableFrom(raw)) return true;
        if (Map.class.isAssignableFrom(raw)) return true;
        if (raw.isArray()) return true;
        if (JsonElement.class.isAssignableFrom(raw)) return true;
        // Common JDK types you might want Gson to keep handling:
        String pn = raw.getPackage() != null ? raw.getPackage().getName() : "";
        if (pn.startsWith("java.time")) return true;
        return pn.startsWith("java.util") && !pn.equals("java.util.concurrent.atomic");
    }

    /** Walk the class hierarchy top -> down and collect instance fields in declaration order. */
    private static List<Field> fieldsInDeclarationOrder(Class<?> type) {
        Deque<Class<?>> chain = new ArrayDeque<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            chain.addFirst(c);
        }
        List<Field> out = new ArrayList<>();
        for (Class<?> c : chain) {
            // getDeclaredFields() is typically in declaration order on modern JVMs
            Field[] declared = c.getDeclaredFields();
            Collections.addAll(out, declared);
        }
        return out;
    }

    private static boolean shouldSkip(Field f) {
        int m = f.getModifiers();
        return Modifier.isStatic(m) || Modifier.isTransient(m);
    }

    private static boolean hasExposeAnnotationAndSkip(Field f) {
        Expose ex = f.getAnnotation(Expose.class);
        return ex != null && !ex.serialize();
    }

    /** Prefer @SerializedName if present; otherwise the name from Gson's field naming strategy. */
    private static String getJsonName(Gson gson, Field f) {
        SerializedName sn = f.getAnnotation(SerializedName.class);
        if (sn != null) return sn.value();
        return gson.fieldNamingStrategy().translateName(f);
    }
}
