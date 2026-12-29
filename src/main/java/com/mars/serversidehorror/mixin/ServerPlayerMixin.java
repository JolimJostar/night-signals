package com.mars.serversidehorror.mixin;

import net.minecraft.server.level.ServerPlayer;
import com.mars.serversidehorror.NaturalEvents;
import com.mars.serversidehorror.PlayerMemory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public class ServerPlayerMixin {
    @Inject(method = "setRespawnPosition", at = @At("TAIL"))
    private void nightSignalsSpawn(ServerPlayer.RespawnConfig config, boolean notify, CallbackInfo ci) {
        ServerPlayer player = (ServerPlayer)(Object)this;
        if (player.connection != null) PlayerMemory.respawnChanged(player);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tick(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer)(Object)this;
        if (self.isAlive() && !self.hasDisconnected()) NaturalEvents.tick(self);
    }

    @Inject(method = "stopSleepInBed", at = @At("TAIL"))
    private void stopSleepInBed(boolean wakeImmediately, boolean updateLevelForSleepingPlayers, CallbackInfo ci) {
        if (!wakeImmediately) NaturalEvents.wake((ServerPlayer)(Object)this);
    }
}
