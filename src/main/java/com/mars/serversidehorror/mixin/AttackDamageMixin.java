package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.AttackWave;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalFloatRef;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;

@Mixin(Player.class)
abstract class AttackDamageMixin {
    // Vanilla overwrites the amount parameter with the result of its armor calculation.
    // Remember the hit after shields, difficulty and hurt immunity, local to this invocation.
    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void nightSignalsRememberHit(ServerLevel level, DamageSource source, float amount, CallbackInfo ci,
                                         @Share("hit") LocalFloatRef hit) {
        hit.set(amount);
    }

    // Clamp after armor, resistance and enchantments, before absorption and health are spent.
    @ModifyExpressionValue(method = "actuallyHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
    private float nightSignalsLimit(float adjusted, ServerLevel level, DamageSource source, float afterArmor,
                                    @Share("hit") LocalFloatRef hit) {
        return (Object)this instanceof ServerPlayer player
                ? AttackWave.limit(player, source, hit.get(), adjusted) : adjusted;
    }
}
