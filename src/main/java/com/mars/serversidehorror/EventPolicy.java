package com.mars.serversidehorror;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventId.*;

/** A single policy for hooks, commands, delayed work and the fixed follow-up director. */
final class EventPolicy {
    static final String RETIRED = "Removed to protect player builds.";

    static String blocked(ServerPlayer player, EventId id, EventCause cause) {
        var session = PlayerEvents.find(player);
        if (session != null) return session.runtime.blocked(id, cause);
        var reason = blocked(id, cause, player.level());
        return reason == null && id == STUCK_DOOR && !cause.manual() && doorCooldown(player)
                ? "Door cooldown active." : reason;
    }

    static boolean doorCooldown(ServerPlayer player) {
        var world = player.level().getServer().overworld();
        var saved = world.getDataStorage().get(SavedDataHorror.TYPE);
        return saved != null && saved.doorReadyAt(player.getUUID()) > world.getGameTime();
    }

    static String blocked(EventId id, EventCause cause, ServerLevel level) {
        return blocked(Settings.current(), id, cause, level.dimension().identifier().toString(), level.getGameTime());
    }

    static String blocked(Settings settings, EventId id, EventCause cause, String dimension, long gameTime) {
        if (id.retired()) return RETIRED;
        if (!settings.enabled) return "Night Signals is disabled.";
        if (!settings.family(id.family)) return "Event family disabled.";
        var rule = settings.rule(id);
        if (!rule.enabled()) return "Event disabled.";
        if (!id.supports(cause)) return "Unsupported trigger.";
        if (!rule.in(dimension)) return "Dimension excluded.";
        var caps = settings.capabilities;
        if (id.chain() && !caps.visitorMessages()) return "Visitor messages disabled.";
        if (id.edits() && !caps.worldEdits()) return "World edits disabled.";
        if (id.family == Family.HAZARDS && !caps.hazards()) return "Hazards disabled.";
        if (id.travels() && !caps.travel()) return "Travel disabled.";
        if (id.scope == Scope.CLOCK && !caps.sharedTime()) return "Shared time disabled.";
        if (id.scope == Scope.WORLDGEN && !caps.structures()) return "Structures disabled.";
        if (!caps.privateSounds() && (id.family == Family.SOUNDS || id.family == Family.MOVEMENT))
            return "Private sounds disabled.";
        if (cause.manual()) {
            if (cause == EventCause.PREVIEW) {
                var preview = settings.rule(PREVIEW);
                if (!settings.family(PREVIEW.family) || !preview.enabled() || !preview.manual()
                        || !preview.in(dimension)) return "Preview disabled.";
            }
            if (!settings.manual || !rule.manual()) return "Manual triggers disabled.";
            if (cause == EventCause.OPERATOR) {
                if (!settings.legacyCommands) return "Legacy commands disabled.";
                if (!rule.operatorCommand()) return "Operator trigger disabled.";
            } else if (!rule.selfCommand()) return "Self trigger disabled.";
        } else {
            if (!settings.natural) return "Automatic events disabled.";
            if (!settings.naturalDimensions.allows(dimension)) return "Automatic events excluded here.";
            if (cause == EventCause.FOLLOW_UP) {
                if (!settings.escalation.enabled() || !rule.followUp()) return "Follow-ups disabled.";
                if (rule.followUpWeight() == 0) return "Follow-up weight is zero.";
            } else if (!rule.natural()) return "Natural trigger disabled.";
            else if (id.oneIn > 0 && rule.oneIn() == 0) return "Natural chance is zero.";
            if (rule.worldGrace() && !settings.graceOver(gameTime)) return "World grace is active.";
        }
        return rule.tuning().unavailable(caps);
    }

    static boolean natural(EventId id, ServerLevel level) {
        return blocked(id, EventCause.NATURAL, level) == null;
    }
}
