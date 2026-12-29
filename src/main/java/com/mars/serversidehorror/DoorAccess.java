package com.mars.serversidehorror;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

final class DoorAccess {
    static final int HOME_RANGE = 20;

    record Entrance(BlockPos bed, BlockPos door, BlockState lower) {
        boolean open() { return lower.getValue(DoorBlock.OPEN); }

        boolean beside(BlockPos at) {
            // Prefer the side opposite the bed. Facing breaks a tie when the bed is in the doorway plane.
            var outward = lower.getValue(DoorBlock.FACING);
            if (door.relative(outward).distSqr(bed) < door.relative(outward.getOpposite()).distSqr(bed))
                outward = outward.getOpposite();
            var landing = door.relative(outward);
            return at.equals(landing.relative(outward.getClockWise()))
                    || at.equals(landing.relative(outward.getCounterClockWise()));
        }

        boolean current(ServerPlayer player) {
            return bed.equals(respawnBed(player)) && player.level().isLoaded(door) && intact(player.level(), door, lower);
        }
    }

    static BlockPos respawnBed(ServerPlayer player) {
        if (!Settings.current().privacy.rememberLocations()) return null;
        var config = player.getRespawnConfig();
        if (config == null || config.forced()) return null;
        var level = player.level();
        var point = config.respawnData();
        var pos = point.pos();
        return point.dimension().equals(level.dimension()) && level.isLoaded(pos)
                && level.getBlockState(pos).is(BlockTags.BEDS) ? pos : null;
    }

    /** Rank all intact doors by distance to the bed before checking the message or viewer range. */
    static final class Nearest {
        final BlockPos bed;
        final BlockSearch blocks;
        private final ServerLevel level;
        private Entrance best;

        Nearest(ServerLevel level, BlockPos bed) {
            this.level = level;
            this.bed = bed;
            blocks = new BlockSearch(level, bed, HOME_RANGE, HOME_RANGE, state ->
                    state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER);
        }

        boolean advance(ScanBudget scans) {
            return blocks.advance(scans, (pos, state) -> {
                double distance = pos.distSqr(bed);
                if (distance > HOME_RANGE * HOME_RANGE) return true;
                if (best != null) {
                    double previous = best.door.distSqr(bed);
                    if (distance > previous || distance == previous && pos.compareTo(best.door) >= 0) return true;
                }
                if (intact(level, pos, state)) best = new Entrance(bed, pos.immutable(), state);
                return true;
            });
        }

        Entrance result(ServerPlayer player) {
            return best != null && best.current(player) ? best : null;
        }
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
