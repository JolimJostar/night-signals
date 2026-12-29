package com.mars.serversidehorror.mixin;

import net.minecraft.server.level.ServerPlayer;
import com.mars.serversidehorror.PlayerEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public class ServerPlayerMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void tick(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer)(Object)this;
        if (self.isAlive() && !self.hasDisconnected()) PlayerEvents.of(self).events.tick();
    }

    @Inject(method = "stopSleepInBed", at = @At("TAIL"))
    private void stopSleepInBed(boolean wakeImmediately, boolean updateLevelForSleepingPlayers, CallbackInfo ci) {
        if (!wakeImmediately) PlayerEvents.of((ServerPlayer)(Object)this).events.wake();
    }
}
