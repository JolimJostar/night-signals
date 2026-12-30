package com.mars.serversidehorror;

import com.google.gson.*;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.mars.serversidehorror.EventId.*;

/** Compatibility ends here. Event code never consults siblings or a legacy flag. */
final class LegacyConfig {
    private final JsonObject flat;
    private final Set<String> consumed = new HashSet<>();

    private final List<String> notes;

    private LegacyConfig(JsonObject flat, List<String> notes) {
        this.flat = flat;
        this.notes = notes;
    }

    static JsonObject translate(JsonObject flat, List<String> notes) { return new LegacyConfig(flat, notes).convert(); }

    private JsonObject convert() {
        var output = new JsonObject();
        output.addProperty("schemaVersion", Settings.VERSION);
        if (flat.has("eventWhitelist")) {
            consumed.add("eventWhitelist");
            output.add("eventWhitelist", flat.get("eventWhitelist"));
        }
        output.addProperty("graceDays", Math.max(-1, integer("grace_period", 3)));
        var pacing = new JsonObject();
        output.add("pacing", pacing);
        boolean oldSwitch = flag("escalation_enable", true);
        pacing.addProperty("gazeWatcher", oldSwitch);
        pacing.addProperty("graceEnabled", oldSwitch);
        pacing.addProperty("graceSeconds", seconds("escalation_grace_seconds", 300));

        var events = new JsonObject();
        output.add("events", events);
        boolean anyAutomatic = false;
        for (var id : ALL) {
            var rule = new JsonObject();
            events.add(id.key, rule);
            // Wake fires historically ignored world age, including grace_period.
            if (id == FIRE) rule.addProperty("worldGrace", false);
            if (id == STUCK_DOOR) rule.addProperty("cooldownSeconds", seconds("stuck_door_cooldown_seconds", 1800));
            if (id.legacy != null) {
                boolean fallback = switch (id) {
                    case MIMIC, STUCK_DOOR, DOOR_REOPEN, DOOR_UNLOAD, CHEST -> flag("fake_steps_enable", true);
                    default -> id.defaultNatural();
                };
                boolean natural = flag(enableKey(id), fallback);
                anyAutomatic |= natural && !id.retired();
                rule.addProperty("natural", natural);
                if (id == WATCHER && !natural) pacing.addProperty("gazeWatcher", false);
                if (id.oneIn > 0) {
                    rule.addProperty("oneIn", Math.max(0, integer(chanceKey(id), id.oneIn)));
                }
            }
            switch (id) {
                case VISITOR -> list(rule, "entries", "random_fake_joiner_list");
                case TAB_JOIN -> {
                    // The old name fallback came from the configured visitor list. Copy the names once.
                    var entries = flat.get("random_fake_joiner_list");
                    if (entries != null && entries.isJsonArray()) {
                        var names = new JsonArray();
                        for (var entry : entries.getAsJsonArray())
                            if (entry.isJsonPrimitive()) {
                                String name = entry.getAsString().split(";", 2)[0];
                                if (name.matches(ConfigReader.NAME)) names.add(name);
                            }
                        var options = new JsonObject();
                        options.add("fallbackNames", names);
                        rule.add("tuning", options);
                    }
                }
                case LEGACY_SOUND -> list(rule, "sounds", "scary_sound_list");
                default -> {}
            }
        }

        events.add(SPRINT.key, events.getAsJsonObject(STEPS.key).deepCopy());

        // Keep old all-off presets quiet even as new automatic modules are added.
        if (!anyAutomatic) {
            output.addProperty("natural", false);
            for (var id : ALL) if (id.automatic() && id.legacy == null)
                events.getAsJsonObject(id.key).addProperty("natural", false);
        }
        // These keys were already inert in 0.4.53. Never activate retired content.
        if (flat.has("starer_list")) notes.add("Legacy starer_list is retired and remains ignored.");
        if (flat.has("backrooms_extra_layouts")) notes.add("Legacy backrooms_extra_layouts is retired and remains ignored.");
        consumed.addAll(List.of("grace_period_applies_to_traps", "setting_up_new_traps_enable",
                "setting_up_new_traps_chance", "traps_enable"));
        consumed.addAll(List.of("random_signs_enable", "random_signs_chance", "random_signs_texts",
                "heads_from_list_enable", "heads_from_list_chance", "heads_from_list_list",
                "random_heads_enable", "random_heads_chance"));
        consumed.add("old_villages_enable");
        consumed.add("starer_list");
        consumed.add("backrooms_extra_layouts");
        if (flat.keySet().stream().noneMatch(consumed::contains))
            throw new IllegalArgumentException("missing schemaVersion or recognized legacy settings");
        for (String key : flat.keySet()) {
            if (consumed.contains(key)) continue;
            if (key.equals("events") || key.equals("families") || key.equals("enabled") || key.equals("natural")
                    || key.equals("manual") || key.equals("capabilities") || key.equals("privacy") || key.equals("limits")
                    || key.equals("legacyCommands") || key.equals("naturalDimensions") || key.equals("pacing") || key.equals("escalation") || key.equals("graceDays"))
                throw new IllegalArgumentException("cannot mix legacy and v2 setting " + key);
            notes.add("Ignoring unrecognized legacy setting " + key);
        }
        return output;
    }

