package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Independent site rules. Neither a search nor a sight test may load a chunk. */
final class DecorationSites {
    static final int MAX_RAYS = 5;

    static boolean supported(ServerLevel level, BlockPos pos) {
        var below = pos.below();
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos) && level.isLoaded(pos)
                && level.isEmptyBlock(pos) && level.getFluidState(pos).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    // Face the nearest usable approach. A player must be able to stand on that side to read.
    static int sign(ServerPlayer player, BlockPos pos) {
        var level = player.level();
        int rotation = -1;
        double best = Double.MAX_VALUE;
        for (var dir : Direction.Plane.HORIZONTAL) {
            var next = pos.relative(dir);
            double distance = next.distToCenterSqr(player.position());
            if (distance < best && supported(level, next) && level.isEmptyBlock(next.above())) {
                best = distance;
                rotation = facing(pos, Vec3.atCenterOf(next));
            }
        }
        return rotation;
    }

    // Heads fit on a narrow shelf. Leave at least one side open at face height.
    static boolean head(ServerLevel level, BlockPos pos) {
        for (var dir : Direction.Plane.HORIZONTAL) {
            var next = pos.relative(dir);
            if (level.isLoaded(next) && level.isEmptyBlock(next)) return true;
        }
        return false;
    }

    static boolean loaded(ServerPlayer player, BlockPos pos) {
        var from = player.blockPosition();
        return CommonClass.loadedArea(player.level(), from.getX(), from.getZ(), pos.getX(), pos.getZ());
    }

    // A 90 degree cone plus a margin for the outside edge of the board.
    static boolean outsideView(ServerPlayer player, BlockPos pos, boolean sign) {
        var offset = target(pos, sign).subtract(player.getEyePosition());
        double forward = player.getLookAngle().dot(offset);
        return forward + (sign ? .8 : .45) < Math.sqrt(offset.lengthSqr() * .5);
    }

    static boolean behind(ServerPlayer player, BlockPos pos) {
        var offset = Vec3.atCenterOf(pos).subtract(player.position()).multiply(1, 0, 1);
        return Vec3.directionFromRotation(0, player.getYRot()).dot(offset.normalize()) < -.5;
    }

    // A short, walkable L in the current travel direction. Reject sealed rooms and floors above/below.
    static boolean corner(ServerPlayer player, BlockPos pos) {
        var start = player.blockPosition();
        if (pos.getY() != start.getY()) return false;
        var dir = player.getDirection();
        int dx = pos.getX() - start.getX(), dz = pos.getZ() - start.getZ();
        int ahead = dx * dir.getStepX() + dz * dir.getStepZ();
        int side = dz * dir.getStepX() - dx * dir.getStepZ();
        if (ahead < 2 || ahead > 16 || Math.abs(side) < 2 || Math.abs(side) > 6) return false;
        var turn = side > 0 ? dir.getClockWise() : dir.getCounterClockWise();
        var step = start;
        for (int i = 1; i < ahead + Math.abs(side); i++) {
            step = step.relative(i <= ahead ? dir : turn);
            if (!supported(player.level(), step) || !player.level().isEmptyBlock(step.above())) return false;
        }
        return true;
    }

    static int facing(BlockPos pos, Vec3 viewer) {
        double yaw = Math.atan2(pos.getX() + .5 - viewer.x, viewer.z - pos.getZ() - .5);
        return Math.floorMod((int)Math.round(yaw * 8 / Math.PI), 16);
    }

    static Vec3 target(BlockPos pos, boolean sign) {
        return Vec3.atBottomCenterOf(pos).add(0, sign ? .80 : .25, 0);
    }

    // Check the board or skull, independent of camera direction. Partial cover is not disappearance.
    static boolean exposed(EventRun run, BlockPos pos, boolean sign, int rotation) {
        var eye = run.player.getEyePosition();
        var center = target(pos, sign);
        if (clear(run, eye, center)) return true;
        double angle = sign ? rotation * Math.PI / 8
                : Math.atan2(eye.x - center.x, eye.z - center.z) * -1;
        double width = sign ? .44 : .22;
        double x = Math.cos(angle) * width, z = Math.sin(angle) * width;
        for (int side = -1; side <= 1; side += 2)
            for (int height = -1; height <= 1; height += 2)
                if (clear(run, eye, center.add(side * x, .21 * height, side * z))) return true;
        return false;
    }

    private static boolean clear(EventRun run, Vec3 eye, Vec3 end) {
        run.scans.chargeRay();
        return run.player.level().clip(new ClipContext(eye, end, ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, run.player)).getType() == HitResult.Type.MISS;
    }
}
