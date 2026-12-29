package com.mars.serversidehorror.mixin;

import net.minecraft.network.Connection;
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

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void nightSignalsLeave(ServerPlayer player, CallbackInfo ci) {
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

        // Clean up a stale hidden team entry from older saves.
        removeFromNoTags(server.getScoreboard(), player.getScoreboardName());

        if (player.level() == server.overworld()) NaturalEvents.join(player);
    }
}
