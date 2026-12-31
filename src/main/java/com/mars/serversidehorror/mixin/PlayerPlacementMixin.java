package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.BackroomsArchive;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.advancements.triggers.ItemUsedOnLocationTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemUsedOnLocationTrigger.class)
abstract class PlayerPlacementMixin {
    // BlockItem calls PLACED_BLOCK after placement succeeds and setPlacedBy has run.
    @Inject(method = "trigger", at = @At("HEAD"))
    private void nightSignalsPlacement(ServerPlayer player, BlockPos pos, ItemInstance item, CallbackInfo ci) {
        if ((Object)this == CriteriaTriggers.PLACED_BLOCK) BackroomsArchive.placed(player, pos);
    }
}
