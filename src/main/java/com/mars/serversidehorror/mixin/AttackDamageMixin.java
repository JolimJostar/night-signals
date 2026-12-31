package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class AttackDamageMixin {
    // Clamp after armor, resistance and enchantments, before absorption and health are spent.
    @ModifyExpressionValue(method = "actuallyHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
    private float nightSignalsLimit(float adjusted, ServerLevel level, DamageSource source, float original) {
        return (Object)this instanceof ServerPlayer player ? AttackWave.limit(player, source, adjusted) : adjusted;
    }

    @Inject(method = "actuallyHurt", at = @At("RETURN"))
    private void nightSignalsCeaseFire(CallbackInfo ci) {
        if ((Object)this instanceof ServerPlayer player) AttackWave.checkHealth(player);
    }
}
