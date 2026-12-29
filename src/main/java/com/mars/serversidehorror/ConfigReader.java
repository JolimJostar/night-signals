package com.mars.serversidehorror;

import com.google.gson.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;

/**
 * Reads one strict section and records its resolved values and JSON Schema in the same pass.
 * Only used at startup, export and in tests. Nothing on a tick reads a JSON tree.
 */
final class ConfigReader {
    static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    static final String ID = "^[a-z0-9_.-]+:[a-z0-9_./-]+$";
    static final String SOUND = "^(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+$";
    static final String NAME = "^(?:[A-Za-z0-9_]{1,16}|[.][A-Za-z0-9_]{1,15})$";
    static final String VISITOR = "^(?:[A-Za-z0-9_]{1,16}|[.][A-Za-z0-9_]{1,15})(?:;[^;]*){0,64};?$";
    private final String path;
    private final JsonObject input;
    final JsonObject resolved = new JsonObject();
    final JsonObject schema = type("object");
    private final JsonObject properties = new JsonObject();
    private final List<ConfigReader> children = new ArrayList<>();

    ConfigReader(JsonObject input) {
        this("$", input);
        schema.addProperty("$schema", "https://json-schema.org/draft/2020-12/schema");
    }

    private ConfigReader(String path, JsonObject input) {
        this.path = path;
        this.input = input;
        schema.add("properties", properties);
        schema.addProperty("additionalProperties", false);
    }

    private static JsonObject type(String name) {
        JsonObject result = new JsonObject();
        result.addProperty("type", name);
        return result;
    }

    ConfigReader group(String name) {
        JsonElement value = input.get(name);
        require(name, value == null || value.isJsonObject(), "expected an object");
        var child = new ConfigReader(path + "." + name, value == null ? new JsonObject() : value.getAsJsonObject());
        children.add(child);
        define(name, child.resolved, child.schema);
        return child;
    }

    void checkKeys() {
        for (String name : input.keySet())
            require(name, properties.has(name), "unknown setting");
        for (var child : children) child.checkKeys();
    }

    void require(String name, boolean valid, String reason) {
        if (!valid) throw new IllegalArgumentException(path + "." + name + " — " + reason);
    }

    private void define(String name, JsonElement value, JsonObject spec) {
        if (properties.has(name)) throw new IllegalStateException("Duplicate declaration " + path + "." + name);
        properties.add(name, spec);
        resolved.add(name, value);
    }

    private JsonElement read(String name, Object fallback, JsonObject spec) {
        var defaultValue = JSON.toJsonTree(fallback);
        var value = input.has(name) ? input.get(name) : defaultValue;
        spec.add("default", defaultValue);
        define(name, value, spec);
        return value;
    }

    boolean flag(String name, boolean fallback) {
        var value = read(name, fallback, type("boolean"));
        require(name, value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean(), "expected true or false");
        return value.getAsBoolean();
    }

    private JsonElement number(String name, String type, Number fallback, Number min, Number max) {
        JsonObject spec = type(type);
        spec.addProperty("minimum", min);
        spec.addProperty("maximum", max);
        var value = read(name, fallback, spec);
        require(name, value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(), "expected " + type);
        double d = value.getAsDouble();
        require(name, Double.isFinite(d) && d >= min.doubleValue() && d <= max.doubleValue(),
                "expected " + min + " to " + max);
        return value;
    }

