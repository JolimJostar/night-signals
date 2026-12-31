package com.mars.serversidehorror.mixin;

import net.minecraft.server.level.ServerPlayer;
import com.mars.serversidehorror.NaturalEvents;
import com.mars.serversidehorror.Backrooms;
import com.mars.serversidehorror.EventCatalog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.mars.serversidehorror.PlayerMemory;
import com.mars.serversidehorror.SavedDataHorror;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public class ServerPlayerMixin {
    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void nightSignalsLoadVisit(net.minecraft.world.level.storage.ValueInput input, CallbackInfo ci) {
        if (input.getBooleanOr(com.mars.serversidehorror.BackroomsVisit.RETURN,false))
            ((ServerPlayer)(Object)this).addTag(com.mars.serversidehorror.BackroomsVisit.RETURN);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void nightSignalsSaveVisit(net.minecraft.world.level.storage.ValueOutput output, CallbackInfo ci) {
        com.mars.serversidehorror.BackroomsVisit.saveOutside((ServerPlayer)(Object)this, output);
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void nightSignalsBackroomsDeath(DamageSource source, CallbackInfo ci) {
        var player = (ServerPlayer)(Object)this;
        if (Backrooms.interceptDeath(player)) {
            SavedDataHorror.onDeath(player);
            ci.cancel();
        }
    }

    @Inject(method = "die", at = @At("TAIL"))
    private void nightSignalsClearHorde(DamageSource source, CallbackInfo ci) {
        SavedDataHorror.onDeath((ServerPlayer)(Object)this);
    }

    @Inject(method = "setRespawnPosition", at = @At("TAIL"))
    private void nightSignalsSpawn(ServerPlayer.RespawnConfig config, boolean notify, CallbackInfo ci) {
        ServerPlayer player = (ServerPlayer)(Object)this;
        if (player.connection != null) PlayerMemory.respawnChanged(player);
    }

    @Inject(method = {"tick", "doTick"}, at = @At("HEAD"), cancellable = true)
    private void nightSignalsFreeze(CallbackInfo ci) {
        if (EventCatalog.mimicScene((ServerPlayer)(Object)this)) ci.cancel();
    }

    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void nightSignalsProtection(ServerLevel world, DamageSource damage, float amount,
                                        CallbackInfoReturnable<Boolean> result) {
        if (EventCatalog.mimicScene((ServerPlayer)(Object)this)) result.setReturnValue(false);
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void nightSignalsWall(ServerLevel world, DamageSource damage, float amount,
                                  CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && damage.is(DamageTypes.IN_WALL))
            EventCatalog.suffocating((ServerPlayer)(Object)this);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tick(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer)(Object)this;
        if (self.isAlive() && !self.hasDisconnected() && !Backrooms.awaitingRespawn(self)
                && !EventCatalog.backroomsTick(self)) NaturalEvents.tick(self);
    }
}
