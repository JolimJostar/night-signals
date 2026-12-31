package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.EventCatalog;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class MimicInputMixin {
    @Shadow public ServerPlayer player;

    // Drop in-flight actions after the vanilla thread switch. Leave keepalives, chat and
    // PERFORM_RESPAWN intact. Vanilla rejects respawn while the real player has health.
    @Inject(method = {"handleMovePlayer", "handlePlayerInput", "handlePlayerAction", "handleUseItemOn",
            "handleUseItem", "handlePlayerCommand", "handleAttack", "handleInteract", "handleContainerClick",
            "handleSetCarriedItem", "handlePlaceRecipe", "handlePickItemFromBlock", "handlePickItemFromEntity",
            "handleBundleItemSelectedPacket"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
            shift = At.Shift.AFTER), cancellable = true, require = 14)
    private void nightSignalsFreezeInput(CallbackInfo ci) {
        if (EventCatalog.mimicScene(player)) ci.cancel();
    }
}
