package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import com.mars.serversidehorror.SavedDataHorror;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.monster.Monster;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class AttackMobMixin {
    @Shadow @Final protected GoalSelector targetSelector;
    @Unique private boolean nightSignalsConfigured;

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void nightSignalsGoals(CallbackInfo ci) {
        if (nightSignalsConfigured) return;
        nightSignalsConfigured = true;
        var self = (Mob)(Object)this;
        if (!AttackWave.marked(self)) return;
        var world = (ServerLevel)self.level();
        var saved = world.getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        if (AttackWave.abandoned(self) || !saved.resumeHorde((Monster)self)) {
            self.discard();
            ci.cancel();
            return;
        }
        targetSelector.removeAllGoals(goal -> true);
        AttackWave.configure((Monster)self);
    }

    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void nightSignalsTarget(LivingEntity target, CallbackInfo ci) {
        var self = (Mob)(Object)this;
        if (target != null && AttackWave.marked(self) && !AttackWave.mayTarget(self, target)) ci.cancel();
    }

    // A conversion would create a new, unguarded mob.
    @Inject(method = "convertTo(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/ConversionParams;"
            + "Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/ConversionParams$AfterConversion;)"
            + "Lnet/minecraft/world/entity/Mob;", at = @At("HEAD"), cancellable = true)
    private void nightSignalsConversion(CallbackInfoReturnable<Mob> ci) {
        if (AttackWave.marked((Mob)(Object)this)) ci.setReturnValue(null);
    }
}
