package com.mars.serversidehorror;

import com.mars.serversidehorror.SharedChat.Kind;

/** Conversation timers belong to one TAB visit. A queued reaction contains no player text. */
final class VisitorChat {
    private final EventRun run;
    private final int greetingAt;
    private int age, nextLine, reactAt, trigger;
    private boolean greeted, asked, sleepRequested;

    VisitorChat(EventRun run) {
        this.run = run;
        var range = run.id.options(Tuning.Join.class).messageDelay();
        greetingAt = Math.clamp(60, range.min(), range.max());
    }

    void react(int fingerprint) {
        if (reactAt != 0) return;
        reactAt = Math.max(age + 40, greetingAt + 40);
        trigger = fingerprint;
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
        // Consult the world only at delivery so resets and recording opt-outs apply to pending visits.
        if (CommonClass.historyEnabled()
                && CommonClass.chanceOneIn(run.random, run.id.options(Tuning.Join.class).learnedOneIn())) {
            var memory = run.player.level().getServer().overworld().getDataStorage().get(PlayerMemory.TYPE);
            if (memory != null) {
                var learned = memory.shared().pick(kind, group, trigger, run.random);
                if (learned != null) return learned;
            }
        }
        return options.get(run.random.nextInt(options.size()));
    }
}
