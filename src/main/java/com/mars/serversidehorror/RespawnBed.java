package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** A live pair of matching bed halves. A remembered position alone cannot establish this. */
record RespawnBed(BlockPos head, BlockPos foot, Direction facing) {
    static BlockPos position(ServerPlayer player, ServerLevel level) {
        var spawn = player.getRespawnConfig();
        if (spawn == null || spawn.forced() || !spawn.respawnData().dimension().equals(level.dimension())) return null;
        return spawn.respawnData().pos();
    }

    /** Only explicit travel may load the source. Recheck both halves after the last chunk load. */
    static RespawnBed withSurroundings(ServerLevel level, BlockPos pos, int radius) {
        var low = pos.offset(-radius, 0, -radius);
        var high = pos.offset(radius, 0, radius);
        if (!Placement.inBounds(level, low) || !Placement.inBounds(level, high)) return null;
        var center = level.getChunkAt(pos);
        if (!(center.getBlockState(pos).getBlock() instanceof AbstractBedBlock)) return null;
        for (int x = low.getX() >> 4; x <= high.getX() >> 4; x++)
            for (int z = low.getZ() >> 4; z <= high.getZ() >> 4; z++)
                if (x != center.getPos().x() || z != center.getPos().z()) level.getChunk(x, z);
        return loaded(level, pos);
    }

    static RespawnBed loaded(ServerLevel level, BlockPos pos) {
        if (pos == null || !Placement.loaded(level, pos)) return null;
        var bed = level.getBlockState(pos);
        if (!(bed.getBlock() instanceof AbstractBedBlock)) return null;
        var facing = bed.getValue(HORIZONTAL_FACING);
        boolean head = bed.getValue(BED_PART) == BedPart.HEAD;
        var other = pos.relative(head ? facing.getOpposite() : facing);
        if (!Placement.loaded(level, other)) return null;
        var half = level.getBlockState(other);
        if (!half.is(bed.getBlock()) || half.getValue(HORIZONTAL_FACING) != facing
                || half.getValue(BED_PART) == bed.getValue(BED_PART)) return null;
        return head ? new RespawnBed(pos, other, facing) : new RespawnBed(other, pos, facing);
    }
}
