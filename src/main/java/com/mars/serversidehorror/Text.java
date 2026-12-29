package com.mars.serversidehorror;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Server-side translations work on vanilla clients without a language pack. */
public final class Text {
    static final String FILE = "night-signals-chat.json";
    private static final String DEFAULTS = resource(FILE);
    private static final Map<String, String> RUSSIAN = translations();
    private static volatile Language language = parse(DEFAULTS);

    record Lines(List<String> greetings, List<String> questions, List<String> sleep, List<String> reactions) {
        Lines(ConfigReader reader) {
            this(read(reader, "greetings"), read(reader, "questions"), read(reader, "sleep"), read(reader, "reactions"));
        }

        private static List<String> read(ConfigReader reader, String key) {
            return reader.strings(key, List.of(), s -> !s.isBlank() && s.length() <= 256
                    && s.chars().noneMatch(c -> Character.isISOControl(c) || c == '§'),
                    "expected one plain text line of 1–256 characters");
        }
    }

    record Language(boolean russian, Lines lines) {}

    private static String resource(String name) {
        try (var stream = Text.class.getResourceAsStream("/" + name)) {
            if (stream == null) throw new IllegalStateException("Missing " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException(name, ex);
        }
    }

    private static Map<String, String> translations() {
        var result = new HashMap<String, String>();
        ConfigFile.object(resource("night-signals-ru.json")).asMap().forEach((key, value) ->
                result.put(key, value.getAsString()));
        return Map.copyOf(result);
    }

    static Language parse(String json) {
        var input = ConfigFile.object(json);
        var selected = input.remove("language");
        if (selected != null && (!selected.isJsonPrimitive() || !selected.getAsJsonPrimitive().isString()
                || !List.of("ru", "en").contains(selected.getAsString())))
            throw new IllegalArgumentException("language must be ru or en");
        boolean russian = selected == null || selected.getAsString().equals("ru");
        var defaults = ConfigFile.object(DEFAULTS);
        for (String key : List.of("ru", "en")) {
            if (!input.has(key)) input.add(key, defaults.get(key));
            else if (input.get(key).isJsonObject()) {
                var group = input.getAsJsonObject(key);
                defaults.getAsJsonObject(key).asMap().forEach((name, lines) -> {
                    if (!group.has(name)) group.add(name, lines);
                });
            }
        }
        var reader = new ConfigReader(input);
        var ru = new Lines(reader.group("ru"));
        var en = new Lines(reader.group("en"));
        reader.checkKeys();
        return new Language(russian, russian ? ru : en);
    }

    static void load(Path config) {
        try {
            Files.createDirectories(config.getParent());
            if (Files.notExists(config)) Files.writeString(config, DEFAULTS, StandardOpenOption.CREATE_NEW);
            if (Files.size(config) > ConfigFile.MAX_BYTES) throw new IOException("chat file exceeds 4 MiB");
            language = parse(Files.readString(config));
        } catch (IOException | IllegalArgumentException bad) {
            Constants.LOG.error("Check {} and restart. TAB conversation disabled. {}", config, bad.getMessage());
            language = new Language(true, new Lines(List.of(), List.of(), List.of(), List.of()));
        }
    }

    static Language language() { return language; }
    static void install(Language value) { language = value; }
    static boolean ru() { return language.russian(); }
    static String pick(String en, String ru) { return ru() ? ru : en; }
    static String tr(String text) { return ru() && text != null ? RUSSIAN.getOrDefault(text, text) : text; }
    public static MutableComponent component(String text) { return Component.literal(tr(text)); }

    private Text() {}
}
