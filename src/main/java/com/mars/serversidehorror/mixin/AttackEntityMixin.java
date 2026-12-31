package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import com.mars.serversidehorror.Horde;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Monster;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class AttackEntityMixin {
    @Inject(method = "broadcastToPlayer", at = @At("HEAD"), cancellable = true)
    private void nightSignalsClearView(ServerPlayer viewer, CallbackInfoReturnable<Boolean> ci) {
        if ((Object)this instanceof Monster mob && Horde.concealed(viewer, mob)) ci.setReturnValue(false);
    }

    @Inject(method = "isIgnoringBlockTriggers", at = @At("HEAD"), cancellable = true)
    private void nightSignalsIgnoreTriggers(CallbackInfoReturnable<Boolean> ci) {
        if (AttackWave.marked((Entity)(Object)this)) ci.setReturnValue(true);
    }

    @Inject(method = "isAffectedByBlocks", at = @At("HEAD"), cancellable = true)
    private void nightSignalsSkipBlockCallbacks(CallbackInfoReturnable<Boolean> ci) {
        if (AttackWave.marked((Entity)(Object)this)) ci.setReturnValue(false);
    }

    // Avoid fallOn callbacks such as trampling farmland or turtle eggs.
    @Inject(method = "checkFallDamage", at = @At("HEAD"), cancellable = true)
    private void nightSignalsLanding(double dy, boolean ground, BlockState state, BlockPos pos, CallbackInfo ci) {
        var self = (Entity)(Object)this;
        if (!AttackWave.marked(self)) return;
        self.resetFallDistance();
        ci.cancel();
    }
}
