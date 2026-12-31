package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.EventCatalog;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class DoorTargetMixin {
    @Shadow public ServerPlayer player;

    // Vanilla has transferred to the server thread and checked that the client loaded.
    // Our targets have no server entity, so vanilla simply ignores these IDs.
    @Inject(method="handleInteract",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;getEntityOrPart(I)Lnet/minecraft/world/entity/Entity;"))
    private void nightSignalsUse(ServerboundInteractPacket packet,CallbackInfo ci) {
        EventCatalog.doorTarget(player,packet.entityId(),false);
    }

    @Inject(method="handleAttack",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;getEntityOrPart(I)Lnet/minecraft/world/entity/Entity;"))
    private void nightSignalsBreak(ServerboundAttackPacket packet,CallbackInfo ci) {
        EventCatalog.hitAttacker(player, packet.entityId());
        EventCatalog.doorTarget(player,packet.entityId(),true);
    }
}
