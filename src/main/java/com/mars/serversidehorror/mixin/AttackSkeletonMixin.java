package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSkeleton.class)
abstract class AttackSkeletonMixin {
    // Keep the real skeleton's vanilla bow AI but keep arrows away from bystanders and blocks.
    @Inject(method = "performRangedAttack", at = @At("HEAD"), cancellable = true)
    private void nightSignalsShot(LivingEntity victim, float power, CallbackInfo ci) {
        var self = (AbstractSkeleton)(Object)this;
        if (!AttackWave.marked(self)) return;
        AttackWave.shoot(self, victim);
        ci.cancel();
    }
}
