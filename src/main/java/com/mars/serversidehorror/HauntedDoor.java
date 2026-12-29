package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.EventId.DOOR_REOPEN;

/** One real re-opening after a close. A later interaction invalidates the remembered state. */
final class HauntedDoor extends SessionPart {
    static final SessionKey<HauntedDoor> KEY = new SessionKey<>(HauntedDoor::new);
    private final ServerPlayer owner;
    private final ServerLevel level;
    private BlockPos door;
    private BlockState closed;
    private EventRun run;
    private int delay;

    private HauntedDoor(ServerPlayer owner) {
        this.owner = owner;
        level = owner.level();
    }

    static void changed(ServerLevel level, BlockPos pos) {
        KEY.each(part -> {
            if (part.level == level && part.door != null && (part.door.equals(pos) || part.door.above().equals(pos)))
                part.cancel();
        });
    }

    static boolean request(EventRun run) {
        var player = run.player;
        int range = run.id.options(Tuning.Reopen.class).range();
        var eye = player.getEyePosition();
        var hit = player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(range + 1)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || !remember(run, hit.getBlockPos()))
            return run.fail(Text.pick("Aim at a closed, unpowered hand-operated door within " + range + " blocks.",
                    "Наведите прицел на закрытую дверь с ручным открыванием без сигнала редстоуна в пределах " + range + " блоков."));
        return run.success("The real door will open if you stay nearby.");
    }

    private static boolean ready(ServerPlayer player) {
        return !player.isSpectator() && !player.isSleeping() && player.isAlive();
    }

    static boolean remember(EventRun run, BlockPos at) {
        var player = run.player;
        var level = player.level();
        if (!level.isLoaded(at)) return false;
        var state = level.getBlockState(at);
        if (!(state.getBlock() instanceof DoorBlock)) return false;
        var pos = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? at.below() : at.immutable();
        var lower = level.getBlockState(pos);
        var options = run.id.options(Tuning.Reopen.class);
        if (!DoorAccess.allowed(lower, options.materials())) return false;
        var part = KEY.of(player);
        if (!DoorAccess.eligible(lower) || !DoorAccess.intact(level, pos, lower) || !part.near(pos)) return false;
        if (!run.manual() && (!ready(player) || !chanceOneIn(run.random, run.id.rule().oneIn()))) return false;
        part.cancel();
        part.door = pos;
        part.closed = lower;
        part.delay = run.manual() ? options.manualDelayTicks() : options.delay().roll(run.random::nextInt);
        part.run = run;
        return run.queue();
    }

    private void cancel() {
        if (run != null) run.cancel("Door no longer eligible.");
        run = null;
        door = null;
    }

    private boolean near(BlockPos pos) {
        int range = DOOR_REOPEN.options(Tuning.Reopen.class).range();
        return owner.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) <= range * range;
    }

    @Override void tick() {
        if (run == null) return;
        if (!run.valid() || !near(door) || !level.isLoaded(door) || !DoorAccess.intact(level, door, closed)
                || (!run.manual() && !ready(owner))) {
            cancel();
            return;
        }
        if (--delay > 0) return;
        var pos = door;
        var request = run;
        // Both halves still match the recorded door. Avoid observer pulses and sculk vibrations.
        door = null;
        run = null;
        var block = (DoorBlock)closed.getBlock();
        var open = closed.setValue(DoorBlock.OPEN, true);
        level.setBlock(pos, open, Placement.FLAGS);
        level.setBlock(pos.above(), open.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Placement.FLAGS);
        if (!DoorAccess.intact(level, pos, open)) {
            request.cancel("Door did not open.");
            return;
        }
        var sound = block.type().doorOpen();
        level.playSound(null, pos, sound, SoundSource.BLOCKS, 1f, 0.9f + request.random.nextFloat() * 0.1f);
        float range = sound.getRange(1f);
        if (owner.position().distanceToSqr(Vec3.atCenterOf(pos)) >= range * range)
            PrivateSound.sound(owner, pos, sound, SoundSource.BLOCKS,
                    DOOR_REOPEN.options(Tuning.Reopen.class).reminderVolume(), 1f);
        request.complete();
    }
}