    int integer(String name, int fallback, int min, int max) {
        var value = number(name, "integer", fallback, min, max);
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException invalid) {
            throw new IllegalArgumentException(path + "." + name + " — expected a whole number");
        }
    }

    double decimal(String name, double fallback, double min, double max) {
        return number(name, "number", fallback, min, max).getAsDouble();
    }

    float volume(String name, double fallback) { return (float) decimal(name, fallback, 0, 4); }
    float pitch(String name, double fallback) { return (float) decimal(name, fallback, 0.5, 2); }
    int ticks(String name, int fallback) { return integer(name, fallback, 0, 72_000); }
    int odds(String name, int fallback) { return integer(name, fallback, 0, Integer.MAX_VALUE); }

    private JsonArray array(String name, Object fallback, JsonObject item, int limit) {
        var spec = type("array");
        spec.add("items", item);
        spec.addProperty("maxItems", limit);
        var value = read(name, fallback, spec);
        require(name, value.isJsonArray() && value.getAsJsonArray().size() <= limit,
                "expected an array of at most " + limit + " entries");
        return value.getAsJsonArray();
    }

    List<String> strings(String name, List<String> fallback, Predicate<String> valid, String expected) {
        var item = type("string");
        item.addProperty("maxLength", 4096);
        var values = array(name, fallback, item, 4096);
        var result = new ArrayList<String>();
        for (var value : values) {
            require(name + "[" + result.size() + "]", value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                    && value.getAsString().length() <= 4096 && valid.test(value.getAsString()), expected);
            result.add(value.getAsString());
        }
        return List.copyOf(result);
    }

    List<String> matching(String name, List<String> fallback, String expression, String expected) {
        var pattern = java.util.regex.Pattern.compile(expression);
        var entries = strings(name, fallback, value -> pattern.matcher(value).matches(), expected);
        properties.getAsJsonObject(name).getAsJsonObject("items").addProperty("pattern", expression);
        return entries;
    }

    List<Tuning.Guest> guests(String name, List<Tuning.Guest> fallback) {
        var item = type("object");
        var fields = new JsonObject();
        var user = type("string");
        user.addProperty("pattern", NAME);
        fields.add("name", user);
        var lines = type("array");
        var line = type("string");
        line.addProperty("minLength", 1);
        line.addProperty("maxLength", 4096);
        lines.add("items", line);
        lines.addProperty("maxItems", 64);
        fields.add("messages", lines);
        item.add("properties", fields);
        item.add("required", JSON.toJsonTree(List.of("name", "messages")));
        item.addProperty("additionalProperties", false);
        var result = new ArrayList<Tuning.Guest>();
        for (var entry : array(name, fallback, item, 4096)) {
            String key = name + "[" + result.size() + "]";
            require(key, entry.isJsonObject(), "expected a visitor with name and messages");
            var guest = entry.getAsJsonObject();
            var player = guest.get("name");
            require(key + ".name", string(player) && player.getAsString().matches(NAME), "expected a player name");
            var messages = guest.get("messages");
            require(key + ".messages", messages != null && messages.isJsonArray()
                    && messages.getAsJsonArray().size() <= 64, "expected up to 64 messages");
            require(key, guest.size() == 2, "only name and messages are supported");
            var text = new ArrayList<String>();
            for (var message : messages.getAsJsonArray()) {
                require(key + ".messages[" + text.size() + "]", string(message) && !message.getAsString().isEmpty()
                        && message.getAsString().length() <= 4096, "expected a message of 1 to 4096 characters");
                text.add(message.getAsString());
            }
            result.add(new Tuning.Guest(player.getAsString(), List.copyOf(text)));
        }
        return List.copyOf(result);
    }

    private static boolean string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    List<String> choices(String name, List<String> allowed) {
        var entries = strings(name, allowed, allowed::contains, "expected an entry from " + allowed);
        properties.getAsJsonObject(name).getAsJsonObject("items").add("enum", JSON.toJsonTree(allowed));
        return entries;
    }

    List<Integer> integers(String name, List<Integer> fallback, int min, int max, int limit) {
        var item = type("integer");
        item.addProperty("minimum", min);
        item.addProperty("maximum", max);
        var values = array(name, fallback, item, limit);
        var result = new ArrayList<Integer>();
        for (var v : values) {
            String key = name + "[" + result.size() + "]";
            require(key, v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber(), "expected integer");
            int n;
            try { n = v.getAsBigDecimal().intValueExact(); }
            catch (ArithmeticException | NumberFormatException bad) {
                throw new IllegalArgumentException(path + "." + key + " — expected a whole number");
            }
            require(key, n >= min && n <= max, "expected " + min + " to " + max);
            result.add(n);
        }
        return List.copyOf(result);
    }

    List<Integer> selection(String name, List<Integer> allowed) {
        return selection(name, allowed, allowed);
    }

    // Validate older lists intact, then drop retired choices even when supplied explicitly.
    List<Integer> selection(String name, List<Integer> allowed, List<Integer> active) {
        var values = integers(name, active, 0, Integer.MAX_VALUE, allowed.size());
        properties.getAsJsonObject(name).addProperty("uniqueItems", true);
        properties.getAsJsonObject(name).getAsJsonObject("items").add("enum", JSON.toJsonTree(allowed));
        require(name, allowed.containsAll(values) && values.size() == new HashSet<>(values).size(),
                "expected distinct IDs from " + allowed);
        if (active.containsAll(values)) return values;
        var retained = values.stream().filter(active::contains).toList();
        resolved.add(name, JSON.toJsonTree(retained));
        return retained;
    }

    List<Integer> weights(String name, Integer... fallback) {
        var values = integers(name, List.of(fallback), 0, 1_000_000, fallback.length);
        properties.getAsJsonObject(name).addProperty("minItems", fallback.length);
        require(name, values.size() == fallback.length, "expected exactly " + fallback.length + " weights");
        return values;
    }
}
