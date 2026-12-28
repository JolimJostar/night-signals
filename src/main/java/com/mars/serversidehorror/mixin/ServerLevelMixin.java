package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.CommonClass;
import com.mars.serversidehorror.NightClock;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(at = @At("HEAD"), method = "tick")
    private void tickServer(BooleanSupplier hasTimeLeft, CallbackInfo info) {
        ServerLevel self = (ServerLevel)(Object)this;
        if (self != self.getServer().overworld()) return;
        CommonClass.currentLevel = self;
        NightClock.tick(self);
    }
}
