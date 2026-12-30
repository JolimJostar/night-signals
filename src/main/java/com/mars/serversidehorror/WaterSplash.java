package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A single private cue at an exposed water surface. Nothing remains to tick or remove. */
final class WaterSplash {
    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Splash.class);
        if (play(run.player, options)) return true;
        var range = options.distance();
        if (Text.ru()) return run.fail("Встаньте так, чтобы открытая вода была " + (options.behind() ? "позади вас " : "")
                + "на расстоянии " + range.min() + "–" + range.max() + " блоков.");
        return run.fail("Stand by open water " + range.min() + "–" + range.max()
                + " blocks " + (options.behind() ? "behind you." : "away."));
    }

    private static boolean play(ServerPlayer player, Tuning.Splash options) {
        int range = options.distance().max();
        int min = options.distance().min();
        if (player.isUnderWater()) return false;
        var level = player.level();
        var origin = player.blockPosition();
        var eye = player.getEyePosition();
        var forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 chosen = null;
        var random = PlayerEvents.random(player);
        int count = 0;
        // Sample the rear half of the shoreline uniformly, including the sides of a pier.
        for (var pos : BlockPos.betweenClosed(origin.offset(-range,-options.depth(),-range),origin.offset(range,0,range))) {
            double dx = pos.getX()+0.5-eye.x, dz = pos.getZ()+0.5-eye.z;
            if (options.behind() && dx*forward.x+dz*forward.z > 0) continue;
            if (!surface(level,pos)) continue;
            var point = new Vec3(pos.getX()+0.5,pos.getY()+0.9,pos.getZ()+0.5);
            double distanceSq = eye.distanceToSqr(point);
            if (distanceSq < min*min || distanceSq > range*range || !hasRoom(level,pos)) continue;
            // A diagonal ray can cross a third chunk. Never load terrain for a sound.
            if (!level.isLoaded(new BlockPos(pos.getX(),origin.getY(),origin.getZ()))
                    || !level.isLoaded(new BlockPos(origin.getX(),origin.getY(),pos.getZ()))) continue;
            var ray = new ClipContext(eye,point,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player);
            if (level.clip(ray).getType() != HitResult.Type.MISS) continue;
            if (random.nextInt(++count)==0) chosen = point;
        }
        if (chosen==null) return false;
        // Same vanilla samples as PLAYER_SPLASH, which movement mods can suppress as a footstep.
        PrivateSound.sound(player,chosen.x,chosen.y,chosen.z,SoundEvents.GENERIC_SPLASH,
                SoundSource.AMBIENT,options.volume(),options.pitch());
        return true;
    }

    private static boolean surface(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        var state = level.getBlockState(pos);
        return state.is(Blocks.WATER) && state.getFluidState().isSource() && level.isEmptyBlock(pos.above());
    }

    private static boolean hasRoom(ServerLevel level, BlockPos pos) {
        if (!level.isEmptyBlock(pos.above(2))) return false;
        for (var side : Direction.Plane.HORIZONTAL) {
            if (surface(level,pos.relative(side))) return true;
        }
        return false;
    }
}
