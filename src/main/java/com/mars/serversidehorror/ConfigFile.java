package com.mars.serversidehorror;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import static com.mars.serversidehorror.ConfigReader.JSON;

/** No in-place migration. A bad file must not silently turn on default world changes. */
final class ConfigFile {
    static final int MAX_BYTES = 4 * 1024 * 1024;
    private static String status = "defaults";
    static String status() { return status; }

    record LoadResult(String error, List<String> notes) {}

    record Parsed(Settings settings, JsonObject resolved, JsonObject schema, boolean legacy, List<String> notes) {
        String json() { return JSON.toJson(resolved) + "\n"; }
    }

    static Parsed parse(String text) {
        JsonObject input;
        try {
            input = object(text);
        } catch (IllegalArgumentException invalid) {
            // The pre-v2 Gson parser accepted comments and single quotes in flat configs.
            // Duplicate names, invalid data and all schema-versioned files remain strict.
            if (!(invalid.getCause() instanceof com.google.gson.stream.MalformedJsonException)) throw invalid;
            try { input = object(text, Strictness.LENIENT); }
            catch (RuntimeException malformed) { throw invalid; }
            if (input.isEmpty() || input.has("schemaVersion")) throw invalid;
        }
        boolean legacy = !input.has("schemaVersion") && !input.isEmpty();
        var notes = new ArrayList<String>();
        // Drop removed sections before strict validation. Never rewrite the original file.
        if (!legacy) {
            migratePacing(input);
            if (input.get("events") instanceof JsonObject events) {
                splitSteps(events);
                for (var key : List.of("trap", "world_traps", "sign", "head", "self_head", "random_head",
                        "old_villages", "structure_markers", "preview", "reconnect"))
                    events.remove(key);
            }
            if (input.get("families") instanceof JsonObject families) {
                families.remove("decor");
                families.remove("structures");
            }
            if (input.get("capabilities") instanceof JsonObject caps) caps.remove("structures");
        }
        var reader = new ConfigReader(legacy ? LegacyConfig.translate(input, notes) : input);
        var settings = new Settings(reader, legacy);
        var required = new JsonArray();
        required.add("schemaVersion");
        reader.schema.add("required", required);
        return new Parsed(settings, reader.resolved, reader.schema, legacy, List.copyOf(notes));
    }

    // Preserve personal breaks and explicit gaze vetoes, discarding obsolete pair settings.
    private static void migratePacing(JsonObject input) {
        var reader = new ConfigReader(input);
        var old = reader.group("escalation");
        var pacing = new JsonObject();
        boolean gaze = old.flag("enabled", true);
        if (input.remove("escalation") instanceof JsonObject previous) {
            for (var key : List.of("graceEnabled", "graceSeconds"))
                if (previous.has(key)) pacing.add(key, previous.get(key));
            for (var key : previous.keySet())
                old.require(key, List.of("enabled", "graceEnabled", "graceSeconds", "minDelayTicks",
                        "maxDelayTicks", "maxWaitTicks", "previewDelayTicks").contains(key), "unknown setting");
        }
        if (input.get("events") instanceof JsonObject events) {
            var watcher = reader.group("events").group("watcher");
            gaze &= watcher.flag("followUp", true) && watcher.integer("followUpWeight", 1, 0, 1_000_000) > 0;
            for (var entry : events.entrySet()) {
                if (!(entry.getValue() instanceof JsonObject rule)) continue;
                rule.remove("followUp");
                rule.remove("followUpWeight");
                rule.remove("startsEscalation");
            }
        }
        if (!gaze) pacing.addProperty("gazeWatcher", false);
        if (input.get("pacing") instanceof JsonObject current) {
            pacing.entrySet().forEach(e -> {
                if (!current.has(e.getKey())) current.add(e.getKey(), e.getValue());
            });
        } else if (!input.has("pacing") && !pacing.isEmpty()) input.add("pacing", pacing);
    }

