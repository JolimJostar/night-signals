package com.mars.serversidehorror.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mars.serversidehorror.Constants;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;
import net.minecraft.server.packs.repository.ServerPacksSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPacksSource.class)
public abstract class ServerPacksSourceMixin {
    // Supply the same event template on Loader and API without adding a pack ID to level.dat.
    @ModifyExpressionValue(method = "createVanillaPackSource", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/packs/VanillaPackResourcesBuilder;pushJarResources()Lnet/minecraft/server/packs/VanillaPackResourcesBuilder;"))
    private static VanillaPackResourcesBuilder nightSignalsData(VanillaPackResourcesBuilder builder) {
        var root = FabricLoader.getInstance().getModContainer(Constants.MOD_ID).orElseThrow()
                .findPath("night-signals").orElseThrow();
        return builder.exposeNamespace(Constants.MOD_ID).pushUniversalPath(root);
    }
}
