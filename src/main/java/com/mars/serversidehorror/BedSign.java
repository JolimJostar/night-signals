package com.mars.serversidehorror;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.properties.RotationSegment;

/** A permanent, shared sign exactly one block past the foot. No fallback to stale bed memory. */
final class BedSign {
    private static final String NO_BED = "Set your spawn at an intact bed in this dimension and load both halves.";
    private static final String BLOCKED = "The foot of the bed needs a free space over solid ground.";

    static boolean request(EventRun run) {
        var player = run.player;
        var messages = SignHistory.of(player).messages(player.getUUID());
        if (messages.isEmpty()) return run.fail("Write a non-empty sign first.");
        var level = player.level();
        var bed = RespawnBed.loaded(level, RespawnBed.position(player, level));
        if (bed == null) return run.fail(NO_BED);
        var target = bed.foot().relative(bed.facing().getOpposite());
        var floor = target.below();
        var state = Blocks.OAK_SIGN.defaultBlockState()
                .setValue(StandingSignBlock.ROTATION, RotationSegment.convertToSegment(bed.facing()));
        if (!Placement.loaded(level, target) || !Placement.loaded(level, floor) || !level.isEmptyBlock(target)
                || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                || !state.canSurvive(level, target) || TravelSafety.occupied(level, target, target))
            return run.fail(BLOCKED);
        var text = messages.get(run.random.nextInt(messages.size())).text();
        if (!level.setBlock(target, state, Placement.FLAGS)
                || !(level.getBlockEntity(target) instanceof SignBlockEntity sign)) return run.fail(BLOCKED);
        sign.setText(text, SignTextSlot.FRONT);
        return run.success("Placed a sign at the foot of the bed.");
    }
}
