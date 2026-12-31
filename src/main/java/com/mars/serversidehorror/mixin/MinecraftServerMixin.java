package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.*;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.LevelStem;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin{
    @ModifyExpressionValue(method = "createLevels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Registry;entrySet()Ljava/util/Set;"))
    private Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> nightSignalsLevels(
            Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> original) {
        return Backrooms.levels((MinecraftServer)(Object)this, original);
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
