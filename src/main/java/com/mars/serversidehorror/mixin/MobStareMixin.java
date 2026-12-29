package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.MobStare;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
abstract class MobStareMixin {
    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void nightSignalsStare(CallbackInfo ci) {
        if (MobStare.hold((Mob)(Object)this)) ci.cancel();
    }
}
