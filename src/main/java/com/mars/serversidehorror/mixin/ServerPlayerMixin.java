package com.mars.serversidehorror.mixin;

import com.google.common.collect.Iterators;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mars.serversidehorror.BackroomsRecovery;
import com.mars.serversidehorror.Backrooms;
import com.mars.serversidehorror.EventCatalog;
import com.mars.serversidehorror.NaturalEvents;
import com.mars.serversidehorror.PlayerMemory;
import com.mars.serversidehorror.SavedDataHorror;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Iterator;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin implements BackroomsRecovery.Owner {
    @Unique private final BackroomsRecovery nightSignalsRecovery = new BackroomsRecovery();

    @Override public BackroomsRecovery nightSignalsRecovery() { return nightSignalsRecovery; }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void nightSignalsLoadVisit(ValueInput input, CallbackInfo ci) {
        nightSignalsRecovery.load(input);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void nightSignalsSaveVisit(ValueOutput output, CallbackInfo ci) {
        nightSignalsRecovery.saveOutside((ServerPlayer)(Object)this, output);
    }

    // An in-flight pearl belongs to its original level. Never bind it to a later maze visit.
    @ModifyExpressionValue(method = "saveEnderPearls", at = @At(value = "INVOKE",
            target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<ThrownEnderpearl> nightSignalsSavedPearls(Iterator<ThrownEnderpearl> pearls) {
        return Iterators.filter(pearls, pearl -> !Backrooms.inside(pearl.level()));
    }

    @Inject(method = "setRespawnPosition", at = @At("HEAD"), cancellable = true)
    private void nightSignalsTemporarySpawn(ServerPlayer.RespawnConfig config, boolean notify, CallbackInfo ci) {
        var player = (ServerPlayer)(Object)this;
        if (config != null && BackroomsRecovery.temporary(player.level().getServer(), config.respawnData())) ci.cancel();
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void nightSignalsBackroomsDeath(DamageSource source, CallbackInfo ci) {
        var player = (ServerPlayer)(Object)this;
        if (nightSignalsRecovery.interceptDeath(player)) {
            SavedDataHorror.onDeath(player);
            ci.cancel();
        }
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
        if (self.isAlive() && !self.hasDisconnected() && !nightSignalsRecovery.awaitingRespawn()
                && !EventCatalog.backroomsTick(self)) NaturalEvents.tick(self);
    }
}
