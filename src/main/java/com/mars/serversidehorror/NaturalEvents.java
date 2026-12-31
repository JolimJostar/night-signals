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
