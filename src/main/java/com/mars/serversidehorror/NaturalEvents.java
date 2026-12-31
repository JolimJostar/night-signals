package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventCause.NATURAL;
import static com.mars.serversidehorror.EventId.*;

/** Trigger adapters. A roll is never a start, and manual requests never consume a roll. */
public final class NaturalEvents {
    /** Rebuild only when the immutable settings snapshot or world grace changes. */
    static final class Plan {
        private final Settings settings;
        private final boolean graceOver;
        private final EventId[] ticks, joins;

        Plan(Settings settings, String dimension, boolean graceOver) {
            this.settings = settings;
            this.graceOver = graceOver;
            long time = graceOver ? Long.MAX_VALUE : Long.MIN_VALUE;
            var eligible = ALL.stream().filter(id -> id.trigger == Trigger.TICK || id.trigger == Trigger.JOIN).filter(id ->
                    EventPolicy.blocked(settings, id, NATURAL, dimension, time) == null).toList();
            ticks = eligible.stream().filter(id -> id.trigger == Trigger.TICK).toArray(EventId[]::new);
            joins = eligible.stream().filter(id -> id.trigger == Trigger.JOIN).toArray(EventId[]::new);
        }

        boolean matches(Settings current, boolean grace) { return settings == current && graceOver == grace; }
    }

    public static void tick(ServerPlayer player) { EventRuntime.of(player).tick(); }
    public static void join(ServerPlayer player, boolean ordinary) {
        boolean away = PlayerMemory.consumeAbsence(player, System.currentTimeMillis());
        if (ordinary && player.level() == player.level().getServer().overworld())
            roll(EventRuntime.of(player), Trigger.JOIN, away);
    }

    private record Choice(EventId id, int weight) {}
    private static final Choice[] MAZE = {
        new Choice(MIMIC,23), new Choice(STARER,18), new Choice(MINING,18), new Choice(STEPS,15),
        new Choice(PASSING,12), new Choice(SPRINT,7), new Choice(WATCHER,4),
        new Choice(JUMPSCARE,3)
    };

    static void maze(EventRuntime runtime, MazeClock clock) {
        // Rejections or expired terrain searches get a short retry, never a second full interval.
        clock.due = 100;
        var choices = new java.util.ArrayList<Choice>();
        for (var c : MAZE) if (runtime.blocked(c.id,NATURAL) == null) choices.add(c);
        if (choices.size() > 1) choices.removeIf(c -> c.id == clock.previous);
        int sum = choices.stream().mapToInt(Choice::weight).sum();
        if (sum == 0) return;
        int roll = runtime.random().nextInt(sum);
        for (var choice : choices) if ((roll -= choice.weight) < 0) {
            runtime.request(choice.id,NATURAL);
            return;
        }
    }

    static boolean lowHealth(EventRuntime runtime) {
        var rule = MIMIC_DEATH.rule();
        return rule.enabled() && rule.natural() && Settings.current().natural
                && MimicDeath.readyToRoll(runtime.player, (Tuning.LowHealth)rule.tuning())
                && runtime.blocked(MIMIC_DEATH, NATURAL) == null
                && CommonClass.chanceOneIn(runtime.random(), rule.oneIn())
                && runtime.request(MIMIC_DEATH, NATURAL).started();
    }

    public static void clock(net.minecraft.server.level.ServerLevel overworld) {
        if (!NightClock.tick(overworld)) return;
        // One physical clock change, one reaction per eligible viewer.
        for (var player : overworld.getServer().getPlayerList().getPlayers())
            if (EventPolicy.eligible(player)) EventRuntime.of(player).request(EventCatalog.NIGHT_REACTION, NATURAL);
    }

    static void roll(EventRuntime runtime, Trigger trigger) { roll(runtime, trigger, false); }

    private static void roll(EventRuntime runtime, Trigger trigger, boolean away) {
        var settings = Settings.current();
        if (!settings.enabled || !settings.natural || !EventPolicy.eligible(runtime.player)) return;
        var plan = runtime.plan(settings);
        if (trigger == Trigger.JOIN) {
            // Travel is bound to this login. Never replay a teleport minutes later.
            for (var id : plan.joins) {
                if (id.requiresAbsence() && !away) continue;
                if (runtime.conflicts(id, NATURAL) == null
                        && CommonClass.chanceOneIn(runtime.random(), settings.rule(id).oneIn())
                        && runtime.request(id, NATURAL).accepted()) return;
            }
            return;
        }
        // Finish every eligible roll, even when another event won on this very tick.
        for (var id : plan.ticks) {
            if (!runtime.graceQueue.contains(id) && !runtime.coolingDown(id)
                    && CommonClass.chanceOneIn(runtime.random(), settings.rule(id).oneIn()))
                runtime.graceQueue.add(id);
        }
    }
}
