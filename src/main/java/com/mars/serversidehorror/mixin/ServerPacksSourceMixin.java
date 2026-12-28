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
    // Loader alone does not register mod data packs. Let Fabric API handle them when installed.
    @ModifyExpressionValue(method = "createVanillaPackSource", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/packs/VanillaPackResourcesBuilder;pushJarResources()Lnet/minecraft/server/packs/VanillaPackResourcesBuilder;"))
    private static VanillaPackResourcesBuilder nightSignalsData(VanillaPackResourcesBuilder builder) {
        var loader = FabricLoader.getInstance();
        if (!loader.isModLoaded("fabric-resource-loader-v1") && !loader.isModLoaded("fabric-resource-loader-v0")) {
            var data = loader.getModContainer(Constants.MOD_ID).orElseThrow().findPath("data").orElseThrow();
            builder.exposeNamespace(Constants.MOD_ID).pushUniversalPath(data.getParent());
        }
        return builder;
    }
}
