package com.mars.serversidehorror.mixin;

import net.minecraft.network.Connection;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static com.mars.serversidehorror.CommonClass.*;
import com.mars.serversidehorror.EventCatalog;
import com.mars.serversidehorror.NaturalEvents;
import com.mars.serversidehorror.Profiles;
import com.mars.serversidehorror.PlayerMemory;

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    // Only the ordinary player broadcast. Command sources use a different overload.
    @Inject(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;"
            + "Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V", at = @At("TAIL"))
    private void nightSignalsChat(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound type, CallbackInfo ci) {
        if (PlayerMemory.publicChat(sender, message, type)) EventCatalog.publicMessage(sender, message.signedContent());
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void nightSignalsLeave(ServerPlayer player, CallbackInfo ci) {
        PlayerMemory.leave(player);
        EventCatalog.disconnected(player);
    }

    @Inject(method = "placeNewPlayer", at = @At("HEAD"))
    private void clearVisitor(Connection connection, ServerPlayer player,
                              net.minecraft.server.network.CommonListenerCookie cookie, CallbackInfo ci) {
        EventCatalog.realJoin(player.getScoreboardName());
    }

    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void placeNewPlayer(Connection connection, ServerPlayer player, net.minecraft.server.network.CommonListenerCookie cookie, CallbackInfo ci) {
        PlayerList self = (PlayerList)(Object)this;
        MinecraftServer server = self.getServer();

        Profiles.rememberSkin(player);
        PlayerMemory.join(player);

        // Clean up a stale hidden team entry from older saves.
        removeFromNoTags(server.getScoreboard(), player.getScoreboardName());

        if (!EventCatalog.returnFromMimic(player) && player.level() == server.overworld()) NaturalEvents.join(player);
    }
}
