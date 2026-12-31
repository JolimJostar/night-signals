package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** Conservative full-block standing space, used without generating or modifying terrain. */
final class SafeFooting {
    static boolean clear(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos.below()) || !level.isInWorldBounds(pos.above())
                || !level.getWorldBorder().isWithinBounds(pos) || !level.isLoaded(pos)
                || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) return false;
        var floor = level.getBlockState(pos.below());
        return floor.isCollisionShapeFullBlock(level, pos.below()) && floor.getFluidState().isEmpty()
                && !floor.is(Blocks.MAGMA_BLOCK) && !floor.is(Blocks.CACTUS);
    }
}