    static String enableKey(EventId id) {
        return switch (id) {
            case CHEST -> "haunted_chests_enable";
            case DOOR_REOPEN, DOOR_UNLOAD -> "haunted_doors_enable";
            default -> id.legacy == null ? null : id.legacy + "_enable";
        };
    }

    static String chanceKey(EventId id) {
        if (id.oneIn == 0 || id.legacy == null) return null;
        return id == FIRE ? "burn_down_house_chance_per_wake_up" : id.legacy + "_chance";
    }

    private boolean flag(String key, boolean fallback) {
        consumed.add(key);
        if (!flat.has(key)) return fallback;
        var v = flat.get(key);
        if (v.isJsonPrimitive()) {
            if (v.getAsString().equalsIgnoreCase("true")) return true;
            if (v.getAsString().equalsIgnoreCase("false")) return false;
        }
        throw new IllegalArgumentException(key + " expected true or false");
    }

    private int seconds(String key, int fallback) {
        int original = integer(key, fallback);
        int seconds = Math.clamp(original, 0, 86400);
        if (seconds != original) notes.add("Clamped " + key + " to " + seconds + " seconds.");
        return seconds;
    }

    private int integer(String key, int fallback) {
        consumed.add(key);
        if (!flat.has(key)) return fallback;
        var v = flat.get(key);
        if (v.isJsonPrimitive()) {
            try { return new java.math.BigDecimal(v.getAsString()).intValueExact(); }
            catch (NumberFormatException | ArithmeticException ignored) { /* report the key below */ }
        }
        throw new IllegalArgumentException(key + " expected a whole number");
    }

    private void list(JsonObject rule, String name, String key) {
        consumed.add(key);
        if (!flat.has(key)) return;
        var tuning = new JsonObject();
        var values = flat.get(key);
        String pattern = switch (name) {
            case "entries" -> ConfigReader.VISITOR;
            case "names" -> ConfigReader.NAME;
            case "sounds" -> ConfigReader.SOUND;
            default -> null;
        };
        if (pattern != null && values.isJsonArray()) {
            var filtered = new JsonArray();
            for (var item : values.getAsJsonArray()) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()
                        || item.getAsString().matches(pattern)) filtered.add(item);
            }
            if (filtered.size() != values.getAsJsonArray().size())
                notes.add("Ignoring " + (values.getAsJsonArray().size() - filtered.size()) + " malformed legacy entries in " + key);
            if (name.equals("entries")) {
                var guests = new JsonArray();
                for (var value : filtered) {
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
                        throw new IllegalArgumentException(key + " expected a list of strings");
                    var fields = java.util.Arrays.stream(value.getAsString().split(";")).filter(s -> !s.isEmpty()).toList();
                    guests.add(ConfigReader.JSON.toJsonTree(new Tuning.Guest(fields.getFirst(), fields.subList(1, fields.size()))));
                }
                values = guests;
            } else values = filtered;
        }
        tuning.add(name, values);
        rule.add("tuning", tuning);
    }
}
