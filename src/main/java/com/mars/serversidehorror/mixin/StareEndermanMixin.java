package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.MobStare;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enderman;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Enderman.class)
abstract class StareEndermanMixin {
    @Inject(method = "teleport()Z", at = @At("HEAD"), cancellable = true)
    private void nightSignalsHoldEnderman(CallbackInfoReturnable<Boolean> ci) {
        if (MobStare.participating((Mob)(Object)this)) ci.setReturnValue(false);
    }
}
