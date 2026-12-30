package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.RotationSegment;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

/** A permanent, shared sign exactly one block past the foot. No fallback to stale bed memory. */
final class BedSign {
    private static final String NO_BED = "Set your spawn at an intact bed in this dimension and load both halves.";
    private static final String BLOCKED = "The foot of the bed needs a free space over solid ground.";

    static boolean hasSource(ServerPlayer player) {
        var spawn = player.getRespawnConfig();
        return spawn != null && !spawn.forced() && !SignHistory.of(player).messages(player.getUUID()).isEmpty();
    }

    static boolean request(EventRun run) {
        var player = run.player;
        var messages = SignHistory.of(player).messages(player.getUUID());
        if (messages.isEmpty()) return run.fail("Write a non-empty sign first.");
        var level = player.level();
        var spawn = player.getRespawnConfig();
        if (spawn == null || spawn.forced() || !spawn.respawnData().dimension().equals(level.dimension()))
            return run.fail(NO_BED);
        var pos = spawn.respawnData().pos();
        if (!loaded(level, pos)) return run.fail(NO_BED);
        var bed = level.getBlockState(pos);
        if (!(bed.getBlock() instanceof AbstractBedBlock)) return run.fail(NO_BED);
        var facing = bed.getValue(HORIZONTAL_FACING);
        boolean head = bed.getValue(BED_PART) == BedPart.HEAD;
        var other = pos.relative(head ? facing.getOpposite() : facing);
        if (!loaded(level, other)) return run.fail(NO_BED);
        var half = level.getBlockState(other);
        if (!half.is(bed.getBlock()) || half.getValue(HORIZONTAL_FACING) != facing
                || half.getValue(BED_PART) == bed.getValue(BED_PART)) return run.fail(NO_BED);

        var target = (head ? other : pos).relative(facing.getOpposite());
        var floor = target.below();
        var state = Blocks.OAK_SIGN.defaultBlockState()
                .setValue(StandingSignBlock.ROTATION, RotationSegment.convertToSegment(facing));
        if (!loaded(level, target) || !loaded(level, floor) || !level.isEmptyBlock(target)
                || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                || !state.canSurvive(level, target) || TravelSafety.occupied(level, target, target))
            return run.fail(BLOCKED);
        var text = messages.get(run.random.nextInt(messages.size())).text();
        if (!level.setBlock(target, state, Placement.FLAGS)
                || !(level.getBlockEntity(target) instanceof SignBlockEntity sign)) return run.fail(BLOCKED);
        sign.setText(text, SignTextSlot.FRONT);
        return run.success("Placed a sign at the foot of the bed.");
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos) && level.isLoaded(pos);
    }
}
