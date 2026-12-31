package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Checks used by destination searches and return commands. Never load chunks for a random placement. */
final class TravelSafety {
    static boolean ready(ServerPlayer player) {
        return player.isAlive() && !player.isSleeping() && !player.isPassenger() && !player.isVehicle();
    }

    static boolean occupied(ServerLevel level, BlockPos first, BlockPos last) {
        var area = new AABB(first.getX(), first.getY(), first.getZ(),
                last.getX() + 1, last.getY() + 1, last.getZ() + 1);
        for (var player : level.getServer().getPlayerList().getPlayers())
            if (player.level() == level && player.isAlive() && area.intersects(player.getBoundingBox())) return true;
        return false;
    }

    private static boolean inBounds(ServerLevel level, BlockPos pos) {
        return level.getWorldBorder().isWithinBounds(pos)
                && (!level.isOutsideBuildHeight(pos) || !level.isOutsideBuildHeight(pos.below()));
    }

    /** Recheck loaded origins at save time. Never generate or load a chunk from a save callback. */
    static boolean canSave(ServerLevel level, Vec3 target, boolean flying) {
        var pos = BlockPos.containing(target);
        return inBounds(level, pos) && (!level.isLoaded(pos) || clearAt(level, target, pos, flying));
    }

    /** Explicit travel can revisit an unloaded destination. Allow standing on the top build layer. */
    static boolean clear(ServerLevel level, Vec3 target, boolean flying) {
        var pos = BlockPos.containing(target);
        if (!inBounds(level, pos)) return false;
        level.getChunkAt(pos);
        return clearAt(level, target, pos, flying);
    }

    private static boolean clearAt(ServerLevel level, Vec3 target, BlockPos pos, boolean flying) {
        var bounds = new AABB(target.x - .3, target.y, target.z - .3, target.x + .3, target.y + 1.8, target.z + .3);
        return level.noCollision(bounds)
                && level.getFluidState(pos).isEmpty() && level.getFluidState(pos.above()).isEmpty()
                && (flying || !level.noCollision(bounds.move(0, -.1, 0)));
    }

    static void stopMotion(ServerPlayer player) {
        player.resetFallDistance();
        player.setDeltaMovement(Vec3.ZERO);
    }
}
