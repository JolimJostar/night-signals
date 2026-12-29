package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.*;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.LevelStem;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.SavedDataStorage;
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
        CommonClass.currentLevel = null;
    }

    @Inject(at = @At("HEAD"), method = "tickServer")
    private void tickServer(BooleanSupplier hasTimeLeft, CallbackInfo info) {
        PlayerEvents.tick();
        Jumpscares.tick();
        Footsteps.tick();
    }

    @Inject(at = @At("HEAD"), method = "logChatMessage")
    private void logChatMessage(Component content, ChatType.Bound boundChatType, String header, CallbackInfo ci) {
        if (!CommonClass.historyEnabled()) return;
        try{
            SavedDataStorage storage = ((MinecraftServer)(Object) this).overworld().getDataStorage();
            SavedDataHorror savedData = storage.computeIfAbsent(SavedDataHorror.TYPE);
            savedData.addMessage(content.getString());
        }
        catch (Exception ignored){}
    }
}
