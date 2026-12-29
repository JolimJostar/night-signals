package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

final class BedrockPlatform {
    static boolean request(EventRun run) {
        var player = run.player;
        if (!TravelSafety.ready(player)) return run.fail("Stand up and dismount before travelling.");
        var level = player.level();
        if (level != level.getServer().overworld()) return run.fail("Run this in the Overworld.");
        var pos = new BlockPos(player.getBlockX(), run.id.options(Tuning.Bedrock.class).platformY(), player.getBlockZ());
        if (!level.isInWorldBounds(pos) || !level.isLoaded(pos) || TravelSafety.occupied(level, pos, pos.above(2))
                || !level.getWorldBorder().isWithinBounds(pos)
                || !level.isEmptyBlock(pos.above()) || !level.isEmptyBlock(pos.above(2)))
            return run.fail("Platform landing blocked.");
        if (!level.getBlockState(pos).is(Blocks.BEDROCK) && (!level.isEmptyBlock(pos)
                || !CommonClass.loadedArea(level, pos.getX() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getZ() + 1)
                || !level.isEmptyBlock(pos.below()) || !level.isEmptyBlock(pos.north()) || !level.isEmptyBlock(pos.south())
                || !level.isEmptyBlock(pos.west()) || !level.isEmptyBlock(pos.east())
                || !level.setBlock(pos, Blocks.BEDROCK.defaultBlockState(), Placement.FLAGS)))
            return run.fail("Platform space occupied.");
        return ManualTravel.land(run, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
    }
}
