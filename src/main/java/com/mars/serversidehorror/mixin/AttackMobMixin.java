package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import com.mars.serversidehorror.Horde;
import com.mars.serversidehorror.SavedDataHorror;
import java.util.List;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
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
    @Unique private List<WrappedGoal> nightSignalsTargets;

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void nightSignalsGoals(CallbackInfo ci) {
        var self = (Mob)(Object)this;
        if (nightSignalsConfigured) {
            if (nightSignalsTargets != null && Horde.lingering(self)) {
                for (var goal : nightSignalsTargets) targetSelector.addGoal(goal.getPriority(), goal.getGoal());
                nightSignalsTargets = null;
            }
            return;
        }
        nightSignalsConfigured = true;
        if (!AttackWave.marked(self)) return;
        var world = (ServerLevel)self.level();
        var saved = world.getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        if (!Horde.lingering(self) && !saved.resumeHorde((Monster)self)) {
            self.discard();
            ci.cancel();
            return;
        }
        // Restore just vanilla targeting for witnessed survivors. Keep block-safe movement and attacks.
        if (!Horde.lingering(self)) {
            nightSignalsTargets = List.copyOf(targetSelector.getAvailableGoals());
            targetSelector.removeAllGoals(goal -> true);
        }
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
