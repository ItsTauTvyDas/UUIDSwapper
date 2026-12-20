package me.itstautvydas.uuidswapper.json;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import me.itstautvydas.uuidswapper.config.ConfigurationErrorCollector;
import me.itstautvydas.uuidswapper.database.DriverImplementation;

import java.io.IOException;

public class DriverPolymorphicAdapterFactory implements TypeAdapterFactory {
    public static final String CLASS_INDICATOR_FIELD_NAME = "class";
    private static final String DEFAULT_PACKAGE = "me.itstautvydas.uuidswapper.database.driver";

    public static String resolveClassName(String name) {
        var trimmed = name.trim();
        return trimmed.contains(".") ? trimmed : DEFAULT_PACKAGE + "." + trimmed;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        if (type.getRawType() != DriverImplementation.class)
            return null;

        TypeAdapter<JsonElement> elementAdapter = gson.getAdapter(JsonElement.class);

        return (TypeAdapter<T>) new TypeAdapter<DriverImplementation>() {
            @Override
            public void write(JsonWriter out, DriverImplementation value) throws IOException {
                if (value == null) {
                    out.nullValue();
                    return;
                }

                var delegate = gson.getDelegateAdapter(
                        DriverPolymorphicAdapterFactory.this,
                        (TypeToken<DriverImplementation>) TypeToken.get(value.getClass())
                );

                var original = delegate.toJsonTree(value).getAsJsonObject();
                var json = new JsonObject();

                var classObject = value.getClass();
                var className = classObject.getName();
                var discriminator = className.startsWith(DEFAULT_PACKAGE + ".")
                        ? classObject.getSimpleName()
                        : className;
                json.addProperty(CLASS_INDICATOR_FIELD_NAME, discriminator);

                for (var entry : original.entrySet())
                    json.add(entry.getKey(), entry.getValue());

                elementAdapter.write(out, json);
            }

            @Override
            public DriverImplementation read(JsonReader in) throws IOException {
                var obj = elementAdapter.read(in).getAsJsonObject();

                var element = obj.get(CLASS_INDICATOR_FIELD_NAME);
                if (element == null || element.isJsonNull()) {
                    ConfigurationErrorCollector.collect(gson, ConfigurationErrorCollector.DRIVER_MISSING_CLASS, in, false);
                    return null;
                }
                var raw = element.getAsString().trim();
                var resolved = resolveClassName(raw);

                Class<?> clazz;
                try {
                    clazz = Class.forName(resolved);
                } catch (ClassNotFoundException e) {
                    ConfigurationErrorCollector.collect(gson, ConfigurationErrorCollector.UNKNOWN_DRIVER.formatted(raw), resolved, in, false);
                    return null;
                }

                if (!DriverImplementation.class.isAssignableFrom(clazz)) {
                    ConfigurationErrorCollector.collect(gson, ConfigurationErrorCollector.IMPLEMENTATION_ERROR, resolved, in, false);
                    return null;
                }

                var delegate = gson.getDelegateAdapter(
                        DriverPolymorphicAdapterFactory.this,
                        TypeToken.get((Class<?>) clazz)
                );
                return (DriverImplementation) delegate.fromJsonTree(obj);
            }
        };
    }
}
