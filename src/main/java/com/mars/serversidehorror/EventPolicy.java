package com.mars.serversidehorror;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventId.*;

/** A single policy for hooks, commands, delayed work and Following Gaze. */
final class EventPolicy {

    static boolean maze(String dimension) {
        return dimension.startsWith(Constants.MOD_ID + ":vanilla_backrooms/level_");
    }

    static final String UNLISTED = "Player is outside the automatic event whitelist.";

    static boolean eligible(ServerPlayer player) {
        var names = Settings.current().eventWhitelist;
        return names.isEmpty() || names.contains(player.getGameProfile().name());
    }

    static String blocked(ServerPlayer player, EventId id, EventCause cause) {
        var session = PlayerEvents.find(player);
        if (session != null) return session.runtime.blocked(id, cause);
        if (!cause.manual() && !eligible(player)) return UNLISTED;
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
        if (!cause.manual() && !Settings.current().eventWhitelist.isEmpty()) {
            // Chunk unload has no attributable player. Midnight needs an eligible viewer in this world.
            if (id == DOOR_UNLOAD) return "Chunk unload has no triggering player.";
            if (id == LONG_NIGHT && level.getServer().getPlayerList().getPlayers().stream()
                    .noneMatch(p -> p.level() == level && p.isAlive() && !p.hasDisconnected() && eligible(p)))
                return "No whitelisted player in this world.";
        }
        return blocked(Settings.current(), id, cause, level.dimension().identifier().toString(), level.getGameTime());
    }

    static String blocked(Settings settings, EventId id, EventCause cause, String dimension, long gameTime) {
        boolean maze = maze(dimension);
        if (maze && (id.family == Family.HAZARDS || id.requiresAbsence() || id.scope == Scope.RELOCATE))
            return Text.pick("Unsafe encounter blocked in the Backrooms.", "Опасные события в Закулисье запрещены.");
        if (!settings.enabled) return "Night Signals is disabled.";
        if (!settings.family(id.family)) return "Event family disabled.";
        var rule = settings.rule(id);
        if (!rule.enabled()) return "Event disabled.";
        if (!id.supports(cause)) return "Unsupported trigger.";
        if (!rule.in(dimension)) return "Dimension excluded.";
        if ((id == STAGED_ATTACK || id == ARCHER) && dimension.equals("minecraft:the_end"))
            return Text.pick("Attacks are disabled in the End.", "Атаки в Энде отключены.");
        var caps = settings.capabilities;
        if (id == BED_SIGN && !settings.privacy.recordSigns()) return "Sign history disabled.";
        if (id.chain() && !caps.visitorMessages()) return "Visitor messages disabled.";
        if (id.edits() && !caps.worldEdits()) return "World edits disabled.";
        if (id.family == Family.HAZARDS && !caps.hazards()) return "Hazards disabled.";
        if (id.travels() && !caps.travel()) return "Travel disabled.";
        if (id.scope == Scope.CLOCK && !caps.sharedTime()) return "Shared time disabled.";
        if (!caps.privateSounds() && (id.family == Family.SOUNDS || id.family == Family.MOVEMENT))
            return "Private sounds disabled.";
        if (cause.manual()) {
            if (!settings.manual || !rule.manual()) return "Manual triggers disabled.";
        } else {
            if (!maze && settings.pacing.backroomsOnly() && id != BACKROOMS) return "Dimension excluded.";
            if (!settings.natural) return "Automatic events disabled.";
            if (!settings.naturalDimensions.allows(dimension)) return "Automatic events excluded here.";
            if (cause == EventCause.GAZE) {
                if (!settings.pacing.gazeWatcher()) return "Gaze watcher disabled.";
            } else {
                if (!rule.natural()) return "Natural trigger disabled.";
                if (id.oneIn > 0 && rule.oneIn() == 0) return "Natural chance is zero.";
            }
            if (!maze && rule.worldGrace() && !settings.graceOver(gameTime)) return "World grace is active.";
        }
        return rule.tuning().unavailable(caps);
    }

    static boolean natural(EventId id, ServerLevel level) {
        return blocked(id, EventCause.NATURAL, level) == null;
    }
}
