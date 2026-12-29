package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.EventCatalog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DoorBlock.class)
public abstract class DoorBlockMixin {
    // Vanilla has already decided this click should use the door, not the held item.
    @Inject(method="useWithoutItem",at=@At("HEAD"),cancellable=true)
    private void nightSignalsDoor(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit,
                                  CallbackInfoReturnable<InteractionResult> result) {
        if (player instanceof ServerPlayer owner && level==owner.level()
                && EventCatalog.blockDoor(owner,pos,state)) {
            result.setReturnValue(InteractionResult.CONSUME);
        }
    }
}
