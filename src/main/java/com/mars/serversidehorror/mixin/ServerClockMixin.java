package com.mars.serversidehorror.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mars.serversidehorror.NightClock;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.PackedClockStates;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerClockManager.class)
abstract class ServerClockMixin {
    @Shadow private MinecraftServer server;

    // Network synchronization uses packNetworkState, independently of this disk snapshot.
    @ModifyReturnValue(method = "packState", at = @At("RETURN"))
    private PackedClockStates nightSignalsSaveClock(PackedClockStates state) {
        return server == null ? state : NightClock.forSave(server.overworld(), state);
    }

    @Inject(method = "setPaused", at = @At("HEAD"))
    private void nightSignalsPauseChanged(Holder<WorldClock> clock, boolean paused, CallbackInfo ci) {
        if (server != null && clock.is(WorldClocks.OVERWORLD)) NightClock.relinquish(server.overworld());
    }
}
