package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.*;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin{
    @Inject(method = "setRespawnData", at = @At("HEAD"), cancellable = true)
    private void nightSignalsWorldSpawn(LevelData.RespawnData spawn, CallbackInfo ci) {
        if (BackroomsRecovery.temporary((MinecraftServer)(Object)this, spawn)) ci.cancel();
    }

    @Inject(method = "createLevels", at = @At("RETURN"))
    private void nightSignalsStart(CallbackInfo ci) {
        var server = (MinecraftServer)(Object)this;
        NightClock.restore(server.overworld());
        BackroomsVisit.start(server);
    }

    // A player's tick can enter a fresh dimension. Iterate a stable view for this tick.
    @ModifyExpressionValue(method = "tickChildren", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getAllLevels()Ljava/lang/Iterable;"))
    private Iterable<ServerLevel> nightSignalsTickLevels(Iterable<ServerLevel> levels) {
        return com.google.common.collect.ImmutableList.copyOf(levels);
    }

    @Inject(method = "tickServer", at = @At("RETURN"))
    private void nightSignalsRetire(BooleanSupplier time, CallbackInfo ci) {
        BackroomsVisit.tick((MinecraftServer)(Object)this);
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void nightSignalsClosed(CallbackInfo ci) {
        BackroomsVisit.stop((MinecraftServer)(Object)this);
    }

    @Inject(at = @At("HEAD"), method = "stopServer")
    private void nightSignalsReset(CallbackInfo ci) {
        PlayerEvents.reset();
    }

    @Inject(at = @At("HEAD"), method = "tickServer")
    private void tickServer(BooleanSupplier hasTimeLeft, CallbackInfo info) {
        for (var player : ((MinecraftServer)(Object)this).getPlayerList().getPlayers())
            BackroomsRecovery.of(player).recover(player);
        PlayerEvents.tick();
    }

}
