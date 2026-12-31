package com.mars.serversidehorror;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.util.RandomSource;

/** World-local index of retained public lines. No author or visitor identity participates in selection. */
final class SharedChat {
    enum Kind { GREETING, QUESTION, SLEEP, REACTION }

    private static final Pattern TRAILING = Pattern.compile("[!?.…,() ]+$");
    private static final Pattern PLAIN = Pattern.compile("[а-яёa-z '’!?.,()…-]+");
    private static final Pattern RU = Pattern.compile("[а-яё]");
    private static final Pattern EN = Pattern.compile("[a-z]");
    private static final Pattern PRIVATE = Pattern.compile(
            "[а-яёa-z]\\.[а-яёa-z]|парол|логин|коорд|корды|телефон|почт|password|login|coords|email|token");
    private static final Pattern GREETING = Pattern.compile(
            "((всем |ооо+ )?(привет(ик)?|ку+|здаро+ва|здоро+во|здравствуй(те)?|здрасьте|дароу|хай|салют)( всем)?"
            + "|(hi|hey|hello|yo)( everyone| guys)?)");
    private static final Pattern SLEEP = Pattern.compile(
            "((го |давай |давайте |все |пошли )?(спать( будем)?|спим|поспи|поспите|ложись|ложитесь|скипнем ночь|в кровати)( пж)?"
            + "|(lets |let's |can we |can you |go |everyone )?(sleep|beds?|skip the night)( pls| please)?)");
    private static final Pattern REACTION = Pattern.compile(
            "(ах[ахвп]+|х[ахы]+|п[ахп]+|пон(ял|яла)?|ясно|о+го|о{2,}|ой|хм+|лол|ок(ей)?|ага|угу|да|нет|спс|спасибо"
            + "|ну норм|кайф|прикольно|круто|ничего себе|серь[её]зно|вплане|lol|ok(ay)?|wow|haha(ha)*|hmm+|nice|thanks|yeah|yep|nope)");
    private static final Pattern ASK = Pattern.compile(
            "((а |ну )?(ты |вы )?(где|куда|когда|када|почему|зачем|как|что|чем|кто|сколько|чо|шо|where|who|what|when|how|why)( .*)?|"
            + "(ты|вы) (тут|де|на базе|в шахте)|.+ (штоли|что ли))");

    static Kind classify(String line) {
        if (line.length() > 80) return null;
        String text = line.toLowerCase(Locale.ROOT);
        if (!PLAIN.matcher(text).matches() || PRIVATE.matcher(text).find()
                || RU.matcher(text).find() == EN.matcher(text).find()) return null;
        String words = TRAILING.matcher(text).replaceFirst("");
        if (GREETING.matcher(words).matches()) return Kind.GREETING;
        if (SLEEP.matcher(words).matches()) return Kind.SLEEP;
        if (REACTION.matcher(words).matches()) return Kind.REACTION;
        return text.endsWith("?") || ASK.matcher(words).matches() ? Kind.QUESTION : null;
    }

    // Lookups run while composing a reply. Evaluate language and audience once per distinct line.
    private static final class Line {
        final String text;
        final boolean russian, single, multiple;
        final int fingerprint;
        int references;

        Line(String text) {
            this.text = text;
            String normalized = text.toLowerCase(Locale.ROOT);
            russian = RU.matcher(normalized).find();
            single = Text.Pool.fits(text, false);
            multiple = Text.Pool.fits(text, true);
            fingerprint = normalized.hashCode();
        }
    }

    private final Map<Kind, Map<String, Line>> lines = new EnumMap<>(Kind.class);

    void add(String line) {
        String clean = line.strip();
        var kind = classify(clean);
        if (kind != null) lines.computeIfAbsent(kind, k -> new LinkedHashMap<>())
                .computeIfAbsent(clean, Line::new).references++;
    }

    void remove(String line) {
        String clean = line.strip();
        var kind = classify(clean);
        if (kind == null) return;
        var pool = lines.get(kind);
        if (pool != null) pool.computeIfPresent(clean, (key, entry) -> --entry.references == 0 ? null : entry);
    }

    static int fingerprint(String line) { return line.strip().toLowerCase(Locale.ROOT).hashCode(); }

    String pick(Kind kind, boolean group, int trigger, RandomSource random) {
        var pool = lines.get(kind);
        if (pool == null) return null;
        boolean russian = Text.ru();
        String choice = null;
        int matches = 0;
        // Reservoir order and one vote per retained text are independent of reference count.
        for (var line : pool.values()) {
            if (line.russian != russian || !(group ? line.multiple : line.single)) continue;
            if (kind == Kind.REACTION && line.fingerprint == trigger) continue;
            if (random.nextInt(++matches) == 0) choice = line.text;
        }
        return choice;
    }
}
