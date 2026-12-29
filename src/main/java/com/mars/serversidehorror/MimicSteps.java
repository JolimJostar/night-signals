package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Separate from the walk/sprint event. Echo grounded travel six ticks later. */
final class MimicSteps {
    private record Echo(int due, BlockPos column) {}
    private final ServerPlayer player;
    private final ArrayDeque<Echo> pending = new ArrayDeque<>();
    private Vec3 last;
    private int age, duration;
    private double travel;

    MimicSteps(ServerPlayer player) { this.player = player; }
    boolean active() { return age < duration || !pending.isEmpty(); }

    boolean start() {
        if (active() || Footsteps.busy(player)) return false;
        last = player.position();
        age = 0;
        duration = 200 + CommonClass.random.nextInt(121);
        travel = 0;
        return true;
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
        if (age < duration && player.onGround() && !player.isPassenger() && !player.isInWater()
                && !player.isSteppingCarefully() && !player.isSpectator() && !player.getAbilities().flying) {
            double distance = delta.horizontalDistance();
            travel += distance;
            if (travel >= 1.65 && distance > 0) {
                travel %= 1.65;
                var column = BlockPos.containing(pos.x-3*delta.x/distance,pos.y,pos.z-3*delta.z/distance);
                pending.addLast(new Echo(age+6,column));
            }
        } else travel = 0;
        while (!pending.isEmpty() && pending.getFirst().due <= age) {
            var floor = Footsteps.ground(player,pending.removeFirst().column);
            if (floor == null) continue;
            var type = player.level().getBlockState(floor).getSoundType();
            PlayerEvents.sound(player,floor.above(),type.getStepSound(),SoundSource.BLOCKS,
                    type.getVolume()*1.35f,type.getPitch());
        }
        age++;
    }
}
