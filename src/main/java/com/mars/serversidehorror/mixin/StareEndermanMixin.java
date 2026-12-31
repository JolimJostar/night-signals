package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.MobStare;
import com.mars.serversidehorror.AttackWave;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enderman;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Enderman.class)
abstract class StareEndermanMixin {
    // Enderman.setTarget changes its face and speed even if Mob.setTarget refuses the target.
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void nightSignalsAnger(LivingEntity target, CallbackInfo ci) {
        var self = (Mob)(Object)this;
        if (target != null && AttackWave.marked(self) && !AttackWave.mayTarget(self, target)) ci.cancel();
    }

    @Inject(method = "teleport()Z", at = @At("HEAD"), cancellable = true)
    private void nightSignalsHoldEnderman(CallbackInfoReturnable<Boolean> ci) {
        if (MobStare.participating((Mob)(Object)this)) ci.setReturnValue(false);
    }
}
