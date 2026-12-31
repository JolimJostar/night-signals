package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.*;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin{
    @Inject(method = "createLevels", at = @At("RETURN"))
    private void nightSignalsStart(CallbackInfo ci) {
        BackroomsVisit.start((MinecraftServer)(Object)this);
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
            Backrooms.recover(player);
        PlayerEvents.tick();
    }

}
