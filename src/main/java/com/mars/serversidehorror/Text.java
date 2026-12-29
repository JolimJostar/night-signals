package com.mars.serversidehorror;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Server-side translations work on vanilla clients without a language pack. */
public final class Text {
    static final String FILE = "night-signals-chat.json";
    private static final String DEFAULTS = resource(FILE);
    private static final Map<String, String> RUSSIAN = translations();
    private static volatile Language language = parse(DEFAULTS);

    record Pool(List<String> single, List<String> group) {
        static final Pool EMPTY = new Pool(List.of(), List.of());
        private static final Pattern SINGLE = Pattern.compile(
                "(?iU)\\b(ты|тебя|тебе|тобой|твой|твоя|твоё|твои|занимаешься|делаешь|спишь|будешь|поспи|ложись|давай|yourself)\\b");
        private static final Pattern GROUP = Pattern.compile(
                "(?iU)\\b(вы|вас|вам|вами|ваш|ваша|ваше|ваши|всем|ребята|занимаетесь|делаете|спите|будете|поспите|ложитесь|давайте"
                + "|guys|everyone|everybody|anyone|you all|y'all|yourselves)\\b");

        List<String> forAudience(boolean multiple) { return multiple ? group : single; }

        // Only unlabelled lines (old files, learned lines and custom scripts) need a best-effort language check.
        static boolean fits(String line, boolean multiple) {
            return !(multiple ? SINGLE : GROUP).matcher(line).find();
        }

        static Pool shared(List<String> lines) {
            return new Pool(lines.stream().filter(s -> fits(s, false)).toList(),
                    lines.stream().filter(s -> fits(s, true)).toList());
        }

        static Pool read(ConfigReader reader, JsonObject section, String key) {
            if (!section.get(key).isJsonObject()) return shared(strings(reader, key));
            var category = reader.group(key);
            return new Pool(strings(category, "single"), strings(category, "group"));
        }

        private static List<String> strings(ConfigReader reader, String key) {
            return reader.strings(key, List.of(), s -> !s.isBlank() && s.length() <= 256
                    && s.chars().noneMatch(c -> Character.isISOControl(c) || c == '§'),
                    "expected one plain text line of 1–256 characters");
        }
    }

    record Lines(Pool greetings, Pool questions, Pool sleep, Pool reactions, Pool goodbyes) {
        Lines(ConfigReader reader, JsonObject section) {
            this(Pool.read(reader, section, "greetings"), Pool.read(reader, section, "questions"),
                    Pool.read(reader, section, "sleep"), Pool.read(reader, section, "reactions"),
                    Pool.read(reader, section, "goodbyes"));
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
        var ru = new Lines(reader.group("ru"), input.getAsJsonObject("ru"));
        var en = new Lines(reader.group("en"), input.getAsJsonObject("en"));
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
            language = new Language(true, new Lines(Pool.EMPTY, Pool.EMPTY, Pool.EMPTY, Pool.EMPTY, Pool.EMPTY));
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
