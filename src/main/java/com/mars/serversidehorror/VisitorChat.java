package com.mars.serversidehorror;

/** Conversation timers belong to one TAB visit. A queued reaction contains no player text. */
final class VisitorChat {
    private final EventRun run;
    private final int greetingAt;
    private int age, nextLine, reactAt;
    private boolean greeted, asked, sleepRequested;

    VisitorChat(EventRun run) {
        this.run = run;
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
            return say(lines.greetings(), group);
        }
        if (reactAt > 0 && age >= reactAt) {
            reactAt = 0;
            return say(lines.reactions(), group);
        }
        if (age < greetingAt + 140 || sleepRequested || (asked && age % 20 != 0)) return null;
        long time = Math.floorMod(run.player.level().getOverworldClockTime(), 24000L);
        if (time >= 13000 && time < 23000) {
            sleepRequested = true;
            return say(lines.sleep(), group);
        }
        if (asked) return null;
        asked = true;
        return say(lines.questions(), group);
    }

    private String say(Text.Pool pool, boolean group) {
        var options = pool.forAudience(group);
        if (options.isEmpty()) return null;
        nextLine = age + 40;
        return options.get(run.random.nextInt(options.size()));
    }
}
