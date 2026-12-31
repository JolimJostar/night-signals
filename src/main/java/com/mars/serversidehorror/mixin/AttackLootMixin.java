package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class AttackLootMixin {
    @Inject(method = "dropAllDeathLoot", at = @At("HEAD"), cancellable = true)
    private void nightSignalsNoFarm(CallbackInfo ci) {
        if (AttackWave.marked((LivingEntity)(Object)this)) ci.cancel();
    }
}
