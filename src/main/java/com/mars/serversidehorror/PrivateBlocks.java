package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Stateless, viewer-only animations. Restoration always reads the current world. */
final class PrivateBlocks {
    static void lid(ServerPlayer owner, BlockPos pos, int count) {
        owner.connection.send(new ClientboundBlockEventPacket(pos, Blocks.CHEST, ChestBlock.EVENT_SET_OPEN_COUNT, count));
    }

    static void restoreLid(ServerPlayer owner, BlockPos pos) {
        var level = owner.level();
        if (level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.CHEST))
            lid(owner, pos, ChestBlockEntity.getOpenCount(level, pos));
    }

    static void door(ServerPlayer owner, BlockPos pos, BlockState lower, float volume) {
        owner.connection.send(new ClientboundBlockUpdatePacket(pos, lower));
        owner.connection.send(new ClientboundBlockUpdatePacket(pos.above(),
                lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)));
        var type = ((DoorBlock)lower.getBlock()).type();
        PrivateSound.sound(owner, pos, lower.getValue(DoorBlock.OPEN) ? type.doorOpen() : type.doorClose(),
                SoundSource.BLOCKS, volume, 1f);
    }

    static void restoreDoor(ServerPlayer owner, BlockPos pos) {
        if (!owner.level().isLoaded(pos)) return;
        owner.connection.send(new ClientboundBlockUpdatePacket(owner.level(), pos));
        owner.connection.send(new ClientboundBlockUpdatePacket(owner.level(), pos.above()));
    }
}
