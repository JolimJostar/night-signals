package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.EventCatalog;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
public abstract class DecorationInteractionMixin {
    // The real target is air. Never anchor a placement or consume an item against the illusion.
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void nightSignalsTouch(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                   BlockHitResult hit, CallbackInfoReturnable<InteractionResult> result) {
        if (level == player.level() && EventCatalog.touchDecoration(player, hit.getBlockPos()))
            result.setReturnValue(InteractionResult.CONSUME);
    }
}
