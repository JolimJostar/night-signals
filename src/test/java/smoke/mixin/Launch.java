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
        String profile = System.getProperty("nightsignalsTest.profile", "");
        String universe = profile.equals("legacy-seed") ? "test-seed" : "test-"+System.nanoTime();
        net.minecraft.gametest.Main.main(new String[]{"--universe", universe, "--tests", "minecraft:always_pass"});
        ci.cancel();
    }
}

@Mixin(GameTestServer.class)
class Verify {
    @Inject(method="initServer", at=@At("HEAD"))
    private void legacyLevel(CallbackInfoReturnable<Boolean> ci) throws Exception {
        var root = ((GameTestServer)(Object)this).getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        java.nio.file.Files.createDirectories(root.resolve("dimensions/serversidehorror/backrooms_1"));
        // GameTest clears the universe on every boot. Import the previous server's saved data
        // before Minecraft opens any levels. Leave all three compressed records byte-for-byte intact.
        if ("legacy-upgrade".equals(System.getProperty("nightsignalsTest.profile"))) {
            var old = java.nio.file.Path.of("test-seed", "gametestworld");
            // Only import the region holding the lamp fixture. GameTest regenerates the other chunks.
            try (var files = java.nio.file.Files.walk(old)) {
                var region = files.filter(p -> p.endsWith("region/r.-1.0.mca")).findFirst().orElseThrow();
                var target = root.resolve(old.relativize(region));
                java.nio.file.Files.createDirectories(target.getParent());
                java.nio.file.Files.copy(region, target);
            }
            try (var files = java.nio.file.Files.walk(old)) {
                var records = files.filter(p -> p.getFileName().toString().endsWith(".dat")
                        && p.getParent().endsWith("serversidehorror")).toList();
                if (records.size() != 3) throw new AssertionError("Expected three saved records: " + records);
                for (var record : records) {
                    var target = root.resolve(old.relativize(record));
                    java.nio.file.Files.createDirectories(target.getParent());
                    java.nio.file.Files.copy(record, target);
                }
            }
        }
    }

    @Inject(method="initServer", at=@At("RETURN"))
    private void verify(CallbackInfoReturnable<Boolean> ci) throws Exception {
        var server = (GameTestServer)(Object)this;
        if ("legacy-seed".equals(System.getProperty("nightsignalsTest.profile")))
            com.mars.serversidehorror.SaveUpgradeCheck.seed(server);
        else smoke.Check.run(server);
    }
}