    // Combined v2 files stored the sprint under steps. Copy its policy before applying the walk switch.
    private static void splitSteps(JsonObject events) {
        if (!(events.get("steps") instanceof JsonObject steps)
                || !(steps.get("tuning") instanceof JsonObject tuning)
                || !(tuning.has("walk") || tuning.has("sprint") || tuning.has("minPauseTicks")
                     || tuning.has("maxPauseTicks"))) return;
        var old = new ConfigReader(events).group("steps");
        boolean enabled = old.flag("enabled", true);
        var options = old.group("tuning");
        boolean walk = options.flag("walk", true);
        var sprint = options.group("sprint");
        boolean rush = sprint.flag("enabled", true);
        tuning.remove("walk");
        tuning.remove("minPauseTicks");
        tuning.remove("maxPauseTicks");
        var nested = tuning.remove("sprint");
        if (!events.has("sprint")) {
            var rule = steps.deepCopy();
            rule.addProperty("enabled", enabled && rush);
            rule.remove("tuning");
            if (nested != null) {
                nested.getAsJsonObject().remove("enabled");
                rule.add("tuning", nested);
            }
            events.add("sprint", rule);
        }
        if (!walk) steps.addProperty("enabled", false);
    }

    static Parsed read(Path file) throws IOException {
        if (Files.size(file) > MAX_BYTES) throw new IOException("config exceeds " + MAX_BYTES + " bytes");
        return parse(Files.readString(file));
    }

    static LoadResult load(Path file) {
        try {
            Parsed config;
            if (Files.notExists(file)) {
                config = parse("{}");
                Files.createDirectories(file.toAbsolutePath().getParent());
                Files.writeString(file, config.json(), StandardOpenOption.CREATE_NEW);
            } else config = read(file);
            Settings.install(config.settings());
            status = config.legacy() ? "legacy flat config (read only)" : "schema v" + Settings.VERSION;
            return new LoadResult(null, config.notes());
        } catch (IOException | RuntimeException failure) {
            var safe = new JsonObject();
            safe.addProperty("enabled", false);
            Settings.install(new Settings(new ConfigReader(safe)));
            status = "invalid config, events disabled. Check the server log and restart.";
            return new LoadResult(failure.getMessage() == null ? failure.toString() : failure.getMessage(), List.of());
        }
    }

    // JsonParser silently accepts duplicate names. Reject them, including in nested tunings.
    static JsonObject object(String text) { return object(text, Strictness.STRICT); }

    private static JsonObject object(String text, Strictness strictness) {
        try (var reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(strictness);
            var value = value(reader, 0);
            if (!value.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT)
                throw new IllegalArgumentException("expected a single JSON object");
            return value.getAsJsonObject();
        } catch (IOException | NumberFormatException bad) {
            throw new IllegalArgumentException("Invalid JSON. " + bad.getMessage(), bad);
        }
    }

    private static JsonElement value(JsonReader reader, int depth) throws IOException {
        if (depth > 16) throw new IllegalArgumentException("too many nested objects at " + reader.getPath());
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                var obj = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    var key = reader.nextName();
                    if (obj.has(key)) throw new IllegalArgumentException("duplicate key at " + reader.getPath());
                    obj.add(key, value(reader, depth + 1));
                }
                reader.endObject();
                yield obj;
            }
            case BEGIN_ARRAY -> {
                var array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) array.add(value(reader, depth + 1));
                reader.endArray();
                yield array;
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NUMBER -> {
                var number = new BigDecimal(reader.nextString());
                if (Math.abs((long)number.scale()) > 1024)
                    throw new IllegalArgumentException("number out of range at " + reader.getPath());
                yield new JsonPrimitive(number);
            }
            case NULL -> {
                reader.nextNull();
                yield JsonNull.INSTANCE;
            }
            default -> throw new IllegalArgumentException("missing value at " + reader.getPath());
        };
    }
}
