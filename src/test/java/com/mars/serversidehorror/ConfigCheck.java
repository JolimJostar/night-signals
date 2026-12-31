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
        final ConfigFile.Parsed defaults = ConfigFile.defaults();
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
            var c = parsed.settings();
            switch (++count) {
                case 1 -> require(c.eventWhitelist.equals(java.util.Set.of("Alex")), "event whitelist example");
                case 2 -> require(c.rule(MIMIC_DEATH).natural() && c.rule(MIMIC_DEATH).oneIn() == 20
                        && ((Tuning.LowHealth)c.rule(MIMIC_DEATH).tuning()).maxHealth() == 6, "low-health mimic example");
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

    static void run(Path examples, Path temp) throws IOException {
        guide(examples.resolveSibling("docs/configuration.md"));
        var defaults = ConfigFile.defaults();
        var coverage = new Coverage();
        coverage.walk(defaults.resolved(), defaults.schema(), "");
        System.out.printf("CONFIG CHECK %d independent switches, %d numeric ranges, %d lists%n",
                coverage.switches, coverage.numbers, coverage.lists);
        var manual = ConfigFile.read(examples.resolve("manual-only/serversidehorror.json"));
        require(!ConfigFile.parse("\ufeff{\"schemaVersion\":2,\"enabled\":false}").settings().enabled, "UTF-8 BOM");
        require(ConfigFile.parse(defaults.json()).resolved().equals(defaults.resolved()), "defaults round trip");
        for (var id : ALL) {
            var d = defaults.settings().rule(id);
            var m = manual.settings().rule(id);
            require(d.oneIn() == id.oneIn && d.natural() == id.defaultNatural(), "defaults " + id);
            require(!m.natural() && m.manual() == id.supportsManual(), "manual " + id);
            require(m.tuning().equals(d.tuning()), "manual content " + id);
        }
        for (var key : List.of("sign", "head", "self_head", "random_head", "old_villages", "structure_markers",
                "trap", "world_traps", "legacy_sound", "break_torches", "replace_torches", "leaves", "fire"))
            invalid("{\"schemaVersion\":2,\"events\":{\"" + key + "\":{}}}");
        for (var fragment : List.of("\"legacyCommands\":true", "\"escalation\":{}", "\"privacy\":{\"replayChat\":true}",
                "\"events\":{\"steps\":{\"selfCommand\":false}}", "\"events\":{\"steps\":{\"operatorCommand\":true}}",
                "\"events\":{\"steps\":{\"tuning\":{\"sprint\":{}}}}", "\"events\":{\"watcher\":{\"followUp\":false}}"))
            invalid("{\"schemaVersion\":2," + fragment + "}");
        var mimicKeys = defaults.schema().getAsJsonObject("properties").getAsJsonObject("events")
                .getAsJsonObject("properties").getAsJsonObject("mimic").getAsJsonObject("properties")
                .getAsJsonObject("tuning").getAsJsonObject("properties");
        for (var key : List.of("response", "minDiscoveryTicks", "maxDiscoveryTicks")) {
            require(!mimicKeys.has(key), "obsolete mimic option in schema " + key);
            var value = key.equals("response") ? "[9,4]" : "50";
            invalid("{\"schemaVersion\":2,\"events\":{\"mimic\":{\"tuning\":{\"" + key + "\":" + value + "}}}}");
        }
        require(defaults.settings().eventWhitelist.isEmpty(), "unrestricted by default");
        {
            String field = "{\"schemaVersion\":2,\"eventWhitelist\":";
            var parsed = ConfigFile.parse(field + "[\"TestPlayer\"]}");
            require(parsed.settings().eventWhitelist.equals(java.util.Set.of("TestPlayer"))
                    && ConfigFile.parse(parsed.json()).settings().eventWhitelist.equals(parsed.settings().eventWhitelist),
                    "event whitelist survives export");
            invalid(field + "[\" \"]}");
            invalid(field + "true}");
        }
        var independent = ConfigFile.parse("{\"schemaVersion\":2,\"events\":{\"steps\":{\"enabled\":false}}}").settings();
        require(!independent.rule(STEPS).enabled() && independent.rule(SPRINT).enabled() && independent.rule(MIMIC).natural()
                && independent.rule(CHEST).natural(), "v2 no inheritance");
        for (String invalid : List.of("", "null", "[]", "{}{}", "{", "{\"enabled\":false}",
                "{/* v2 strict */ \"schemaVersion\":2}", "{\"schemaVersion\":3}",
                "{\"schemaVersion\":2,\"events\":{\"legacy_sound\":{\"tuning\":{\"sounds\":[\"a:b:c\"]}}}}",
                "{\"schemaVersion\":2,\"events\":{\"steps\":{\"excludedDimensions\":[\"Overworld\"]}}}", "{\"schemaVersion\":2,\"manual\":0}", "{\"schemaVersion\":2,\"enabld\":false}",
                "{\"schemaVersion\":2,\"events\":{\"door\":{}}}", "{\"schemaVersion\":2,\"events\":{\"steps\":null}}",
                "{\"schemaVersion\":2,\"events\":{\"mimic\":{\"tuning\":{\"skipProbability\":1,\"jitterProbability\":1}}}}",
                "{\"schemaVersion\":2,\"events\":{\"steps\":{\"oneIn\":2.5}}}",
                "{\"schemaVersion\":2,\"events\":{\"steps\":{\"enabled\":false,\"enabled\":true}}}",
                "{\"schemaVersion\":2,\"events\":{\"jumpscare\":{\"tuning\":{\"designs\":[1,3]}}}}",
                "{\"schemaVersion\":2,\"events\":{\"jumpscare\":{\"tuning\":{\"designs\":[4,4]}}}}",
                "{\"schemaVersion\":2,\"pacing\":{\"graceSeconds\":-1}}",
                "{\"schemaVersion\":2,\"limits\":{\"maxRadius\":1e9000}}",
                "{\"fake_steps_enable\":null}", "{\"fake_steps_enable\":false,\"events\":{}}",
                "{\"scary_sound_list\":[null]}", "{\"grace_period\":true}")) invalid(invalid);

        var people = ConfigFile.parse("""
                {"schemaVersion":2,"events":{"visitor":{"tuning":{"entries":[
                  {"name":"Guest","messages":["first","second"]},{"name":"Quiet","messages":[]}]}}}}
                """);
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
        require(!ConfigFile.createDefault(file, "replacement") && Files.readString(file).equals(defaults.json()),
                "do not overwrite an operator file created during startup");
        try (var siblings = Files.list(file.getParent())) {
            require(siblings.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")),
                    "no unfinished configuration left behind");
        }
        Files.writeString(file, "{}" + " ".repeat(ConfigFile.MAX_BYTES));
        ConfigFile.load(file);
        require(!Settings.current().enabled && Files.size(file) == ConfigFile.MAX_BYTES + 2, "oversize veto");
        for (var text : List.of("{\"fake_steps_enable\":false}", "{bad", "{}", "{\"schemaVersion\":2}")) {
            Files.writeString(file, text);
            ConfigFile.load(file);
            require(Files.readString(file).equals(text), "changed an existing file");
            require(Settings.current().enabled == text.contains("schemaVersion"), "fail closed and recover");
            if (Settings.current().enabled) require(Settings.current().rule(STEPS).natural(), "defaults leaked");
        }
    }
}
