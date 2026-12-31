package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.Backrooms;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/** Also cover indirect breaks, including explosions and lost supports. */
@Mixin(Block.class)
abstract class BackroomsBlockMixin {
    @Inject(method = "popResource(Lnet/minecraft/world/level/Level;Ljava/util/function/Supplier;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"), cancellable = true)
    private static void nightSignalsBlockDrop(Level level, Supplier<ItemEntity> drop, ItemStack item, CallbackInfo ci) {
        if (level instanceof ServerLevel world && Backrooms.inside(world)) ci.cancel();
    }

    @Inject(method = "popExperience", at = @At("HEAD"), cancellable = true)
    private void nightSignalsBlockXp(ServerLevel world, BlockPos pos, int amount, CallbackInfo ci) {
        if (Backrooms.inside(world)) ci.cancel();
    }
}
