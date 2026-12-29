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
        net.minecraft.gametest.Main.main(new String[]{"--universe", "test-"+System.nanoTime(), "--tests", "minecraft:always_pass"});
        ci.cancel();
    }
}

@Mixin(GameTestServer.class)
class Verify {
    @Inject(method="initServer", at=@At("HEAD"))
    private void legacyLevel(CallbackInfoReturnable<Boolean> ci) throws Exception {
        var root = ((GameTestServer)(Object)this).getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        java.nio.file.Files.createDirectories(root.resolve("dimensions/serversidehorror/backrooms_1"));
    }

    @Inject(method="initServer", at=@At("RETURN"))
    private void verify(CallbackInfoReturnable<Boolean> ci) throws Exception {
        smoke.Check.run((GameTestServer)(Object)this);
    }
}


