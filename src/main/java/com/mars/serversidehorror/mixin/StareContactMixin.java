package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.MobStare;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.cubemob.AbstractCubeMob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractCubeMob.class)
abstract class StareContactMixin {
    @Inject(method = "dealDamage", at = @At("HEAD"), cancellable = true)
    private void nightSignalsHoldAbstractCubeMob(CallbackInfo ci) {
        if (MobStare.participating((Mob)(Object)this)) ci.cancel();
    }
}
