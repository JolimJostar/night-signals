package com.mars.serversidehorror;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.mars.serversidehorror.EventId.*;

final class ConfigCheck {
    private static void require(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }

    private static void invalid(String text) {
        try { ConfigFile.parse(text); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted invalid config " + text);
    }

    private static void branch(JsonObject node, String path, com.google.gson.JsonElement value) {
        String[] parts = path.split("\\.");
        for (int i = 0; i < parts.length - 1; i++) {
            if (!node.has(parts[i])) node.add(parts[i], new JsonObject());
            node = node.getAsJsonObject(parts[i]);
        }
        node.add(parts[parts.length - 1], value);
    }

    private static ConfigReader change(String path, com.google.gson.JsonElement value) {
        var input = new JsonObject();
        input.addProperty("schemaVersion", Settings.VERSION);
        branch(input, path, value);
        return new ConfigReader(input);
    }

    private static void outOfBounds(String path, Number value) {
        try {
            new Settings(change(path, new com.google.gson.JsonPrimitive(value)));
            throw new AssertionError("Accepted " + path + " = " + value);
        } catch (IllegalArgumentException expected) {
            require(expected.getMessage().contains("$." + path), "missing error path " + path);
        }
    }

    /** Walk exactly the same schema used by operators. Every new switch and scalar joins this test. */
    private static final class Coverage {
        final ConfigFile.Parsed defaults = ConfigFile.parse("{}");
        int switches, numbers, lists;

        void walk(JsonObject node, JsonObject spec, String prefix) {
            var keys = spec.getAsJsonObject("properties");
            require(node.keySet().equals(keys.keySet()), "schema mismatch at " + prefix);
            for (var key : node.keySet()) {
                String path = prefix + key;
                var value = node.get(key);
                var field = keys.getAsJsonObject(key);
                if (value.isJsonObject()) {
                    walk(value.getAsJsonObject(), field, path + ".");
                    continue;
                }
                require(value.equals(field.get("default")), "schema default " + path);
                switch (field.get("type").getAsString()) {
                    case "boolean" -> {
                        var flip = new com.google.gson.JsonPrimitive(!value.getAsBoolean());
                        var reader = change(path, flip);
                        var result = new Settings(reader);
                        var expected = defaults.resolved().deepCopy();
                        branch(expected, path, flip);
                        require(expected.equals(reader.resolved), "switch leaked into a sibling at " + path);
                        if (path.startsWith("events.")) for (var id : ALL) {
                            boolean affected = path.startsWith("events." + id.key + ".");
                            require(result.rule(id).equals(defaults.settings().rule(id)) != affected,
                                    "wrong rule affected at " + path + " -> " + id);
                        }
                        switches++;
                    }
                    case "number", "integer" -> {
                        outOfBounds(path, field.get("minimum").getAsDouble() - 1);
                        outOfBounds(path, field.get("maximum").getAsDouble() + 1);
                        numbers++;
                    }
                    case "array" -> {
                        var copy = value.getAsJsonArray().deepCopy();
                        copy.add(com.google.gson.JsonNull.INSTANCE);
                        try {
                            new Settings(change(path, copy));
                            throw new AssertionError("Accepted null at " + path);
                        } catch (IllegalArgumentException expected) {
                            require(expected.getMessage().contains("$." + path), "missing list path " + path);
                        }
                        lists++;
                    }
                    default -> throw new AssertionError("Add a schema check for " + path);
                }
            }
        }
    }

    private static void guide(Path file) throws IOException {
        String fence = "```";
        var examples = java.util.regex.Pattern.compile("(?ms)^" + fence + "json\\s*$(.*?)^" + fence + "\\s*$")
                .matcher(Files.readString(file));
        int count = 0;
        while (examples.find()) {
            var parsed = ConfigFile.parse(examples.group(1));
            require(!parsed.legacy() && parsed.notes().isEmpty(), "v2 guide example " + count);
            var c = parsed.settings();
            switch (++count) {
                case 1 -> require(c.eventWhitelist.equals(java.util.Set.of("Alex")), "event whitelist example");
                case 2 -> require(c.rule(MIMIC_DEATH).natural() && c.rule(MIMIC_DEATH).oneIn() == 1
                        && ((Tuning.LowHealth)c.rule(MIMIC_DEATH).tuning()).maxHealth() == 4, "low-health mimic example");
                case 3 -> require(!c.natural && c.manual, "manual-only example");
                case 4 -> require(!c.capabilities.worldEdits() && !c.family(Family.WATCHERS)
                        && !c.rule(JUMPSCARE).enabled(), "private example");
                case 5 -> require(!c.rule(STEPS).enabled() && c.rule(MINING).enabled(), "independent mining example");
                case 6 -> require(!c.naturalDimensions.allows("minecraft:the_end")
                        && !c.rule(VISITOR).in("minecraft:the_end"), "dimension example");
            }
        }
        require(count >= 6, "missing config examples in " + file);
    }

    private static void soundLibrary(ConfigFile.Parsed defaults, Path old) throws IOException {
        var kept = List.of("minecraft:block.bell.resonate", "minecraft:block.bell.use",
                "minecraft:entity.splash_potion.break");
        require(((Tuning.Sounds)defaults.settings().rule(LEGACY_SOUND).tuning()).sounds().equals(kept),
                "operator sound defaults");
        var original = ConfigFile.object(Files.readString(old)).getAsJsonArray("scary_sound_list");
        var prior = defaults.resolved().deepCopy();
        var options = prior.getAsJsonObject("events").getAsJsonObject("legacy_sound").getAsJsonObject("tuning");
        options.add("sounds", original);
        var upgraded = ConfigFile.parse(prior.toString());
        require(upgraded.resolved().equals(defaults.resolved())
                && upgraded.settings().rule(LEGACY_SOUND).equals(defaults.settings().rule(LEGACY_SOUND)),
                "original full v2 list upgrades in memory and on export");
        var custom = List.of("minecraft:entity.arrow.hit", "minecraft:block.bell.use");
        options.add("sounds", ConfigReader.JSON.toJsonTree(custom));
        for (var text : List.of(prior.toString(), "{\"scary_sound_list\":" + ConfigReader.JSON.toJson(custom) + "}")) {
            var parsed = ConfigFile.parse(text);
            require(((Tuning.Sounds)parsed.settings().rule(LEGACY_SOUND).tuning()).sounds().equals(custom),
                    "preserve explicit operator sound choices");
        }
    }

    static void run(Path examples, Path temp) throws IOException {
        guide(examples.resolveSibling("docs/configuration.md"));
        var defaults = ConfigFile.parse("{}");
        var coverage = new Coverage();
        coverage.walk(defaults.resolved(), defaults.schema(), "");
        System.out.printf("CONFIG CHECK %d independent switches, %d numeric ranges, %d lists%n",
                coverage.switches, coverage.numbers, coverage.lists);
        var old = examples.resolve("legacy/serversidehorror.json");
        soundLibrary(defaults, old);
        var noDecor = ConfigFile.parse("""
                {"schemaVersion":2,"families":{"decor":true},"events":{
                "sign":{"enabled":true,"oneIn":1,"tuning":{"texts":["old"]}},
                "head":{"startsEscalation":true},"self_head":{"enabled":true},"random_head":{"enabled":true}}}
                """);
        require(noDecor.resolved().equals(defaults.resolved()), "old sign and head rules are inert");
        require(!defaults.resolved().getAsJsonObject("families").has("decor"), "no decoration family on export");
        for (String key : List.of("sign","head","random_head","self_head"))
            require(!defaults.resolved().getAsJsonObject("events").has(key), "removed " + key);
        var legacy = ConfigFile.read(old);
        var legacyManual = ConfigFile.read(examples.resolve("legacy/manual-only.json"));
        var manual = ConfigFile.read(examples.resolve("manual-only/serversidehorror.json"));
        require(legacy.legacy() && legacyManual.legacy() && !manual.legacy(), "format detection");
        var warnings = ConfigFile.parse("{\"grace_period\":3,\"unknown_legacy\":false,\"starer_list\":[],"
                + "\"random_fake_joiner_list\":[\"Bad Name;hi\"]}").notes();
        require(warnings.size() == 3 && warnings.stream().noneMatch(note -> note.contains("Bad Name")),
                "migration reports retired, unknown and malformed settings without content");
        require(!legacyManual.settings().natural, "legacy manual-only veto for future events");
        var commented = ConfigFile.parse("{/* legacy comments */ 'fake_steps_enable': false}").settings();
        require(!commented.rule(MIMIC).natural(), "legacy Gson compatibility");
        require(!ConfigFile.parse("\ufeff{\"schemaVersion\":2,\"enabled\":false}").settings().enabled, "UTF-8 BOM");
        require(ConfigFile.parse(legacy.json()).resolved().equals(legacy.resolved()), "round trip migration");
        for (var id : ALL) {
            var d = defaults.settings().rule(id);
            var v1 = legacy.settings().rule(id);
            var m = legacyManual.settings().rule(id);
            var v2 = manual.settings().rule(id);
            require(d.oneIn() == v1.oneIn() && (id.retired() || d.natural() == v1.natural()), "old defaults " + id);
            if (id.retired()) require(!d.enabled() && !d.natural() && !v1.enabled(), "retired defaults " + id);
            boolean manualRoute = !id.retired() && id.supportsManual();
            require(!v2.natural() && v2.manual() == manualRoute, "v2 manual " + id);
            require(!m.natural() && m.manual() == manualRoute,
                    "legacy manual " + id);
            require(id == FIRE || d.worldGrace() == v1.worldGrace(), "grace " + id);
            require(d.tuning().equals(v1.tuning()), "old content " + id);
            require(v2.tuning().equals(d.tuning()), "manual content " + id);
        }
        require(!legacy.settings().rule(FIRE).worldGrace(), "old fire grace exception");
        var worldgen = ConfigFile.parse("""
                {"schemaVersion":2,"families":{"structures":true},"capabilities":{"structures":true},
                 "events":{"old_villages":{"enabled":true,"natural":true},"structure_markers":{"enabled":true,
                 "tuning":{"observer":true}}}}
                """);
        require(worldgen.resolved().equals(defaults.resolved()), "retired generation options cannot change defaults");
        require(!worldgen.resolved().getAsJsonObject("families").has("structures")
                && !worldgen.resolved().getAsJsonObject("capabilities").has("structures")
                && !worldgen.resolved().getAsJsonObject("events").has("old_villages")
                && !worldgen.resolved().getAsJsonObject("events").has("structure_markers"), "worldgen removed from export");
        var previous = ConfigFile.parse("""
                {"schemaVersion":2,"events":{"trap":{"enabled":true,"oneIn":1,"tuning":{"templates":[4,3,1]}},
                "world_traps":{"enabled":true,"tuning":{"templates":[1,7,16]}}}}
                """);
        require(previous.resolved().equals(defaults.resolved()), "old trap options must be inert");
        require(!previous.resolved().getAsJsonObject("events").has("trap")
                && !previous.resolved().getAsJsonObject("events").has("world_traps"), "no trap options on export");
        invalid("""
                {"schemaVersion":2,"events":{"traps":{"enabled":true}}}
                """);
        require(defaults.settings().eventWhitelist.isEmpty(), "unrestricted by default");
        for (var prefix : List.of("{\"schemaVersion\":2,", "{")) {
            String field = prefix + "\"eventWhitelist\":";
            var parsed = ConfigFile.parse(field + "[\"TestPlayer\"]}");
            require(parsed.settings().eventWhitelist.equals(java.util.Set.of("TestPlayer"))
                    && ConfigFile.parse(parsed.json()).settings().eventWhitelist.equals(parsed.settings().eventWhitelist),
                    "event whitelist survives export");
            invalid(field + "[\" \"]}");
            invalid(field + "true}");
        }
        var original = ConfigFile.object(Files.readString(old));
        require(original.size() == 63, "legacy fixture changed");
        var ignored = List.of("starer_list", "grace_period_applies_to_traps", "setting_up_new_traps_enable",
                "setting_up_new_traps_chance", "traps_enable", "random_signs_chance", "random_signs_enable",
                "random_signs_texts", "heads_from_list_chance", "heads_from_list_enable", "heads_from_list_list",
                "random_heads_enable", "random_heads_chance", "old_villages_enable");
        for (String key : original.keySet()) {
            var copy = original.deepCopy();
            var value = copy.get(key);
            if (value.isJsonArray()) copy.add(key, new com.google.gson.JsonArray());
            else if (value.getAsJsonPrimitive().isNumber()) copy.addProperty(key, value.getAsInt() + 1);
            else copy.addProperty(key, !value.getAsBoolean());
            var translated = ConfigFile.parse(copy.toString());
            require(translated.resolved().equals(legacy.resolved()) == ignored.contains(key), "flat key " + key);
        }
        var inherited = ConfigFile.parse("{\"fake_steps_enable\":false}").settings();
        for (var id : List.of(STEPS, SPRINT, MIMIC, STUCK_DOOR, DOOR_REOPEN, DOOR_UNLOAD, CHEST))
            require(!inherited.rule(id).natural(), "missing v1 flags " + id);
        require(!ConfigFile.parse("{\"herobrine_starer_enable\":false}").settings().pacing.gazeWatcher(),
                "retain disabled natural gaze in flat files");
        var retiredPairs = ConfigFile.parse("""
                {"schemaVersion":2,"escalation":{"enabled":true,"graceSeconds":47,"maxWaitTicks":1},
                 "events":{"reconnect":{"oneIn":1},"preview":{"enabled":true},"steps":{"startsEscalation":true},
                 "watcher":{"followUp":false},"mining":{"followUp":true,"followUpWeight":99}}}
                """);
        require(retiredPairs.settings().pacing.graceSeconds() == 47 && !retiredPairs.settings().pacing.gazeWatcher()
                && retiredPairs.settings().rule(STEPS).natural(), "retain grace and gaze veto in v2");
        for (var removed : List.of("escalation", "startsEscalation", "followUp", "reconnect", "preview"))
            require(!retiredPairs.json().contains("\"" + removed), "removed field " + removed);
        var combined = ConfigFile.parse("""
                {"schemaVersion":2,"events":{"steps":{"oneIn":91,"manual":false,"tuning":{
                    "walk":false,"minPauseTicks":40,"maxPauseTicks":60,"sprint":{"strides":3,"volume":0.75}}}}}
                """);
        var sprint = combined.settings().rule(SPRINT);
        require(!combined.settings().rule(STEPS).enabled() && sprint.enabled() && !sprint.manual()
                && sprint.oneIn() == 91 && ((Tuning.Sprint)sprint.tuning()).strides() == 3
                && ((Tuning.Sprint)sprint.tuning()).volume() == 0.75f, "v2 combined sprint policy and tuning");
        require(ConfigFile.parse(combined.json()).json().equals(combined.json()), "split settings round trip");
        var quiet = ConfigFile.parse("""
                {"schemaVersion":2,"events":{"steps":{"tuning":{"sprint":{"enabled":false}}}}}
                """).settings();
        require(quiet.rule(STEPS).enabled() && !quiet.rule(SPRINT).enabled(), "old sprint switch");
        var override = ConfigFile.parse("""
                {"schemaVersion":2,"events":{"steps":{"enabled":false,"tuning":{"walk":true}},
                    "sprint":{"enabled":true,"oneIn":31}}}
                """).settings();
        require(!override.rule(STEPS).enabled() && override.rule(SPRINT).enabled()
                && override.rule(SPRINT).oneIn() == 31, "explicit sprint wins");
        var independent = ConfigFile.parse("{\"schemaVersion\":2,\"events\":{\"steps\":{\"enabled\":false}}}").settings();
        require(!independent.rule(STEPS).enabled() && independent.rule(SPRINT).enabled() && independent.rule(MIMIC).natural()
                && independent.rule(CHEST).natural(), "v2 no inheritance");
        var explicit = ConfigFile.parse("{\"fake_steps_enable\":false,\"mimic_steps_enable\":true,\"fake_steps_chance\":-5}").settings();
        require(explicit.rule(MIMIC).natural() && explicit.rule(STEPS).oneIn() == 0 && explicit.rule(SPRINT).oneIn() == 0, "v1 explicit flags");
        for (String invalid : List.of("", "null", "[]", "{}{}", "{", "{\"enabled\":false}",
                "{/* v2 strict */ \"schemaVersion\":2}", "{\"schemaVersion\":3}",
                "{\"schemaVersion\":2,\"events\":{\"legacy_sound\":{\"tuning\":{\"sounds\":[\"a:b:c\"]}}}}",
                "{\"schemaVersion\":2,\"events\":{\"steps\":{\"excludedDimensions\":[\"Overworld\"]}}}", "{\"schemaVersion\":2,\"manual\":0}", "{\"schemaVersion\":2,\"enabld\":false}",
                "{\"schemaVersion\":2,\"events\":{\"door\":{}}}", "{\"schemaVersion\":2,\"events\":{\"steps\":null}}",
                "{\"schemaVersion\":2,\"events\":{\"mimic\":{\"tuning\":{\"skipProbability\":1,\"jitterProbability\":1}}}}",
                "{\"schemaVersion\":2,\"events\":{\"steps\":{\"oneIn\":2.5}}}",
                "{\"schemaVersion\":2,\"events\":{\"steps\":{\"enabled\":false,\"enabled\":true}}}",
                "{\"schemaVersion\":2,\"events\":{\"jumpscare\":{\"tuning\":{\"designs\":[2]}}}}",
                "{\"schemaVersion\":2,\"events\":{\"jumpscare\":{\"tuning\":{\"designs\":[4,4]}}}}",
                "{\"schemaVersion\":2,\"pacing\":{\"graceSeconds\":-1}}",
                "{\"schemaVersion\":2,\"limits\":{\"maxRadius\":1e9000}}",
                "{\"fake_steps_enable\":null}", "{\"fake_steps_enable\":false,\"events\":{}}",
                "{\"scary_sound_list\":[null]}", "{\"grace_period\":true}")) invalid(invalid);

        var people = ConfigFile.parse("{\"random_fake_joiner_list\":[\"Guest;first;;second;\",\"Quiet;\"]}");
        var guests = ((Tuning.Join)people.settings().rule(VISITOR).tuning()).entries();
        require(guests.equals(List.of(new Tuning.Guest("Guest", List.of("first", "second")),
                new Tuning.Guest("Quiet", List.of()))), "visitor message conversion");
        require(people.resolved().equals(ConfigFile.parse(people.json()).resolved()), "visitor round trip");
        for (var bad : List.of("\"Guest;line\"", "{}", "{\"name\":\"Guest\",\"messages\":[null]}",
                "{\"name\":\"Guest\",\"messages\":[],\"typo\":true}", "{\"name\":\"bad name\",\"messages\":[]}"))
            invalid("{\"schemaVersion\":2,\"events\":{\"visitor\":{\"tuning\":{\"entries\":[" + bad + "]}}}}");

        var file = temp.resolve("test-config/serversidehorror.json");
        ConfigFile.load(file);
        require(Files.readString(file).equals(defaults.json()), "first startup");
        Files.writeString(file, "{}" + " ".repeat(ConfigFile.MAX_BYTES));
        ConfigFile.load(file);
        require(!Settings.current().enabled && Files.size(file) == ConfigFile.MAX_BYTES + 2, "oversize veto");
        for (var text : List.of(Files.readString(old), "{\"fake_steps_enable\":false}", "{bad", "{}")) {
            Files.writeString(file, text);
            ConfigFile.load(file);
            require(Files.readString(file).equals(text), "changed an existing file");
            require(Settings.current().enabled != text.equals("{bad"), "fail closed and recover");
            if (text.equals("{}")) require(Settings.current().rule(STEPS).natural(), "defaults leaked");
        }
    }
}
