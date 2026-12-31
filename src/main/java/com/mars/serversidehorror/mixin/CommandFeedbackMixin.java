package com.mars.serversidehorror.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mars.serversidehorror.CommonClass;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Dedicated server only. Vanilla already checked gamerules, sender exclusion and operator status. */
@Mixin(CommandSourceStack.class)
abstract class CommandFeedbackMixin {
    @WrapWithCondition(method = "broadcastToAdmins", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;sendSystemMessage(Lnet/minecraft/network/chat/Component;)V"))
    private boolean nightSignalsAdminCopy(ServerPlayer recipient, Component message) {
        return CommonClass.allowAdminCopy(recipient);
    }
}
