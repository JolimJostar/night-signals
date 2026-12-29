package com.mars.serversidehorror;

import java.util.List;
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
        return world.getBlockState(pos) == lower &&
                world.getBlockState(pos.above()) == lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
    }
}
