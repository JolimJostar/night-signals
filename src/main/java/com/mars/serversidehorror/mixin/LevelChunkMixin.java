package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.DoorUnload;
import com.mars.serversidehorror.BackroomsArchive;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
    @Shadow private boolean loaded;

    @Inject(method="setBlockState", at=@At("RETURN"))
    private void nightSignalsChanged(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> ci) {
        if (loaded && ci.getReturnValue()!=null && ((LevelChunk)(Object)this).getLevel() instanceof ServerLevel level)
            BackroomsArchive.changed(level,pos,state);
    }

    @Inject(method="setLoaded", at=@At("HEAD"))
    private void nightSignalsBeforeSave(boolean next, CallbackInfo ci) {
        if (loaded && !next) DoorUnload.unloading((LevelChunk)(Object)this);
    }
}
