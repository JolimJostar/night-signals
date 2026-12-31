package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

/** A visual lid only. No menus, container operations, loot generation or redstone updates. */
record ChestView(BlockPos pos, BlockPos other) {
    private static boolean idle(ServerLevel level, BlockPos at) {
        return level.isLoaded(at) && level.getBlockState(at).is(Blocks.CHEST)
                && level.getBlockEntity(at) instanceof ChestBlockEntity
                && ChestBlockEntity.getOpenCount(level, at) == 0 && !ChestBlock.isChestBlockedAt(level, at);
    }

    static ChestView find(ServerLevel level, BlockPos pos) {
        if (!idle(level, pos)) return null;
        var state = level.getBlockState(pos);
        var other = state.getValue(ChestBlock.TYPE) == ChestType.SINGLE ? null : ChestBlock.getConnectedBlockPos(pos, state);
        if (other != null && (!idle(level, other)
                || level.getBlockState(other).getValue(ChestBlock.TYPE) == ChestType.SINGLE
                || !ChestBlock.getConnectedBlockPos(other, level.getBlockState(other)).equals(pos))) return null;
        return new ChestView(pos.immutable(), other);
    }

    void show(ServerPlayer viewer, boolean open, boolean sound) {
        if (open) {
            PrivateBlocks.lid(viewer, pos, 1);
            if (other != null) PrivateBlocks.lid(viewer, other, 1);
        } else {
            PrivateBlocks.restoreLid(viewer, pos);
            if (other != null) PrivateBlocks.restoreLid(viewer, other);
        }
        if (sound) {
            var block = (ChestBlock) Blocks.CHEST;
            PrivateSound.sound(viewer, pos, open ? block.getOpenChestSound() : block.getCloseChestSound(),
                    SoundSource.BLOCKS, 0.5f, 1f);
        }
    }
}
