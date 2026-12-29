package com.mars.serversidehorror;

import com.mars.serversidehorror.SharedChat.Kind;

/** Conversation timers belong to one TAB visit. A queued reaction contains no player text. */
final class VisitorChat {
    enum Mode { AUTO, NORMAL, SILENT }

    private final EventRun run;
    private final Tuning.Speech speech;
    private final int greetingAt, questionAt, goodbyeLead;
    private int age, nextLine, reactAt, trigger;
    private boolean asked, sleepChecked, ended;

    static VisitorChat create(EventRun run, Mode mode) {
        var options = run.id.options(Tuning.Join.class);
        if (mode == Mode.SILENT || !options.chat()) return null;
        if (mode == Mode.AUTO && run.random.nextInt(100) < options.speech().silent()) return null;
        return new VisitorChat(run, options);
    }

    private VisitorChat(EventRun run, Tuning.Join options) {
        this.run = run;
        speech = options.speech();
        var bounds = options.messageDelay();
        greetingAt = Math.clamp(run.random.nextInt(40, 241), bounds.min(), bounds.max());
        questionAt = Math.max(greetingAt + 40, speech.questionDelay().roll(run.random::nextInt));
        goodbyeLead = roll(speech.goodbye()) ? speech.goodbyeDelay().roll(run.random::nextInt) : 0;
    }

    private boolean roll(int percent) { return run.random.nextInt(100) < percent; }

    boolean canReact() { return !ended && reactAt == 0; }

    void react(int fingerprint) {
        if (!canReact() || !roll(speech.reaction())) return;
        reactAt = Math.max(age + speech.reactionDelay().roll(run.random::nextInt), greetingAt + 40);
        trigger = fingerprint;
    }

    String tick(boolean group, int remaining) {
        age++;
        if (ended || age < greetingAt) return null;
        var lines = Text.language().lines();
        if (remaining == goodbyeLead && age >= nextLine && age > greetingAt) {
            var choices = lines.goodbyes().forAudience(group);
            if (!choices.isEmpty()) {
                ended = true;
                return choices.get(run.random.nextInt(choices.size()));
            }
        }
        if (age < nextLine) return null;
        if (age == greetingAt)
            return roll(speech.greeting()) ? say(Kind.GREETING, lines.greetings(), group) : null;
        if (reactAt > 0 && age >= reactAt) {
            reactAt = 0;
            return say(Kind.REACTION, lines.reactions(), group);
        }
        if (age < questionAt || sleepChecked || (asked && age % 20 != 0)) return null;
        long time = Math.floorMod(run.player.level().getOverworldClockTime(), 24000L);
        if (time >= 13000 && time < 23000) {
            sleepChecked = true;
            return roll(speech.sleep()) ? say(Kind.SLEEP, lines.sleep(), group) : null;
        }
        if (asked) return null;
        asked = true;
        return roll(speech.question()) ? say(Kind.QUESTION, lines.questions(), group) : null;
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
