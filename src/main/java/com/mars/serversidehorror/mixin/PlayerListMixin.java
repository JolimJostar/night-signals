package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.PlayerEvents;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void nightSignalsLeave(ServerPlayer player, CallbackInfo ci) {
        PlayerEvents.stop(player);
    }

    @Inject(method = "placeNewPlayer", at = @At("HEAD"))
    private void clearVisitor(Connection connection, ServerPlayer player,
                              net.minecraft.server.network.CommonListenerCookie cookie, CallbackInfo ci) {
        PlayerEvents.realJoin(player.getScoreboardName());
    }

    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void placeNewPlayer(Connection connection, ServerPlayer player, net.minecraft.server.network.CommonListenerCookie cookie, CallbackInfo ci) {
        PlayerList self = (PlayerList)(Object)this;
        MinecraftServer server = self.getServer();

        rememberSkin(player);

        // Clean up a stale hidden team entry from older saves.
        removeFromNoTags(server.getScoreboard(), player.getScoreboardName());

        if(!isGracePeriodUp(server.overworld()))
            return;

        if(player.level() != server.overworld())
            return;

        ServerGamePacketListenerImpl listener = (ServerGamePacketListenerImpl)connection.getPacketListener();

        PlayerEvents.of(player).events.join(listener);
    }
}
