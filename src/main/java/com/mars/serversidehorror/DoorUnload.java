package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.EventId.DOOR_UNLOAD;

/** The outgoing chunk is saved right after setLoaded(false). Never load a neighbor here. */
public final class DoorUnload {
    public static void unloading(LevelChunk chunk) {
        if (!(chunk.getLevel() instanceof ServerLevel world)
                || !EventPolicy.natural(DOOR_UNLOAD, world) || !chanceOneIn(DOOR_UNLOAD.rule().oneIn())) return;
        var materials = DOOR_UNLOAD.options(Tuning.Unload.class).materials();
        class Pick {
            BlockPos pos;
            BlockState state;
            int count;
            void consider(BlockPos at, BlockState lower) {
                if (!DoorAccess.allowed(lower, materials)) return;
                if (DoorAccess.intact(chunk, at, lower) && worldRandom.nextInt(++count) == 0) {
                    pos = at.immutable();
                    state = lower;
                }
            }
        }
        var pick = new Pick();
        chunk.findBlocks(DoorAccess::eligible, pick::consider);
        if (pick.pos == null) return;
        var open = pick.state.setValue(DoorBlock.OPEN, true);
        chunk.setBlockState(pick.pos, open, Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        chunk.setBlockState(pick.pos.above(), open.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER),
                Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
    }
}
