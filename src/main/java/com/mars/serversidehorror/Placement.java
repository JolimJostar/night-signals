package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

/** Common preconditions and update flags for additions to existing worlds. */
final class Placement {
    // Do not propagate shape changes to adjacent blocks or trigger observers during placement.
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;

    static boolean inBounds(ServerLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos);
    }

    static boolean loaded(ServerLevel level, BlockPos pos) {
        return inBounds(level, pos) && level.isLoaded(pos);
    }
}
