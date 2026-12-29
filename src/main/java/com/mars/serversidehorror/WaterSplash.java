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

import static com.mars.serversidehorror.CommonClass.random;

/** A single private cue at an exposed water surface. Nothing remains to tick or remove. */
final class WaterSplash {
    private static final int RANGE = 10;

    static boolean play(ServerPlayer player) {
        if (player.isUnderWater()) return false;
        var level = player.level();
        var origin = player.blockPosition();
        var eye = player.getEyePosition();
        var forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 chosen = null;
        int count = 0;
        // Sample the rear half of the shoreline uniformly, including the sides of a pier.
        for (var pos : BlockPos.betweenClosed(origin.offset(-RANGE,-5,-RANGE),origin.offset(RANGE,0,RANGE))) {
            double dx = pos.getX()+0.5-eye.x, dz = pos.getZ()+0.5-eye.z;
            if (dx*forward.x+dz*forward.z > 0 || dx*dx+dz*dz < 9) continue;
            if (!surface(level,pos)) continue;
            var point = new Vec3(pos.getX()+0.5,pos.getY()+0.9,pos.getZ()+0.5);
            double distanceSq = eye.distanceToSqr(point);
            if (distanceSq < 16 || distanceSq > RANGE*RANGE || !hasRoom(level,pos)) continue;
            // A diagonal ray can cross a third chunk. Never load terrain for a sound.
            if (!level.isLoaded(new BlockPos(pos.getX(),origin.getY(),origin.getZ()))
                    || !level.isLoaded(new BlockPos(origin.getX(),origin.getY(),pos.getZ()))) continue;
            var ray = new ClipContext(eye,point,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player);
            if (level.clip(ray).getType() != HitResult.Type.MISS) continue;
            if (random.nextInt(++count)==0) chosen = point;
        }
        if (chosen==null) return false;
        PlayerEvents.sound(player,chosen.x,chosen.y,chosen.z,SoundEvents.PLAYER_SPLASH,
                SoundSource.AMBIENT,0.88f,0.89f);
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
