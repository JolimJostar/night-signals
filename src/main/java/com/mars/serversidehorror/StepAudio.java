package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Stateless surface queries plus a short sprint timeline owned by its caller. */
final class StepAudio {
    static BlockPos ground(ServerPlayer player, BlockPos column) {
        var level = player.level();
        if (!level.isLoaded(column)) return null;
        for (int dy = 2; dy >= -6; dy--) {
            var pos = column.above(dy);
            var state = level.getBlockState(pos);
            if (!state.isAir() && !state.getCollisionShape(level, pos).isEmpty()) return pos;
        }
        return null;
    }

    static void play(ServerPlayer player, BlockPos floor, double x, double y, double z, float volume, float pitch) {
        var type = player.level().getBlockState(floor).getSoundType();
        // A player-channel step can be filtered by Presence Footsteps.
        PrivateSound.sound(player, x, y, z, type.getStepSound(), SoundSource.BLOCKS,
                type.getVolume() * volume, type.getPitch() * pitch);
    }

    static final class Sprint {
        private final Tuning.Sprint options;
        private int tick, next, stride;

        Sprint(Tuning.Sprint options) { this.options = options; }

        private Vec3 behind(ServerPlayer player, int index) {
            double yaw = Math.toRadians(player.getYRot());
            double distance = options.distance() - index;
            return player.position().add(Math.sin(yaw) * distance, 0, -Math.cos(yaw) * distance);
        }

        boolean audible(ServerPlayer player) {
            for (int i = 0; i < options.strides(); i++)
                if (ground(player, BlockPos.containing(behind(player, i))) != null) return true;
            return false;
        }

        /** True once the final step has been attempted. Never starts or touches an event. */
        boolean advance(ServerPlayer player) {
            if (tick++ < next) return false;
            var pos = behind(player, stride);
            var floor = ground(player, BlockPos.containing(pos));
            if (floor != null) play(player, floor, pos.x, floor.getY() + 1, pos.z,
                    options.volume(), options.pitch() * (1 - options.pitchVariation()
                            + PlayerEvents.random(player).nextFloat() * 2 * options.pitchVariation()));
            if (++stride == options.strides()) return true;
            // Round cumulative travel time to avoid accumulating fractional-tick error.
            next = (int) Math.round(stride * 20 / options.blocksPerSecond());
            return false;
        }
    }
}
