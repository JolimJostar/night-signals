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
        private final EventId[] ticks, joins, wakes;

        Plan(Settings settings, String dimension, boolean graceOver) {
            this.settings = settings;
            this.graceOver = graceOver;
            long time = graceOver ? Long.MAX_VALUE : Long.MIN_VALUE;
            var eligible = ALL.stream().filter(id -> id.trigger == Trigger.TICK || id.trigger == Trigger.JOIN
                    || id.trigger == Trigger.WAKE).filter(id ->
                    EventPolicy.blocked(settings, id, NATURAL, dimension, time) == null).toList();
            ticks = eligible.stream().filter(id -> id.trigger == Trigger.TICK).toArray(EventId[]::new);
            joins = eligible.stream().filter(id -> id.trigger == Trigger.JOIN).toArray(EventId[]::new);
            wakes = eligible.stream().filter(id -> id.trigger == Trigger.WAKE).toArray(EventId[]::new);
        }

        boolean matches(Settings current, boolean grace) { return settings == current && graceOver == grace; }
    }

    public static void tick(ServerPlayer player) { EventRuntime.of(player).tick(); }
    public static void join(ServerPlayer player) { roll(EventRuntime.of(player), Trigger.JOIN); }
    public static void wake(ServerPlayer player) { roll(EventRuntime.of(player), Trigger.WAKE); }

    static boolean lowHealth(EventRuntime runtime) {
        var rule = MIMIC_DEATH.rule();
        return rule.enabled() && rule.natural() && Settings.current().natural
                && MimicDeath.crossed(runtime.player, (Tuning.LowHealth)rule.tuning())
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

    static void roll(EventRuntime runtime, Trigger trigger) {
        var settings = Settings.current();
        if (!settings.enabled || !settings.natural || !EventPolicy.eligible(runtime.player)) return;
        boolean collecting = !runtime.pacing.available();
        if (collecting && trigger != Trigger.TICK) return;
        var plan = runtime.plan(settings);
        var events = switch (trigger) {
            case TICK -> plan.ticks;
            case JOIN -> plan.joins;
            case WAKE -> plan.wakes;
            default -> throw new IllegalArgumentException("Not a player roll " + trigger);
        };
        for (var id : events) {
            if (collecting) {
                // Admission and terrain are checked on delivery. This plan already excludes world grace.
                if (!runtime.graceQueue.contains(id) && !runtime.coolingDown(id) && !runtime.queued(id)
                        && CommonClass.chanceOneIn(runtime.random(), settings.rule(id).oneIn())
                        && EventCatalog.canCollect(id, runtime.player))
                    runtime.graceQueue.add(id);
                continue;
            }
            if (runtime.conflicts(id, NATURAL) != null || !CommonClass.chanceOneIn(runtime.random(), settings.rule(id).oneIn())) continue;
            var attempt = runtime.request(id, NATURAL);
            if (attempt.started() || attempt.queued() && id.reservesRoll()) return;
        }
    }
}
