package com.mars.serversidehorror;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Conversation timers belong to one TAB visit. A queued reaction contains no player text. */
final class VisitorChat {
    private enum Kind { GREETING, QUESTION, SLEEP, REACTION }
    private final EventRun run;
    private final UUID speaker;
    private final int greetingAt;
    private int age, nextLine, reactAt;
    private boolean greeted, asked, sleepRequested;

    VisitorChat(EventRun run, UUID speaker) {
        this.run = run;
        this.speaker = speaker;
        var range = run.id.options(Tuning.Join.class).messageDelay();
        greetingAt = Math.clamp(60, range.min(), range.max());
    }

    void react() {
        if (reactAt == 0) reactAt = Math.max(age + 40, greetingAt + 40);
    }

    String tick(boolean group) {
        age++;
        if (age < greetingAt || age < nextLine) return null;
        var lines = Text.language().lines();
        if (!greeted) {
            greeted = true;
            return say(Kind.GREETING, lines.greetings(), group);
        }
        if (reactAt > 0 && age >= reactAt) {
            reactAt = 0;
            return say(Kind.REACTION, lines.reactions(), group);
        }
        if (age < greetingAt + 140 || sleepRequested || (asked && age % 20 != 0)) return null;
        long time = Math.floorMod(run.player.level().getOverworldClockTime(), 24000L);
        if (time >= 13000 && time < 23000) {
            sleepRequested = true;
            return say(Kind.SLEEP, lines.sleep(), group);
        }
        if (asked) return null;
        asked = true;
        return say(Kind.QUESTION, lines.questions(), group);
    }

    private String say(Kind kind, Text.Pool pool, boolean group) {
        var options = pool.forAudience(group);
        if (options.isEmpty()) return null;
        nextLine = age + 40;
        // Consult history only at delivery, after reset and opt-out checks. Manual visits use authored lines.
        if (speaker != null && CommonClass.replayEnabled()
                && CommonClass.chanceOneIn(run.random, run.id.options(Tuning.Join.class).replayOneIn())) {
            var memory = run.player.level().getServer().overworld().getDataStorage().get(PlayerMemory.TYPE);
            if (memory != null) {
                var matches = memory.messages(speaker).stream()
                        .filter(line -> fits(kind, line) && Text.Pool.fits(line, group)).toList();
                if (!matches.isEmpty()) return matches.get(run.random.nextInt(matches.size()));
            }
        }
        return options.get(run.random.nextInt(options.size()));
    }

    private static final Pattern GREETING = Pattern.compile(
            "(привет(ик)?|ку|здарова|всем привет|хай|hi|hey|hello|yo|hey everyone)[!?. ]*");
    private static final Pattern REACTION = Pattern.compile(
            "(ахах[ах]*|хаха[ха]*|пон|ясно|ого|хм+|лол|ок|lol|ok|wow|haha(ha)*|hmm+)[!?. ]*");
    private static final Pattern SLEEP = Pattern.compile(
            "((го |давай |давайте |все )?(спать( будем)?|спим|поспи|поспите|ложись|ложитесь|скипнем ночь|в кровати)( пж)?"
            + "|(lets |let's |can we |go )?(sleep|beds?|skip the night)( pls| please)?)[!?. ]*");
    private static final Pattern RU = Pattern.compile("[а-яё]");
    private static final Pattern EN = Pattern.compile("[a-z]");

    private static boolean fits(Kind kind, String line) {
        String text = line.strip().toLowerCase(Locale.ROOT);
        if (text.length() > 80 || !(Text.ru() ? RU : EN).matcher(text).find()) return false;
        if (!Text.ru() && RU.matcher(text).find()) return false;
        if (GREETING.matcher(text).matches())
            return kind == Kind.GREETING;
        if (REACTION.matcher(text).matches())
            return kind == Kind.REACTION;
        if (SLEEP.matcher(text).matches())
            return kind == Kind.SLEEP;
        return kind == Kind.QUESTION && text.endsWith("?");
    }
}
