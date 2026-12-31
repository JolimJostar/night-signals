package com.mars.serversidehorror;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Overworld join hazards share a return service for manual tests. Returning is always allowed. */
final class ManualTravel {
    private static final Map<UUID, Vec3> returns = new HashMap<>();

    static void reset() { returns.clear(); }

    static boolean land(EventRun run, double x, double y, double z) {
        return land(run, x, y, z, run.player.getYRot(), run.player.getXRot());
    }

    static boolean land(EventRun run, double x, double y, double z, float yaw, float pitch) {
        var player = run.player;
        var origin = player.position();
        player.connection.teleport(x, y, z, yaw, pitch);
        if (run.manual()) returns.putIfAbsent(player.getUUID(), origin);
        TravelSafety.stopMotion(player);
        return run.success(run.manual() ? "Use /horror back before leaving the world to return." : "Travel complete.");
    }

    static String back(ServerPlayer player) {
        if (player.level() != player.level().getServer().overworld()) return "Run this in the Overworld.";
        var origin = returns.get(player.getUUID());
        if (origin == null) return "No return point in this session.";
        if (!TravelSafety.ready(player)) return "Stand up and dismount before travelling.";
        if (!TravelSafety.clear(player.level(), origin, player.getAbilities().flying)) return "Return point blocked.";
        player.connection.teleport(origin.x, origin.y, origin.z, player.getYRot(), player.getXRot());
        TravelSafety.stopMotion(player);
        returns.remove(player.getUUID());
        return null;
    }
}
