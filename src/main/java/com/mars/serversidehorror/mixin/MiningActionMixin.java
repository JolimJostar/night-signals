package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.EventCatalog;
import com.mars.serversidehorror.Backrooms;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayerGameMode.class)
public abstract class MiningActionMixin {
    @Shadow @Final protected ServerPlayer player;

    @WrapMethod(method = "destroyBlock")
    private boolean nightSignalsBreak(BlockPos pos, Operation<Boolean> original) {
        if (!Backrooms.inside(player.level())) return original.call(pos);
        // Special blocks can release contents or stored XP without using Block.popResource.
        return Backrooms.breakBlock(player.level(), () -> original.call(pos));
    }

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"))
    private void onDig(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction face,
                       int height, int sequence, CallbackInfo ci) {
        if (action != ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) return;
        EventCatalog.dugAt(player, pos);
    }
}
