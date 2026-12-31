package com.mars.serversidehorror;

import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

final class DoorAccess {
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
        return world.getBlockState(pos) == lower && world.getBlockState(pos.above()) == upper(lower);
    }

    private static BlockState upper(BlockState lower) {
        return lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
    }

    /** Both live edits and chunk-unload edits must respect changes made inside a block callback. */
    static boolean open(BlockGetter world, BlockPos pos, BlockState closed, BiConsumer<BlockPos, BlockState> write) {
        if (!eligible(closed) || !intact(world, pos, closed)) return false;
        var open = closed.setValue(DoorBlock.OPEN, true);
        write.accept(pos, open);
        if (world.getBlockState(pos) != open) return false;
        var above = pos.above();
        if (world.getBlockState(above) == upper(closed)) write.accept(above, upper(open));
        if (intact(world, pos, open)) return true;
        // Undo just the property change if the upper write was refused and our exact lower half remains.
        if (world.getBlockState(pos) == open && world.getBlockState(above) == upper(closed)) write.accept(pos, closed);
        return false;
    }
}
