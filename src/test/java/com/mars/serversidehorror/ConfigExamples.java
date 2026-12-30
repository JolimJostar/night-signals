package com.mars.serversidehorror;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;

/** Uses the production reader. No Minecraft bootstrap and no access to any game directory. */
public final class ConfigExamples {
    public static void main(String[] args) {
        try {
            run(args);
        } catch (java.nio.file.FileAlreadyExistsException conflict) {
            System.err.println("Output exists, choose a new file. " + conflict.getFile());
            System.exit(2);
        } catch (IOException | IllegalArgumentException problem) {
            System.err.println("Configuration error. " + problem.getMessage());
            System.exit(1);
        }
    }

    private static ConfigFile.Parsed read(String path) throws IOException {
        var parsed = ConfigFile.read(Path.of(path));
        parsed.notes().forEach(System.out::println);
        return parsed;
    }

    private static void run(String[] args) throws IOException {
        var examples = Path.of(args[0]);
        if (args.length == 4 && args[2].equals("--validate")) {
            var parsed = read(args[3]);
            System.out.println("Valid " + (parsed.legacy() ? "flat legacy config" : "v2 config"));
            return;
        }
        if (args.length == 5 && args[2].equals("--export")) {
            var parsed = read(args[3]);
            Files.writeString(Path.of(args[4]), parsed.json(), StandardOpenOption.CREATE_NEW);
            System.out.println("Wrote a resolved v2 copy to " + args[4]);
            return;
        }
        boolean generate = args.length == 3 && args[2].equals("--generate");
        if (!generate && args.length != 2)
            throw new IllegalArgumentException("Use --validate FILE, --export INPUT NEW_OUTPUT or --generate");
        var defaults = ConfigFile.parse("{}");
        JsonObject manual = defaults.resolved().deepCopy();
        manual.addProperty("natural", false);
        manual.getAsJsonObject("pacing").addProperty("gazeWatcher", false);
        for (var id : EventId.ALL) {
            var entry = manual.getAsJsonObject("events").getAsJsonObject(id.key);
            if (id.automatic()) entry.addProperty("natural", false);
        }
        var travel = manual.deepCopy();
        travel.addProperty("natural", true);
        var backrooms = travel.getAsJsonObject("events").getAsJsonObject("backrooms");
        backrooms.addProperty("natural", true);
        backrooms.addProperty("worldGrace", false);
        backrooms.addProperty("personalGrace", false);
        var docs = examples.resolveSibling("docs");
        var reference = new ConfigReference(defaults);
        String settings = reference.settings(); // also annotates the schema
        var content = Map.of(examples.resolve("serversidehorror.json"), reference.example(defaults),
                examples.resolve("manual-only/serversidehorror.json"), reference.example(ConfigFile.parse(manual.toString())),
                examples.resolve("backrooms-test/serversidehorror.json"), reference.example(ConfigFile.parse(travel.toString())),
                docs.resolve("settings.md"), settings,
                docs.resolve("events.md"), reference.events(),
                examples.resolve("serversidehorror.schema.json"), ConfigReader.JSON.toJson(defaults.schema()) + "\n");
        for (var item : content.entrySet()) {
            var file = item.getKey();
            if (generate) Files.writeString(file, item.getValue());
            if (!Files.readString(file).replace("\r\n", "\n").equals(item.getValue()))
                throw new AssertionError("Stale " + file + ". Run python tools/test_config.py --generate");
        }
        ConfigCheck.run(examples, Path.of(args[1]));
        System.out.println("CONFIG PASS " + EventId.ALL.size() + " rules, legacy fixtures, malformed files, examples, reference and schema");
    }
}
