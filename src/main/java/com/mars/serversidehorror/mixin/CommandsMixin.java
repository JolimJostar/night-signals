package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.CommandRegistry;
import com.mars.serversidehorror.ManualCommands;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Commands.class)
public abstract class CommandsMixin {
    @Shadow public abstract CommandDispatcher<CommandSourceStack> getDispatcher();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void nightSignalsRegister(Commands.CommandSelection selection, CommandBuildContext context, CallbackInfo ci) {
        CommandRegistry.registerCommands(getDispatcher());
        ManualCommands.register(getDispatcher());
    }
}
