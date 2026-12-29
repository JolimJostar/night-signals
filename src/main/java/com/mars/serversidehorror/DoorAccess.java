package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

final class DoorAccess {
    static final int HOME_RANGE = 20;

    record Entrance(BlockPos door, Direction outward, BlockState lower) {
        boolean open() { return lower.getValue(DoorBlock.OPEN); }
        boolean beside(BlockPos at) {
            // On the outside landing, beside the path through the doorway.
            var landing = door.relative(outward);
            return at.equals(landing.relative(outward.getClockWise()))
                    || at.equals(landing.relative(outward.getCounterClockWise()));
        }
    }

    record House(BlockPos spawn, Set<BlockPos> rooms, List<Entrance> entrances) {}

    /** An old bed, a forced spawn and the world spawn do not identify a current home. */
    static BlockPos personalSpawn(ServerPlayer player) {
        if (!Settings.current().privacy.rememberLocations()) return null;
        var config = player.getRespawnConfig();
        if (config == null || config.forced()) return null;
        var level = player.level();
        var point = config.respawnData();
        var pos = point.pos();
        if (!point.dimension().equals(level.dimension()) || !level.isLoaded(pos)) return null;
        var state = level.getBlockState(pos);
        if (state.is(BlockTags.BEDS)) return pos;
        return state.getBlock() instanceof RespawnAnchorBlock && state.getValue(RespawnAnchorBlock.CHARGE) > 0
                && RespawnAnchorBlock.canSetSpawn(level, pos) ? pos : null;
    }

    /** Bounded same-floor flood from the viewer's spawn. Only traverse sheltered walkable cells.
     * No chunk references survive the scan. Real door actions never run from this query. */
    static House house(ServerPlayer viewer, ScanBudget budget) {
        var spawn = personalSpawn(viewer);
        var level = viewer.level();
        if (spawn == null || !sheltered(level, spawn)) return null;
        var pending = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var rooms = new HashSet<BlockPos>();
        var entrances = new ArrayList<Entrance>();
        visited.add(spawn);
        pending.add(spawn);
        while (!pending.isEmpty()) {
            var from = pending.removeFirst();
            for (var dir : Direction.Plane.HORIZONTAL) {
                var at = from.relative(dir);
                if (at.distSqr(spawn) > HOME_RANGE * HOME_RANGE || visited.contains(at)) continue;
                if (!budget.take()) return null;
                if (!level.isLoaded(at) || !level.getWorldBorder().isWithinBounds(at)) continue;
                var state = level.getBlockState(at);
                if (state.getBlock() instanceof DoorBlock door) {
                    // Don't approach a door from its hinge or through a wall.
                    if (state.getValue(DoorBlock.FACING).getAxis() != dir.getAxis()
                            || !door.type().canOpenByHand() || state.getValue(DoorBlock.POWERED)
                            || state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER
                            || !intact(level, at, state) || !sheltered(level, at)) continue;
                    visited.add(at);
                    var beyond = at.relative(dir);
                    if (!walkable(level, beyond)) continue;
                    if (!sheltered(level, beyond)) {
                        if (framed(level, at, dir)) entrances.add(new Entrance(at, dir, state));
                        continue;
                    }
                    // A door between two rooms can be crossed but isn't a front door.
                    at = beyond;
                    if (at.distSqr(spawn) > HOME_RANGE * HOME_RANGE || visited.contains(at)) continue;
                }
                visited.add(at);
                if (!walkable(level, at) || !sheltered(level, at)) continue;
                rooms.add(at);
                pending.addLast(at);
            }
        }
        return entrances.isEmpty() ? null : new House(spawn, Set.copyOf(rooms), List.copyOf(entrances));
    }

    private static boolean framed(ServerLevel level, BlockPos door, Direction outward) {
        // A bare door under a tree isn't an entrance. Allow a second leaf in a double doorway.
        for (var side : List.of(outward.getClockWise(), outward.getCounterClockWise())) {
            var jamb = door.relative(side);
            if (!level.isLoaded(jamb)) return false;
            var block = level.getBlockState(jamb);
            if (block.getBlock() instanceof DoorBlock && block.getValue(DoorBlock.FACING).getAxis() == outward.getAxis()
                    && block.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER && intact(level, jamb, block)) {
                jamb = jamb.relative(side);
                if (!level.isLoaded(jamb)) return false;
                block = level.getBlockState(jamb);
            }
            if (block.getCollisionShape(level, jamb).isEmpty()) return false;
        }
        return true;
    }

    private static boolean walkable(ServerLevel level, BlockPos at) {
        if (!level.isLoaded(at) || !level.getWorldBorder().isWithinBounds(at)) return false;
        var floor = at.below();
        return level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                && level.getFluidState(at).isEmpty() && level.getFluidState(at.above()).isEmpty()
                && level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
    }

    private static boolean sheltered(ServerLevel level, BlockPos pos) {
        for (int y = 2; y <= 8; y++)
            if (level.getBlockState(pos.above(y)).isSolidRender()) return true;
        return false;
    }

    static boolean allowed(BlockState state, List<String> materials) {
        return materials.isEmpty() || materials.contains(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }

    static boolean eligible(BlockState state) {
        return state.getBlock() instanceof DoorBlock block && block.type().canOpenByHand()
                && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                && !state.getValue(DoorBlock.OPEN) && !state.getValue(DoorBlock.POWERED);
    }

    static boolean intact(BlockGetter world, BlockPos pos, BlockState lower) {
        return world.getBlockState(pos) == lower &&
                world.getBlockState(pos.above()) == lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
    }
}
