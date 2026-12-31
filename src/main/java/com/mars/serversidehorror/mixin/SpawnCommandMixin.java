package com.mars.serversidehorror.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mars.serversidehorror.Backrooms;
import com.mars.serversidehorror.Text;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.SetSpawnCommand;
import net.minecraft.server.commands.SetWorldSpawnCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({SetSpawnCommand.class, SetWorldSpawnCommand.class})
abstract class SpawnCommandMixin {
    @Inject(method = "setSpawn", at = @At("HEAD"), cancellable = true)
    private static void nightSignalsPermanentSpawn(CallbackInfoReturnable<Integer> ci,
                                                    @Local(argsOnly = true) CommandSourceStack source) {
        if (!Backrooms.inside(source.getLevel())) return;
        source.sendFailure(Text.component("You cannot set a spawn point in a temporary Backrooms level."));
        ci.setReturnValue(0);
    }
}
