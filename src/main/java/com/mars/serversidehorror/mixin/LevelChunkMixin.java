package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.DoorUnload;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
    @Shadow private boolean loaded;

    @Inject(method="setLoaded", at=@At("HEAD"))
    private void nightSignalsBeforeSave(boolean next, CallbackInfo ci) {
        if (loaded && !next) DoorUnload.unloading((LevelChunk)(Object)this);
    }
}
