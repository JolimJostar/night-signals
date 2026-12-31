package smoke.mixin;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Main.class)
class Launch {
    @Inject(method="main", at=@At(value="INVOKE", target="Lnet/minecraft/server/dedicated/DedicatedServerSettings;forceSave()V"), cancellable=true)
    private static void test(String[] args, CallbackInfo ci) throws Exception {
        if (!Boolean.getBoolean("nightsignalsTest")) throw new IllegalStateException("Test jar only");
        String universe = "test-"+System.nanoTime();
        net.minecraft.gametest.Main.main(new String[]{"--universe", universe, "--tests", "minecraft:always_pass"});
        ci.cancel();
    }
}

@Mixin(GameTestServer.class)
class Verify {
    @Inject(method="initServer", at=@At("RETURN"))
    private void verify(CallbackInfoReturnable<Boolean> ci) throws Exception {
        var server = (GameTestServer)(Object)this;
        smoke.Check.run(server);
    }
}

// GameTest runs during startup, before every generated chunk is visible to entity queries.
@Mixin(net.minecraft.server.level.ServerLevel.class)
class LootProbe {
    @Inject(method = "addEntity", at = @At("RETURN"))
    private void observe(net.minecraft.world.entity.Entity entity, CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ()) com.mars.serversidehorror.BackroomsCheck.observeLoot(entity);
    }
}
