package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Separate from the walk/sprint event. Keep a steady lag per walk and react independently to stops. */
final class MimicSteps {
    private record Echo(int due, BlockPos column) {}
    private final ServerPlayer player;
    private final ArrayDeque<Echo> pending = new ArrayDeque<>();
    private Vec3 last;
    private int age, duration, lag, stillTicks;
    private BlockPos lastStride;
    private double travel;

    MimicSteps(ServerPlayer player) { this.player = player; }
    boolean active() { return age < duration; }

    boolean start() {
        if (active() || Footsteps.busy(player)) return false;
        last = player.position();
        age = 0;
        duration = 900 + CommonClass.random.nextInt(301);
        resetWalk();
        return true;
    }

    private void resetWalk() {
        pending.clear();
        lastStride = null;
        stillTicks = 0;
        travel = 0;
    }

    void tick() {
        if (!active()) return;
        var pos = player.position();
        var delta = pos.subtract(last);
        last = pos;
        if (delta.lengthSqr() > 9) {
            pending.clear();
            age = duration;
            return;
        }
        boolean grounded = player.onGround() && !player.isPassenger() && !player.isInWater()
                && !player.isSteppingCarefully() && !player.isSpectator() && !player.getAbilities().flying;
        double distance = delta.horizontalDistance();
        if (grounded && distance > 0) {
            stillTicks = 0;
            travel += distance;
            if (travel >= 1.65) {
                travel %= 1.65;
                if (lastStride == null) {
                    // A new walk supersedes any remaining stop sound.
                    pending.clear();
                    lag = 4 + CommonClass.random.nextInt(9);
                }
                lastStride = BlockPos.containing(pos.x-3*delta.x/distance,pos.y,pos.z-3*delta.z/distance);
                pending.addLast(new Echo(age+lag,lastStride));
            }
        } else if (!grounded) {
            // Let already scheduled sounds finish without inventing a step when jumping or sneaking.
            lastStride = null;
            stillTicks = 0;
            travel = 0;
        } else if (++stillTicks == 2) {
            // Ignore single-tick movement gaps. Count the delay from the last moving tick.
            if (lastStride != null) {
                int stopLag = 4 + CommonClass.random.nextInt(7);
                pending.clear();
                pending.addLast(new Echo(age-stillTicks+stopLag,lastStride));
                lastStride = null;
            }
            travel = 0;
        }
        // Hold a due echo during the one-tick stop check so it cannot double the last footfall.
        while (stillTicks != 1 && !pending.isEmpty() && pending.getFirst().due <= age) {
            var floor = Footsteps.ground(player,pending.removeFirst().column);
            if (floor == null) continue;
            var type = player.level().getBlockState(floor).getSoundType();
            PlayerEvents.sound(player,floor.above(),type.getStepSound(),SoundSource.BLOCKS,
                    type.getVolume()*1.35f,type.getPitch());
        }
        if (++age == duration) resetWalk();
    }
}
