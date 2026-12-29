package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.MobStare;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class StareSoundMixin {
    @Inject(method = "playSound(Lnet/minecraft/sounds/SoundEvent;FF)V", at = @At("HEAD"), cancellable = true)
    private void nightSignalsSilentStare(CallbackInfo ci) {
        if ((Object)this instanceof Mob mob && MobStare.participating(mob))
            ci.cancel();
    }
}
