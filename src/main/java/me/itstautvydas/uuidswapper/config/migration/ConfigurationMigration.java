package me.itstautvydas.uuidswapper.config.migration;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public abstract class ConfigurationMigration {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private JsonObject root;

    public abstract String getDescription();

    protected abstract void migrate();

    final void apply(JsonObject root) {
        this.root = root;
        try {
            migrate();
        } finally {
            this.root = null;
        }
    }

    protected final JsonObject root() {
        return root;
    }

    protected final List<JsonElement> get(String path) {
        var values = new ArrayList<JsonElement>();
        for (var slot : resolve(path, false))
            if (slot.exists())
                values.add(slot.get());
        return values;
    }

    protected final boolean exists(String path) {
        return !get(path).isEmpty();
    }

    protected final void set(String path, Object value) {
        for (var slot : resolve(path, true))
            slot.set(toJson(value));
    }

    protected final void setIfMissing(String path, Object value) {
        for (var slot : resolve(path, true))
            if (!slot.exists())
                slot.set(toJson(value));
    }

    protected final void setIfEquals(String path, Object expected, Object value) {
        var expectedJson = toJson(expected);
        for (var slot : resolve(path, false))
            if (slot.exists() && expectedJson.equals(slot.get()))
                slot.set(toJson(value));
    }

    protected final void remove(String path) {
        var slots = resolve(path, false);
        for (var i = slots.size() - 1; i >= 0; i--)
            if (slots.get(i).exists())
                slots.get(i).remove();
    }

    protected final void rename(String path, String newKey) {
        for (var slot : resolve(path, false)) {
            if (!slot.exists() || slot.object == null)
                continue;
            var value = slot.object.remove(slot.key);
            slot.object.add(newKey, value);
        }
    }

    protected final void move(String from, String to) {
        var source = resolve(from, false);
        if (source.size() != 1 || !source.get(0).exists())
            return;
        var targets = resolve(to, true);
        if (targets.size() != 1)
            throw new IllegalArgumentException("Move target must point to one value: " + to);
        var value = source.get(0).get();
        source.get(0).remove();
        targets.get(0).set(value);
    }

    protected final void transform(String path, UnaryOperator<JsonElement> transformer) {
        for (var slot : resolve(path, false))
            if (slot.exists())
                slot.set(transformer.apply(slot.get()));
    }

    protected final void replaceValue(String path, Object oldValue, Object newValue) {
        var oldJson = toJson(oldValue);
        var newJson = toJson(newValue);
        for (var slot : resolve(path, false)) {
            if (!slot.exists())
                continue;
            var current = slot.get();
            if (current.isJsonArray()) {
                var array = current.getAsJsonArray();
                for (var i = 0; i < array.size(); i++)
                    if (oldJson.equals(array.get(i)))
                        array.set(i, newJson.deepCopy());
            } else if (oldJson.equals(current)) {
                slot.set(newJson.deepCopy());
            }
        }
    }

    protected final void addToArray(String path, Object value) {
        var json = toJson(value);
        for (var array : arrays(path))
            if (!array.contains(json))
                array.add(json.deepCopy());
    }

    protected final void addToArrayIfMissing(String path, JsonObject value, String identifierKey) {
        var identifier = value.get(identifierKey);
        for (var array : arrays(path)) {
            var found = false;
            for (var element : array)
                if (element.isJsonObject() && Objects.equals(identifier, element.getAsJsonObject().get(identifierKey)))
                    found = true;
            if (!found)
                array.add(value.deepCopy());
        }
    }

    protected final void removeFromArray(String path, Object value) {
        var json = toJson(value);
        removeFromArrayIf(path, json::equals);
    }

    protected final void removeFromArrayIf(String path, Predicate<JsonElement> predicate) {
        for (var array : arrays(path))
            for (var i = array.size() - 1; i >= 0; i--)
                if (predicate.test(array.get(i)))
                    array.remove(i);
    }

    protected final void updateArrayItems(String path, Predicate<JsonObject> condition, Consumer<JsonObject> updater) {
        for (var array : arrays(path))
            for (var element : array)
                if (element.isJsonObject() && condition.test(element.getAsJsonObject()))
                    updater.accept(element.getAsJsonObject());
    }

    private List<JsonArray> arrays(String path) {
        var arrays = new ArrayList<JsonArray>();
        for (var value : get(path))
            if (value.isJsonArray())
                arrays.add(value.getAsJsonArray());
        return arrays;
    }

    private static JsonElement toJson(Object value) {
        if (value == null)
            return JsonNull.INSTANCE;
        if (value instanceof JsonElement element)
            return element.deepCopy();
        return GSON.toJsonTree(value);
    }

    private static final class Slot {
        final JsonObject object;
        final String key;
        final JsonArray array;
        final int index;

        Slot(JsonObject object, String key) {
            this.object = object;
            this.key = key;
            this.array = null;
            this.index = -1;
        }

        Slot(JsonArray array, int index) {
            this.object = null;
            this.key = null;
            this.array = array;
            this.index = index;
        }

        boolean exists() {
            return object != null ? object.has(key) : index < array.size();
        }

        JsonElement get() {
            return object != null ? object.get(key) : array.get(index);
        }

        void set(JsonElement value) {
            if (object != null)
                object.add(key, value);
            else
                array.set(index, value);
        }

        void remove() {
            if (object != null)
                object.remove(key);
            else
                array.remove(index);
        }
    }

    private record Segment(String key, boolean wildcard, int index, String filterKey, String filterValue) {
        boolean selectsArray() {
            return wildcard || index >= 0 || filterKey != null;
        }

        boolean matches(JsonElement element) {
            if (filterKey == null)
                return true;
            if (!element.isJsonObject())
                return false;
            var value = element.getAsJsonObject().get(filterKey);
            return value != null && value.isJsonPrimitive() && value.getAsString().equals(filterValue);
        }
    }

    private List<Slot> resolve(String path, boolean create) {
        var segments = parse(path);
        var containers = new ArrayList<JsonElement>();
        containers.add(root);
        for (var s = 0; s < segments.size(); s++) {
            var segment = segments.get(s);
            var last = s == segments.size() - 1;
            var slots = new ArrayList<Slot>();
            for (var container : containers) {
                if (segment.key() != null) {
                    if (!container.isJsonObject())
                        continue;
                    var object = container.getAsJsonObject();
                    if (!segment.selectsArray()) {
                        if (!last && create && !object.has(segment.key()))
                            object.add(segment.key(), new JsonObject());
                        slots.add(new Slot(object, segment.key()));
                        continue;
                    }
                    var value = object.get(segment.key());
                    if (value == null || !value.isJsonArray())
                        continue;
                    container = value;
                }
                if (!container.isJsonArray())
                    continue;
                var array = container.getAsJsonArray();
                if (segment.wildcard() || segment.filterKey() != null) {
                    for (var i = 0; i < array.size(); i++)
                        if (segment.matches(array.get(i)))
                            slots.add(new Slot(array, i));
                } else if (segment.index() >= 0 && segment.index() < array.size()) {
                    slots.add(new Slot(array, segment.index()));
                }
            }
            if (last)
                return slots;
            containers = new ArrayList<>();
            for (var slot : slots)
                if (slot.exists())
                    containers.add(slot.get());
        }
        return List.of();
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\""))
            return value.substring(1, value.length() - 1);
        return value;
    }

    private static List<Segment> parse(String path) {
        var segments = new ArrayList<Segment>();
        var position = 0;
        while (position < path.length()) {
            String key = null;
            if (path.charAt(position) == '"') {
                var end = path.indexOf('"', position + 1);
                if (end == -1)
                    throw new IllegalArgumentException("Unterminated quote in path: " + path);
                key = path.substring(position + 1, end);
                position = end + 1;
            } else if (path.charAt(position) != '[') {
                var end = position;
                while (end < path.length() && path.charAt(end) != '.' && path.charAt(end) != '[')
                    end++;
                key = path.substring(position, end);
                position = end;
            }
            var added = false;
            while (position < path.length() && path.charAt(position) == '[') {
                var end = path.indexOf(']', position);
                if (end == -1)
                    throw new IllegalArgumentException("Unterminated bracket in path: " + path);
                var inside = path.substring(position + 1, end).trim();
                var segmentKey = added ? null : key;
                var equals = inside.indexOf('=');
                Segment segment;
                if (inside.isEmpty())
                    segment = new Segment(segmentKey, true, -1, null, null);
                else if (equals != -1)
                    segment = new Segment(segmentKey, false, -1, inside.substring(0, equals).trim(), unquote(inside.substring(equals + 1).trim()));
                else
                    segment = new Segment(segmentKey, false, Integer.parseInt(inside), null, null);
                segments.add(segment);
                added = true;
                position = end + 1;
            }
            if (!added)
                segments.add(new Segment(key, false, -1, null, null));
            if (position < path.length()) {
                if (path.charAt(position) != '.')
                    throw new IllegalArgumentException("Expected '.' in path: " + path);
                position++;
            }
        }
        return segments;
    }
}
